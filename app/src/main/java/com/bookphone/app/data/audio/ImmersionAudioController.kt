package com.bookphone.app.data.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.CharacterVoiceCastEntity
import com.bookphone.app.data.db.LoreEntity
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.prefs.ReaderPreferences
import com.bookphone.app.data.translate.EnglishLemmatizer
import com.bookphone.app.data.translate.WordMemoryLevel
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

enum class ImmersionEngineMode(val label: String, val subtitle: String) {
    AUTO("Auto", "Uses Kokoro-82M neural voice when downloaded, instant Android TTS otherwise"),
    KOKORO("Kokoro-82M", "100% offline studio-grade neural English voices (98 MB download)"),
    ANDROID_TTS("System TTS", "Zero-download instant narration for English & Russian")
}

data class SentenceSegment(
    val chapterIndex: Int,
    val blockIndex: Int,
    val startInBlock: Int,
    val endInBlock: Int,
    val text: String,
    val isDialogue: Boolean = false,
    val speakerKey: String = DialogueVoiceCaster.SPEAKER_NARRATOR,
    val speakerDisplayName: String = "Narrator"
)

data class AudioPlaybackState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val isSynthesizing: Boolean = false,
    val chapterIndex: Int = 0,
    val blockIndex: Int = -1,
    val wordStartInBlock: Int = 0,
    val wordEndInBlock: Int = 0,
    val sentencePreview: String = "",
    val baseSpeed: Float = 1.0f,
    val effectiveSpeed: Float = 1.0f,
    val isVocabSlowed: Boolean = false,
    val vocabSlowWordCount: Int = 0,
    val engineMode: ImmersionEngineMode = ImmersionEngineMode.AUTO,
    val activeEngineLabel: String = "System TTS",
    val kokoroVoice: KokoroVoice = KokoroVoice.AF_BELLA,
    val vocabAwarePacing: Boolean = true,
    val multiVoiceCasting: Boolean = true,
    val isDialogueTurn: Boolean = false,
    val activeSpeakerName: String = "",
    val characterCast: List<CharacterVoiceCastEntity> = emptyList(),
    val statusError: String? = null
)

/**
 * Dual-backend Offline Immersion Reading controller:
 * 1. Kokoro-82M int8 ONNX via sherpa-onnx (11 US/UK neural voices, Multi-Voice dialogue casting,
 *    async voice-aware lookahead buffer + AudioTrack)
 * 2. Built-in Android TextToSpeech with UtteranceProgressListener.onRangeStart() word-by-word karaoke
 * Plus Vocab-Aware Pacing (auto-slows 0.86x on sentences containing learning/looked-up words)
 * and Auto-Duck on 1-tap lookup (pauses cleanly & rewinds to sentence start upon dismiss).
 */
class ImmersionAudioController(
    private val context: Context,
    private val kokoroManager: KokoroModelManager,
    private val database: BookPhoneDatabase,
    private val preferences: ReaderPreferences,
    private val appScope: CoroutineScope
) {
    private val companionDao = database.companionDao()

    private val _state = MutableStateFlow(
        AudioPlaybackState(multiVoiceCasting = preferences.settings.value.multiVoiceCasting)
    )
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    private var currentBookId: Long = -1L
    private var currentDoc: BookDocument? = null
    private var knownCharacterNames: List<String> = emptyList()
    @Volatile
    private var savedCastMap: Map<String, CharacterVoiceCastEntity> = emptyMap()
    private var currentWordMemoryProvider: () -> Map<String, WordMemoryLevel> = { emptyMap() }
    private var chapterSegments: List<SentenceSegment> = emptyList()
    private var segmentCursor: Int = 0
    private var playbackJob: Job? = null

    private var offlineTts: OfflineTts? = null
    private val ttsLock = Any()

    private var androidTts: TextToSpeech? = null
    private val androidTtsReady = AtomicBoolean(false)
    private var androidTtsInitDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var activeAudioTrack: AudioTrack? = null
    @Volatile
    private var pausedByLookup = false
    @Volatile
    private var currentUtteranceDeferred: CompletableDeferred<Unit>? = null

    fun prepareCastForBook(bookId: Long, loreEntities: List<LoreEntity>) {
        if (bookId <= 0L) return
        currentBookId = bookId
        knownCharacterNames = loreEntities
            .filter { it.category.equals("CHARACTER", ignoreCase = true) }
            .map { it.canonicalName }
        appScope.launch(Dispatchers.IO) {
            val savedList = companionDao.getVoiceCastSync(bookId)
            val savedByKey = savedList.associateBy { it.speakerKey }
            val combined = DialogueVoiceCaster.buildAutoCastForLore(
                bookId = bookId,
                loreEntities = loreEntities,
                narratorVoice = _state.value.kokoroVoice,
                existingCast = savedByKey
            )
            savedCastMap = combined.associateBy { it.speakerKey }
            _state.value = _state.value.copy(characterCast = combined)
        }
    }

    fun startFrom(
        bookId: Long,
        document: BookDocument,
        chapterIndex: Int,
        startBlockIndex: Int,
        wordMemoryProvider: () -> Map<String, WordMemoryLevel>,
        loreEntities: List<LoreEntity> = emptyList()
    ) {
        currentBookId = bookId
        currentDoc = document
        currentWordMemoryProvider = wordMemoryProvider
        pausedByLookup = false
        if (loreEntities.isNotEmpty()) {
            knownCharacterNames = loreEntities
                .filter { it.category.equals("CHARACTER", ignoreCase = true) }
                .map { it.canonicalName }
        }
        val multiVoice = _state.value.multiVoiceCasting

        val safeCh = chapterIndex.coerceIn(0, (document.chapters.size - 1).coerceAtLeast(0))
        chapterSegments = buildChapterSegments(
            document = document,
            chapterIndex = safeCh,
            multiVoiceCasting = multiVoice,
            knownCharacterNames = knownCharacterNames
        )
        if (chapterSegments.isEmpty()) {
            _state.value = _state.value.copy(
                isActive = false,
                isPlaying = false,
                statusError = "No readable text in this chapter."
            )
            return
        }

        // Refresh saved & auto-detected character cast from Room asynchronously (and pick up speakers in this chapter)
        if (bookId > 0L) {
            appScope.launch(Dispatchers.IO) {
                val savedList = companionDao.getVoiceCastSync(bookId)
                val savedByKey = savedList.associateBy { it.speakerKey }
                val loreNow = if (loreEntities.isNotEmpty()) loreEntities else companionDao.getLoreUpToSync(bookId, safeCh)
                val autoCast = DialogueVoiceCaster.buildAutoCastForLore(
                    bookId = bookId,
                    loreEntities = loreNow,
                    narratorVoice = _state.value.kokoroVoice,
                    existingCast = savedByKey
                ).toMutableList()
                // Also register named dialogue speakers detected directly in the active chapter
                val existingKeys = autoCast.mapTo(HashSet()) { it.speakerKey }
                for (seg in chapterSegments) {
                    if (seg.isDialogue && !seg.speakerKey.startsWith("__") && existingKeys.add(seg.speakerKey)) {
                        val v = DialogueVoiceCaster.resolveVoice(
                            seg.speakerKey,
                            seg.speakerDisplayName,
                            _state.value.kokoroVoice,
                            savedByKey
                        )
                        autoCast.add(
                            CharacterVoiceCastEntity(
                                bookId = bookId,
                                speakerKey = seg.speakerKey,
                                displayName = seg.speakerDisplayName,
                                voiceSid = v.sid,
                                isManual = false
                            )
                        )
                    }
                }
                savedCastMap = autoCast.associateBy { it.speakerKey }
                _state.value = _state.value.copy(characterCast = autoCast)
            }
        }

        segmentCursor = chapterSegments.indexOfFirst { it.blockIndex >= startBlockIndex }
            .takeIf { it >= 0 } ?: 0

        _state.value = _state.value.copy(
            isActive = true,
            isPlaying = true,
            chapterIndex = safeCh,
            statusError = null
        )
        launchPlaybackLoop()
    }

    fun togglePlayPause() {
        val st = _state.value
        if (!st.isActive) return
        pausedByLookup = false
        if (st.isPlaying) {
            pauseInternal()
        } else {
            _state.value = st.copy(isPlaying = true, statusError = null)
            launchPlaybackLoop()
        }
    }

    fun pauseForLookup() {
        if (_state.value.isActive && _state.value.isPlaying) {
            pausedByLookup = true
            pauseInternal()
        }
    }

    fun resumeAfterLookup() {
        if (pausedByLookup && _state.value.isActive && !_state.value.isPlaying) {
            pausedByLookup = false
            // Stay on the exact same segmentCursor so the interrupted sentence replays cleanly from its start!
            _state.value = _state.value.copy(isPlaying = true)
            launchPlaybackLoop()
        }
    }

    fun nextSentence() {
        val doc = currentDoc ?: return
        if (!_state.value.isActive) return
        val wasPlaying = _state.value.isPlaying
        stopCurrentPlaybackJobs()
        if (segmentCursor + 1 < chapterSegments.size) {
            segmentCursor++
        } else {
            val nextCh = _state.value.chapterIndex + 1
            if (nextCh < doc.chapters.size) {
                chapterSegments = buildChapterSegments(
                    doc,
                    nextCh,
                    _state.value.multiVoiceCasting,
                    knownCharacterNames
                )
                segmentCursor = 0
                _state.value = _state.value.copy(chapterIndex = nextCh)
            }
        }
        syncCursorPreview()
        if (wasPlaying) {
            _state.value = _state.value.copy(isPlaying = true)
            launchPlaybackLoop()
        }
    }

    fun prevSentence() {
        val doc = currentDoc ?: return
        if (!_state.value.isActive) return
        val wasPlaying = _state.value.isPlaying
        stopCurrentPlaybackJobs()
        if (segmentCursor > 0) {
            segmentCursor--
        } else {
            val prevCh = _state.value.chapterIndex - 1
            if (prevCh >= 0) {
                chapterSegments = buildChapterSegments(
                    doc,
                    prevCh,
                    _state.value.multiVoiceCasting,
                    knownCharacterNames
                )
                segmentCursor = (chapterSegments.size - 1).coerceAtLeast(0)
                _state.value = _state.value.copy(chapterIndex = prevCh)
            }
        }
        syncCursorPreview()
        if (wasPlaying) {
            _state.value = _state.value.copy(isPlaying = true)
            launchPlaybackLoop()
        }
    }

    fun cycleSpeed() {
        val presets = listOf(0.85f, 1.0f, 1.15f, 1.30f, 1.45f)
        val cur = _state.value.baseSpeed
        val next = presets.firstOrNull { it > cur + 0.04f } ?: presets.first()
        setBaseSpeed(next)
    }

    fun setBaseSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.70f, 1.60f)
        val wasPlaying = _state.value.isPlaying
        _state.value = _state.value.copy(baseSpeed = clamped, effectiveSpeed = clamped)
        if (wasPlaying) {
            stopCurrentPlaybackJobs()
            launchPlaybackLoop()
        }
    }

    fun setKokoroVoice(voice: KokoroVoice) {
        val wasPlaying = _state.value.isPlaying
        _state.value = _state.value.copy(kokoroVoice = voice)
        if (wasPlaying) {
            stopCurrentPlaybackJobs()
            launchPlaybackLoop()
        }
    }

    fun setEngineMode(mode: ImmersionEngineMode) {
        val wasPlaying = _state.value.isPlaying
        _state.value = _state.value.copy(engineMode = mode, statusError = null)
        if (wasPlaying) {
            stopCurrentPlaybackJobs()
            launchPlaybackLoop()
        }
    }

    fun setVocabAwarePacing(enabled: Boolean) {
        _state.value = _state.value.copy(vocabAwarePacing = enabled)
    }

    fun setMultiVoiceCasting(enabled: Boolean) {
        preferences.update { it.copy(multiVoiceCasting = enabled) }
        val wasPlaying = _state.value.isPlaying
        val activeBlock = chapterSegments.getOrNull(segmentCursor)?.blockIndex ?: 0
        _state.value = _state.value.copy(
            multiVoiceCasting = enabled,
            isDialogueTurn = if (enabled) _state.value.isDialogueTurn else false,
            activeSpeakerName = if (enabled) _state.value.activeSpeakerName else ""
        )
        val doc = currentDoc
        if (_state.value.isActive && doc != null) {
            stopCurrentPlaybackJobs()
            chapterSegments = buildChapterSegments(doc, _state.value.chapterIndex, enabled, knownCharacterNames)
            segmentCursor = chapterSegments.indexOfFirst { it.blockIndex >= activeBlock }.takeIf { it >= 0 } ?: 0
            syncCursorPreview()
            if (wasPlaying) {
                launchPlaybackLoop()
            }
        }
    }

    fun cycleCharacterVoice(speakerKey: String, displayName: String) {
        val currentSid = savedCastMap[speakerKey]?.voiceSid ?: _state.value.kokoroVoice.sid
        val allVoices = KokoroVoice.entries
        val curIdx = allVoices.indexOfFirst { it.sid == currentSid }.coerceAtLeast(0)
        val nextVoice = allVoices[(curIdx + 1) % allVoices.size]
        setCharacterVoice(speakerKey, displayName, nextVoice)
    }

    fun setCharacterVoice(speakerKey: String, displayName: String, voice: KokoroVoice) {
        val bId = currentBookId
        if (bId <= 0L) return
        val entity = CharacterVoiceCastEntity(
            bookId = bId,
            speakerKey = speakerKey,
            displayName = displayName,
            voiceSid = voice.sid,
            isManual = true
        )
        val updatedList = _state.value.characterCast.toMutableList()
        val idx = updatedList.indexOfFirst { it.speakerKey == speakerKey }
        if (idx >= 0) updatedList[idx] = entity else updatedList.add(entity)
        savedCastMap = updatedList.associateBy { it.speakerKey }
        _state.value = _state.value.copy(characterCast = updatedList)
        appScope.launch(Dispatchers.IO) {
            companionDao.upsertVoiceCast(entity)
        }
    }

    fun resetCharacterVoices() {
        val bId = currentBookId
        if (bId <= 0L) return
        appScope.launch(Dispatchers.IO) {
            companionDao.clearVoiceCastForBook(bId)
            val lore = companionDao.getLoreUpToSync(bId, _state.value.chapterIndex.coerceAtLeast(0))
            val rebuilt = DialogueVoiceCaster.buildAutoCastForLore(
                bookId = bId,
                loreEntities = lore,
                narratorVoice = _state.value.kokoroVoice,
                existingCast = emptyMap()
            )
            savedCastMap = rebuilt.associateBy { it.speakerKey }
            _state.value = _state.value.copy(characterCast = rebuilt)
        }
    }

    fun stop() {
        pausedByLookup = false
        stopCurrentPlaybackJobs()
        _state.value = _state.value.copy(
            isActive = false,
            isPlaying = false,
            isSynthesizing = false,
            blockIndex = -1,
            wordStartInBlock = 0,
            wordEndInBlock = 0,
            sentencePreview = "",
            isVocabSlowed = false,
            vocabSlowWordCount = 0,
            isDialogueTurn = false,
            activeSpeakerName = ""
        )
    }

    fun release() {
        stop()
        synchronized(ttsLock) {
            runCatching { offlineTts?.release() }
            offlineTts = null
        }
        runCatching {
            androidTts?.stop()
            androidTts?.shutdown()
        }
        androidTts = null
        androidTtsReady.set(false)
    }

    private fun pauseInternal() {
        stopCurrentPlaybackJobs()
        _state.value = _state.value.copy(isPlaying = false, isSynthesizing = false)
    }

    private fun stopCurrentPlaybackJobs() {
        playbackJob?.cancel()
        playbackJob = null
        currentUtteranceDeferred?.complete(Unit)
        currentUtteranceDeferred = null
        runCatching { androidTts?.stop() }
        val track = activeAudioTrack
        activeAudioTrack = null
        if (track != null) {
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) track.pause()
                track.flush()
                track.stop()
                track.release()
            }
        }
    }

    private fun syncCursorPreview() {
        val seg = chapterSegments.getOrNull(segmentCursor) ?: return
        _state.value = _state.value.copy(
            chapterIndex = seg.chapterIndex,
            blockIndex = seg.blockIndex,
            wordStartInBlock = seg.startInBlock,
            wordEndInBlock = seg.endInBlock,
            sentencePreview = seg.text.take(110),
            isDialogueTurn = _state.value.multiVoiceCasting && seg.isDialogue,
            activeSpeakerName = if (_state.value.multiVoiceCasting && seg.isDialogue) seg.speakerDisplayName else ""
        )
    }

    private fun launchPlaybackLoop() {
        stopCurrentPlaybackJobs()
        playbackJob = appScope.launch(Dispatchers.Default) {
            var prefetchedKey: Triple<Int, Int, Int>? = null
            var prefetchedDeferred: Deferred<GeneratedAudio?>? = null
            try {
                var consecutiveFailures = 0
                while (true) {
                    coroutineContext.ensureActive()
                    val doc = currentDoc ?: break
                    if (segmentCursor >= chapterSegments.size) {
                        prefetchedDeferred?.cancel()
                        prefetchedDeferred = null
                        prefetchedKey = null
                        val nextCh = _state.value.chapterIndex + 1
                        if (nextCh < doc.chapters.size) {
                            chapterSegments = buildChapterSegments(
                                doc,
                                nextCh,
                                _state.value.multiVoiceCasting,
                                knownCharacterNames
                            )
                            segmentCursor = 0
                            _state.value = _state.value.copy(chapterIndex = nextCh)
                            if (chapterSegments.isEmpty()) continue
                        } else {
                            // Reached end of book cleanly
                            _state.value = _state.value.copy(
                                isPlaying = false,
                                isSynthesizing = false,
                                sentencePreview = "Finished book narration"
                            )
                            break
                        }
                    }

                    val seg = chapterSegments[segmentCursor]
                    val memMap = currentWordMemoryProvider()
                    val st = _state.value
                    val pacing = computeVocabAwarePacing(
                        sentence = seg.text,
                        baseSpeed = st.baseSpeed,
                        enabled = st.vocabAwarePacing && doc.language.equals("en", true),
                        wordMemoryMap = memMap
                    )

                    val useKokoro = shouldUseKokoro(st.engineMode, doc.language)
                    val resolvedVoice = if (useKokoro && st.multiVoiceCasting && seg.isDialogue) {
                        DialogueVoiceCaster.resolveVoice(
                            speakerKey = seg.speakerKey,
                            speakerDisplayName = seg.speakerDisplayName,
                            narratorVoice = st.kokoroVoice,
                            savedCast = savedCastMap
                        )
                    } else {
                        st.kokoroVoice
                    }
                    val isDialogueNow = st.multiVoiceCasting && seg.isDialogue
                    val engineLabel = if (useKokoro) {
                        "Kokoro · ${resolvedVoice.shortTag}"
                    } else {
                        if (doc.language.equals("ru", true)) "System TTS (RU)" else "System TTS (${resolvedVoice.accent})"
                    }

                    _state.value = _state.value.copy(
                        chapterIndex = seg.chapterIndex,
                        blockIndex = seg.blockIndex,
                        wordStartInBlock = seg.startInBlock,
                        wordEndInBlock = seg.endInBlock,
                        sentencePreview = seg.text.take(110),
                        effectiveSpeed = pacing.effectiveSpeed,
                        isVocabSlowed = pacing.isSlowed,
                        vocabSlowWordCount = pacing.learningWordCount,
                        activeEngineLabel = engineLabel,
                        isDialogueTurn = isDialogueNow,
                        activeSpeakerName = if (isDialogueNow) seg.speakerDisplayName else "",
                        statusError = null
                    )

                    val currentKey = Triple(seg.chapterIndex, segmentCursor, resolvedVoice.sid)
                    val preAudioDeferred = if (useKokoro && prefetchedKey == currentKey) {
                        prefetchedDeferred
                    } else {
                        prefetchedDeferred?.cancel()
                        null
                    }
                    prefetchedDeferred = null
                    prefetchedKey = null

                    val spokeOk = if (useKokoro) {
                        val nextCursor = segmentCursor + 1
                        val nextSeg = chapterSegments.getOrNull(nextCursor)
                        speakWithKokoro(
                            seg = seg,
                            sid = resolvedVoice.sid,
                            speed = pacing.effectiveSpeed,
                            prefetchedAudio = preAudioDeferred,
                            onPlaybackStarted = { ttsInstance ->
                                if (nextSeg != null) {
                                    val nextNorm = normalizeTextForKokoro(nextSeg.text)
                                    if (nextNorm.isNotBlank()) {
                                        val stNow = _state.value
                                        val nextPacing = computeVocabAwarePacing(
                                            sentence = nextSeg.text,
                                            baseSpeed = stNow.baseSpeed,
                                            enabled = stNow.vocabAwarePacing && doc.language.equals("en", true),
                                            wordMemoryMap = currentWordMemoryProvider()
                                        )
                                        val nextVoice = if (stNow.multiVoiceCasting && nextSeg.isDialogue) {
                                            DialogueVoiceCaster.resolveVoice(
                                                speakerKey = nextSeg.speakerKey,
                                                speakerDisplayName = nextSeg.speakerDisplayName,
                                                narratorVoice = stNow.kokoroVoice,
                                                savedCast = savedCastMap
                                            )
                                        } else {
                                            stNow.kokoroVoice
                                        }
                                        val nextSid = nextVoice.sid
                                        prefetchedKey = Triple(nextSeg.chapterIndex, nextCursor, nextSid)
                                        prefetchedDeferred = appScope.async(Dispatchers.Default) {
                                            runCatching {
                                                synchronized(ttsLock) {
                                                    ttsInstance.generate(
                                                        text = nextNorm,
                                                        sid = nextSid,
                                                        speed = nextPacing.effectiveSpeed
                                                    )
                                                }
                                            }.getOrNull()
                                        }
                                    }
                                }
                            }
                        )
                    } else {
                        speakWithAndroidTts(seg, doc.language, resolvedVoice.accent, pacing.effectiveSpeed)
                    }

                    coroutineContext.ensureActive()
                    if (!spokeOk) {
                        consecutiveFailures++
                        if (consecutiveFailures >= 2) {
                            _state.value = _state.value.copy(
                                isPlaying = false,
                                isSynthesizing = false,
                                statusError = if (useKokoro) {
                                    "Kokoro produced no audio for this text. Try re-downloading the voice pack or switch to System TTS."
                                } else {
                                    "System TTS failed to speak. Check Android TTS language data or switch to Kokoro-82M."
                                }
                            )
                            break
                        }
                    } else {
                        consecutiveFailures = 0
                    }
                    segmentCursor++
                }
            } catch (_: CancellationException) {
                // Cleanly paused/stopped
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    isPlaying = false,
                    isSynthesizing = false,
                    statusError = t.localizedMessage ?: t.message ?: "Audio playback error"
                )
            } finally {
                prefetchedDeferred?.cancel()
            }
        }
    }

    private fun shouldUseKokoro(mode: ImmersionEngineMode, bookLanguage: String): Boolean {
        val isEnglish = bookLanguage.equals("en", ignoreCase = true) || bookLanguage == "unknown"
        if (!isEnglish) return false
        return when (mode) {
            ImmersionEngineMode.ANDROID_TTS -> false
            ImmersionEngineMode.KOKORO, ImmersionEngineMode.AUTO -> kokoroManager.isReady()
        }
    }

    private fun ensureKokoroInstance(): OfflineTts? {
        synchronized(ttsLock) {
            offlineTts?.let { return it }
            val paths = kokoroManager.resolvePaths() ?: return null
            val kokoroCfg = OfflineTtsKokoroModelConfig(
                model = paths.modelPath,
                voices = paths.voicesPath,
                tokens = paths.tokensPath,
                dataDir = "",
                lexicon = paths.lexiconPath,
                lang = ""
            )
            val modelCfg = OfflineTtsModelConfig(
                kokoro = kokoroCfg,
                numThreads = 4,
                debug = false,
                provider = "cpu"
            )
            val cfg = OfflineTtsConfig(
                model = modelCfg,
                maxNumSentences = 1,
                silenceScale = 0.2f
            )
            val instance = OfflineTts(assetManager = null, config = cfg)
            android.util.Log.i(
                "BookPhoneKokoro",
                "Kokoro OfflineTts ready: sampleRate=${instance.sampleRate()}, speakers=${instance.numSpeakers()}"
            )
            offlineTts = instance
            return instance
        }
    }

    private suspend fun speakWithKokoro(
        seg: SentenceSegment,
        sid: Int,
        speed: Float,
        prefetchedAudio: Deferred<GeneratedAudio?>? = null,
        onPlaybackStarted: (OfflineTts) -> Unit = {}
    ): Boolean {
        val tts = ensureKokoroInstance()
            ?: run {
                _state.value = _state.value.copy(isSynthesizing = false)
                return speakWithAndroidTts(seg, "en", "US", speed)
            }

        val normalizedText = normalizeTextForKokoro(seg.text)
        if (normalizedText.isBlank()) {
            _state.value = _state.value.copy(isSynthesizing = false)
            return true // Pure symbol/divider line, safely skip without counting as engine failure
        }

        val readyPrefetch = if (prefetchedAudio != null) {
            if (!prefetchedAudio.isCompleted) {
                _state.value = _state.value.copy(isSynthesizing = true)
            }
            prefetchedAudio.await()
        } else {
            null
        }

        val audio: GeneratedAudio = readyPrefetch ?: run {
            _state.value = _state.value.copy(isSynthesizing = true)
            withContext(Dispatchers.Default) {
                synchronized(ttsLock) {
                    tts.generate(text = normalizedText, sid = sid, speed = speed)
                }
            }
        }
        coroutineContext.ensureActive()
        _state.value = _state.value.copy(isSynthesizing = false)

        val samples = audio.samples
        val sampleRate = audio.sampleRate.coerceAtLeast(8000)
        android.util.Log.i("BookPhoneKokoro", "Generated ${samples.size} samples @ ${sampleRate}Hz (sid=$sid, speed=$speed, prefetched=${readyPrefetch != null})")
        if (samples.isEmpty()) return false

        // Convert float [-1, 1] PCM to 16-bit signed PCM for widest Android AudioTrack reliability
        val pcm16 = ShortArray(samples.size) { i ->
            val v = (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt()
            v.toShort()
        }

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf * 2, 16384))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeAudioTrack = track
        val wordTimings = computeWeightedWordTimeline(seg)

        // Drive live karaoke word highlight synchronized to AudioTrack.playbackHeadPosition!
        val karaokeJob = appScope.launch(Dispatchers.Default) {
            val totalSamples = pcm16.size.coerceAtLeast(1)
            while (activeAudioTrack === track) {
                val head = runCatching { track.playbackHeadPosition }.getOrDefault(0)
                val frac = (head.toFloat() / totalSamples.toFloat()).coerceIn(0f, 0.999f)
                val activeSpan = wordTimings.lastOrNull { it.first <= frac }?.second
                if (activeSpan != null) {
                    _state.value = _state.value.copy(
                        wordStartInBlock = seg.startInBlock + activeSpan.first,
                        wordEndInBlock = seg.startInBlock + activeSpan.last + 1
                    )
                }
                if (head >= totalSamples) break
                delay(35L)
            }
        }

        try {
            track.play()
            // Begin synthesizing the next sentence asynchronously while AudioTrack plays this one!
            onPlaybackStarted(tts)
            var offset = 0
            val chunkSize = 2048
            while (offset < pcm16.size) {
                coroutineContext.ensureActive()
                val toWrite = minOf(chunkSize, pcm16.size - offset)
                val written = track.write(pcm16, offset, toWrite)
                if (written <= 0) break
                offset += written
            }
            // Wait gently until AudioTrack finishes draining its buffer
            val remainingSamples = (pcm16.size - runCatching { track.playbackHeadPosition }.getOrDefault(pcm16.size)).coerceAtLeast(0)
            val tailMs = ((remainingSamples * 1000L) / sampleRate).coerceIn(0L, 1200L)
            if (tailMs > 0L) delay(tailMs + 40L)
            return true
        } finally {
            karaokeJob.cancel()
            if (activeAudioTrack === track) activeAudioTrack = null
            runCatching {
                track.stop()
                track.release()
            }
        }
    }

    private suspend fun ensureAndroidTts(): Boolean {
        if (androidTtsReady.get() && androidTts != null) return true
        val existingDeferred = androidTtsInitDeferred
        if (existingDeferred != null) return existingDeferred.await()

        val deferred = CompletableDeferred<Boolean>()
        androidTtsInitDeferred = deferred
        withContext(Dispatchers.Main) {
            androidTts = TextToSpeech(context.applicationContext) { status ->
                val ok = status == TextToSpeech.SUCCESS
                androidTtsReady.set(ok)
                deferred.complete(ok)
            }
        }
        return deferred.await()
    }

    private suspend fun speakWithAndroidTts(
        seg: SentenceSegment,
        bookLanguage: String,
        accent: String,
        speed: Float
    ): Boolean {
        val ready = ensureAndroidTts()
        val tts = androidTts
        if (!ready || tts == null) {
            // Silent karaoke fallback timer if running on an emulator without TTS voice data installed
            simulateKaraokeTimingOnly(seg, speed)
            return true
        }

        val locale = when {
            bookLanguage.equals("ru", ignoreCase = true) -> Locale.forLanguageTag("ru-RU")
            accent == "UK" -> Locale.UK
            else -> Locale.US
        }
        runCatching { tts.language = locale }
        runCatching { tts.setSpeechRate(speed) }

        val uttId = "bp_${UUID.randomUUID()}"
        val done = CompletableDeferred<Boolean>()
        val compatDone = CompletableDeferred<Unit>()
        currentUtteranceDeferred = compatDone
        val receivedRangeEvents = AtomicBoolean(false)

        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId == uttId) {
                    done.complete(true)
                    compatDone.complete(Unit)
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == uttId) {
                    done.complete(false)
                    compatDone.complete(Unit)
                }
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == uttId) {
                    done.complete(false)
                    compatDone.complete(Unit)
                }
            }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                if (utteranceId != uttId) return
                receivedRangeEvents.set(true)
                val s = (seg.startInBlock + start).coerceAtLeast(seg.startInBlock)
                val e = (seg.startInBlock + end).coerceAtLeast(s)
                _state.value = _state.value.copy(
                    wordStartInBlock = s,
                    wordEndInBlock = e
                )
            }
        })

        // Fallback karaoke highlighter if the device's OEM TTS engine doesn't fire onRangeStart
        val fallbackTimer = appScope.launch(Dispatchers.Default) {
            delay(380L)
            if (receivedRangeEvents.get()) return@launch
            val timings = computeWeightedWordTimeline(seg)
            val estTotalMs = estimateSpeechDurationMs(seg.text, speed)
            val startTime = System.currentTimeMillis()
            while (!done.isCompleted && !receivedRangeEvents.get()) {
                val frac = ((System.currentTimeMillis() - startTime).toFloat() / estTotalMs.toFloat()).coerceIn(0f, 0.999f)
                val span = timings.lastOrNull { it.first <= frac }?.second
                if (span != null) {
                    _state.value = _state.value.copy(
                        wordStartInBlock = seg.startInBlock + span.first,
                        wordEndInBlock = seg.startInBlock + span.last + 1
                    )
                }
                delay(45L)
            }
        }

        val params = Bundle()
        val status = tts.speak(seg.text, TextToSpeech.QUEUE_FLUSH, params, uttId)
        if (status != TextToSpeech.SUCCESS) {
            fallbackTimer.cancel()
            if (currentUtteranceDeferred === compatDone) currentUtteranceDeferred = null
            return false
        }

        return try {
            val spokeStartMs = System.currentTimeMillis()
            val ok = done.await()
            // Guard against silent instant failures on OEM TTS engines that fire onDone in <40ms for long sentences
            val elapsedMs = System.currentTimeMillis() - spokeStartMs
            ok && (elapsedMs >= 120L || seg.text.length <= 4)
        } finally {
            fallbackTimer.cancel()
            if (currentUtteranceDeferred === compatDone) currentUtteranceDeferred = null
        }
    }

    private suspend fun simulateKaraokeTimingOnly(seg: SentenceSegment, speed: Float) {
        val timings = computeWeightedWordTimeline(seg)
        val totalMs = estimateSpeechDurationMs(seg.text, speed)
        val start = System.currentTimeMillis()
        while (true) {
            coroutineContext.ensureActive()
            val elapsed = System.currentTimeMillis() - start
            if (elapsed >= totalMs) break
            val frac = (elapsed.toFloat() / totalMs.toFloat()).coerceIn(0f, 0.999f)
            val span = timings.lastOrNull { it.first <= frac }?.second
            if (span != null) {
                _state.value = _state.value.copy(
                    wordStartInBlock = seg.startInBlock + span.first,
                    wordEndInBlock = seg.startInBlock + span.last + 1
                )
            }
            delay(45L)
        }
    }

    companion object {
        /**
         * Normalizes typographic book punctuation (em-dashes, smart quotes, ellipses) so
         * sherpa-onnx 2.x Kokoro lexicon tokenization splits hyphenated/em-dashed words cleanly
         * (e.g. "close—car" -> "close, car") with natural phrasing pauses.
         */
        fun normalizeTextForKokoro(raw: String): String {
            val cleaned = raw
                .replace('\u2014', ',') // em-dash -> natural pause comma
                .replace('\u2013', ',') // en-dash -> natural pause comma
                .replace('\u2018', '\'')
                .replace('\u2019', '\'')
                .replace('\u201C', '"')
                .replace('\u201D', '"')
                .replace('\u2026', '.')
                .replace('\u00A0', ' ')
                .replace(Regex("(?<=\\w),(?=\\w)"), ", ")
                .replace(Regex("\\b\\d{1,4}\\b")) { m -> numberToEnglishWords(m.value.toIntOrNull() ?: 0) }
                .replace(Regex("\\s+"), " ")
                .trim()
            return if (cleaned.any { it.isLetterOrDigit() }) cleaned else ""
        }

        private fun numberToEnglishWords(n: Int): String {
            if (n == 0) return "zero"
            val ones = arrayOf(
                "", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
                "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
                "seventeen", "eighteen", "nineteen"
            )
            val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
            fun under100(v: Int): String = when {
                v < 20 -> ones[v]
                v % 10 == 0 -> tens[v / 10]
                else -> "${tens[v / 10]} ${ones[v % 10]}"
            }
            fun under1000(v: Int): String = when {
                v < 100 -> under100(v)
                v % 100 == 0 -> "${ones[v / 100]} hundred"
                else -> "${ones[v / 100]} hundred ${under100(v % 100)}"
            }
            // Pronounce typical years 1100..2099 naturally ("nineteen eighty four", "twenty twenty six")
            if (n in 1100..1999 && n % 100 != 0) {
                val hi = n / 100
                val lo = n % 100
                return if (lo < 10) "${under100(hi)} oh ${ones[lo]}" else "${under100(hi)} ${under100(lo)}"
            }
            if (n in 2010..2099) {
                return "twenty ${under100(n % 100)}"
            }
            return when {
                n < 1000 -> under1000(n)
                n % 1000 == 0 -> "${ones[n / 1000]} thousand"
                else -> "${ones[n / 1000]} thousand ${under1000(n % 1000)}"
            }
        }

        data class VocabPacingResult(
            val effectiveSpeed: Float,
            val isSlowed: Boolean,
            val learningWordCount: Int
        )

        fun computeVocabAwarePacing(
            sentence: String,
            baseSpeed: Float,
            enabled: Boolean,
            wordMemoryMap: Map<String, WordMemoryLevel>
        ): VocabPacingResult {
            if (!enabled || wordMemoryMap.isEmpty()) {
                return VocabPacingResult(baseSpeed, false, 0)
            }
            val words = Regex("[A-Za-z']+").findAll(sentence).map { it.value }.toList()
            if (words.isEmpty()) return VocabPacingResult(baseSpeed, false, 0)

            var learningHits = 0
            val countedLemmas = HashSet<String>()
            for (raw in words) {
                if (raw.length < 3) continue
                for (cand in EnglishLemmatizer.candidates(raw)) {
                    val lvl = wordMemoryMap[cand]
                    if (lvl == WordMemoryLevel.LEARNING || lvl == WordMemoryLevel.LOOKED_UP) {
                        if (countedLemmas.add(cand)) learningHits++
                        break
                    }
                }
            }
            val shouldSlow = learningHits >= 2 || (learningHits >= 1 && words.size <= 9)
            val effective = if (shouldSlow) {
                (baseSpeed * 0.86f).coerceIn(0.70f, 1.50f)
            } else {
                baseSpeed
            }
            return VocabPacingResult(effective, shouldSlow, learningHits)
        }

        fun buildChapterSegments(
            document: BookDocument,
            chapterIndex: Int,
            multiVoiceCasting: Boolean = false,
            knownCharacterNames: List<String> = emptyList()
        ): List<SentenceSegment> {
            val chapter = document.chapters.getOrNull(chapterIndex) ?: return emptyList()
            val out = mutableListOf<SentenceSegment>()
            var lastDialogueSpeaker: Pair<String, String>? = null
            chapter.blocks.forEachIndexed { blkIdx, block ->
                val raw = when (block) {
                    is DocBlock.Heading -> block.text
                    is DocBlock.Paragraph -> block.text
                    is DocBlock.Quote -> block.text
                    is DocBlock.Poem -> block.lines.joinToString("\n")
                    is DocBlock.Image, DocBlock.Divider -> null
                }
                if (!raw.isNullOrBlank()) {
                    if (multiVoiceCasting && block is DocBlock.Paragraph) {
                        val (utts, updatedSpeaker) = DialogueVoiceCaster.splitBlockIntoCastUtterances(
                            chapterIndex = chapterIndex,
                            blockIndex = blkIdx,
                            rawText = raw,
                            knownCharacterNames = knownCharacterNames,
                            previousDialogueSpeaker = lastDialogueSpeaker
                        )
                        lastDialogueSpeaker = updatedSpeaker
                        utts.forEach { u ->
                            out.add(
                                SentenceSegment(
                                    chapterIndex = u.chapterIndex,
                                    blockIndex = u.blockIndex,
                                    startInBlock = u.startInBlock,
                                    endInBlock = u.endInBlock,
                                    text = u.text,
                                    isDialogue = u.isDialogue,
                                    speakerKey = u.speakerKey,
                                    speakerDisplayName = u.speakerDisplayName
                                )
                            )
                        }
                    } else {
                        out.addAll(splitBlockIntoSentences(chapterIndex, blkIdx, raw))
                    }
                }
            }
            return out
        }

        fun splitBlockIntoSentences(
            chapterIndex: Int,
            blockIndex: Int,
            text: String
        ): List<SentenceSegment> {
            val out = mutableListOf<SentenceSegment>()
            var start = 0
            var i = 0
            val len = text.length
            while (i < len) {
                val ch = text[i]
                val isEndPunct = ch == '.' || ch == '!' || ch == '?' || ch == '\n'
                val nextOk = (i + 1 >= len) || text[i + 1].isWhitespace() || text[i + 1] in "\"'\u201D\u00BB)]"
                if (isEndPunct && nextOk && (i - start) >= 12) {
                    var end = i + 1
                    while (end < len && text[end] in "\"'\u201D\u00BB)]") end++
                    val slice = text.substring(start, end).trim()
                    if (slice.isNotEmpty()) {
                        val trimmedStart = text.indexOf(slice, start).coerceAtLeast(start)
                        out.add(SentenceSegment(chapterIndex, blockIndex, trimmedStart, trimmedStart + slice.length, slice))
                    }
                    start = end
                    while (start < len && text[start].isWhitespace()) start++
                    i = start
                } else {
                    i++
                }
            }
            if (start < len) {
                val tail = text.substring(start).trim()
                if (tail.isNotEmpty()) {
                    val trimmedStart = text.indexOf(tail, start).coerceAtLeast(start)
                    out.add(SentenceSegment(chapterIndex, blockIndex, trimmedStart, trimmedStart + tail.length, tail))
                }
            }
            return out
        }

        internal fun computeWeightedWordTimeline(seg: SentenceSegment): List<Pair<Float, IntRange>> {
            val regex = Regex("[\\p{L}\\p{Nd}'\\u2019-]+")
            val matches = regex.findAll(seg.text).toList()
            if (matches.isEmpty()) return listOf(0f to (0 until seg.text.length))

            val weights = matches.map { m ->
                val base = (m.value.length.coerceAtLeast(2) + 1).toFloat()
                val afterIdx = m.range.last + 1
                val pauseBoost = if (afterIdx < seg.text.length && seg.text[afterIdx] in ",;:") 3.5f else 0f
                base + pauseBoost
            }
            val totalWeight = weights.sum().coerceAtLeast(1f)
            var acc = 0f
            return matches.mapIndexed { idx, m ->
                val frac = acc / totalWeight
                acc += weights[idx]
                frac to m.range
            }
        }

        private fun estimateSpeechDurationMs(text: String, speed: Float): Long {
            val words = text.split(Regex("\\s+")).count { it.isNotBlank() }.coerceAtLeast(1)
            val baseMs = (words * 370L) / speed.coerceIn(0.6f, 2.0f)
            return baseMs.toLong().coerceIn(700L, 28_000L)
        }
    }
}
