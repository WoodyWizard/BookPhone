package com.bookphone.app.data.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.CharacterVoiceCastEntity
import com.bookphone.app.data.db.LoreEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.prefs.ReaderPreferences
import com.bookphone.app.data.translate.EnglishLemmatizer
import com.bookphone.app.data.translate.WordMemoryLevel
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

enum class ImmersionEngineMode(val label: String, val subtitle: String) {
    AUTO("Auto", "Kokoro-82M (EN) or Piper Neural (RU) when downloaded, gapless System TTS otherwise"),
    KOKORO("Neural", "100% offline Kokoro-82M (EN) & Piper VITS FP16 (RU) voices"),
    ANDROID_TTS("System TTS", "Zero-download gapless narration via Android TTS (Google / RHVoice / MultiTTS)")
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
    val bookId: Long = -1L,
    val bookLanguage: String = "en",
    val bookTitle: String = "",
    val bookAuthor: String = "",
    val chapterTitle: String = "",
    val coverPath: String? = null,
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
    val russianPiperVoice: RussianPiperVoice = RussianPiperVoice.IRINA,
    val vocabAwarePacing: Boolean = true,
    val multiVoiceCasting: Boolean = true,
    val isDialogueTurn: Boolean = false,
    val activeSpeakerName: String = "",
    val bufferedAheadCount: Int = 0,
    val characterCast: List<CharacterVoiceCastEntity> = emptyList(),
    val statusError: String? = null
)

/**
 * Unified Offline Immersion Reading controller (v2.5.0 EN + RU Gapless + Screen-Off Engine):
 *  1. English Offline Neural: Kokoro-82M int8 ONNX (11 US/UK voices, Multi-Voice casting, 24 kHz)
 *  2. Russian Offline Neural: Piper VITS FP16 ONNX (Irina, Ruslan, Denis, Dmitri, 22.05 kHz,
 *     with 97,500-word Russian 'ё' restoration, number/abbreviation expansion, and Russian dash-dialogue Multi-Voice)
 *  3. Gapless System TTS: synthesizes 3 sentences ahead via TextToSpeech.synthesizeToFile() and feeds
 *     decoded WAV PCM into the EXACT same lossless RMS silence trimmer & single persistent AudioTrack!
 *     (Graceful fallback to direct tts.speak() if an OEM TTS engine refuses file synthesis.)
 *  4. Full screen-off playback: ImmersionAudioService + MediaSessionCompat + PARTIAL_WAKE_LOCK + AudioFocus.
 */
class ImmersionAudioController(
    private val context: Context,
    private val kokoroManager: KokoroModelManager,
    private val russianPiperManager: RussianPiperModelManager,
    private val database: BookPhoneDatabase,
    private val preferences: ReaderPreferences,
    private val appScope: CoroutineScope
) {
    private val bookDao = database.bookDao()
    private val companionDao = database.companionDao()
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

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
    @Volatile
    private var chapterSegments: List<SentenceSegment> = emptyList()
    @Volatile
    private var segmentCursor: Int = 0
    private var playbackJob: Job? = null

    private var offlineTts: OfflineTts? = null
    private val piperTtsCache = LinkedHashMap<RussianPiperVoice, OfflineTts>(4, 0.75f, true)
    private val ttsLock = Any()

    private var androidTts: TextToSpeech? = null
    private val androidTtsReady = AtomicBoolean(false)
    private var androidTtsInitDeferred: CompletableDeferred<Boolean>? = null
    private val androidTtsLock = Any()

    @Volatile
    private var activeAudioTrack: AudioTrack? = null
    @Volatile
    private var currentTrackVolume: Float = 1.0f
    @Volatile
    private var pausedByLookup = false
    @Volatile
    private var pausedByAudioFocus = false
    @Volatile
    private var currentUtteranceDeferred: CompletableDeferred<Unit>? = null

    private var audioFocusRequest: AudioFocusRequest? = null

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByAudioFocus = false
                if (_state.value.isActive && _state.value.isPlaying) {
                    pauseInternal(abandonFocus = true)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (_state.value.isActive && _state.value.isPlaying) {
                    pausedByAudioFocus = true
                    pauseInternal(abandonFocus = false)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                currentTrackVolume = 0.25f
                runCatching { activeAudioTrack?.setVolume(0.25f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                currentTrackVolume = 1.0f
                runCatching { activeAudioTrack?.setVolume(1.0f) }
                if (pausedByAudioFocus && _state.value.isActive && !_state.value.isPlaying) {
                    pausedByAudioFocus = false
                    _state.value = _state.value.copy(isPlaying = true, statusError = null)
                    ImmersionAudioService.start(context)
                    launchPlaybackLoop()
                }
            }
        }
    }

    private enum class ResolvedBackend {
        KOKORO_EN,
        PIPER_RU,
        SYSTEM_TTS_GAPLESS
    }

    private data class PreparedAudioItem(
        val chapterIndex: Int,
        val segmentIndex: Int,
        val chapterTitle: String,
        val seg: SentenceSegment,
        val pcm16: ShortArray,
        val breathPcm: ShortArray,
        val sampleRate: Int,
        val wordTimings: List<Pair<Float, IntRange>>,
        val pacing: VocabPacingResult,
        val engineLabel: String,
        val isDialogueTurn: Boolean,
        val activeSpeakerName: String,
        val isFailure: Boolean = false
    )

    private data class QueuedPlaybackWindow(
        val windowId: Long,
        val startFrame: Long,
        val speechEndFrame: Long,
        val totalEndFrame: Long,
        val item: PreparedAudioItem
    )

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
        loreEntities: List<LoreEntity> = emptyList(),
        bookTitle: String = "",
        bookAuthor: String = "",
        coverPath: String? = null
    ) {
        currentBookId = bookId
        currentDoc = document
        currentWordMemoryProvider = wordMemoryProvider
        pausedByLookup = false
        pausedByAudioFocus = false
        if (loreEntities.isNotEmpty()) {
            knownCharacterNames = loreEntities
                .filter { it.category.equals("CHARACTER", ignoreCase = true) }
                .map { it.canonicalName }
        }
        val multiVoice = _state.value.multiVoiceCasting
        val detectedLang = detectEffectiveBookLanguage(document)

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

        if (bookId > 0L) {
            appScope.launch(Dispatchers.IO) {
                if (bookTitle.isBlank() || coverPath == null) {
                    val bookRow = runCatching { bookDao.getBookById(bookId) }.getOrNull()
                    if (bookRow != null) {
                        _state.value = _state.value.copy(
                            bookTitle = _state.value.bookTitle.ifBlank { bookRow.title },
                            bookAuthor = _state.value.bookAuthor.ifBlank { bookRow.authorNormalized },
                            coverPath = _state.value.coverPath ?: bookRow.coverPath
                        )
                    }
                }
                val savedList = companionDao.getVoiceCastSync(bookId)
                val savedByKey = savedList.associateBy { it.speakerKey }
                val loreNow = if (loreEntities.isNotEmpty()) loreEntities else companionDao.getLoreUpToSync(bookId, safeCh)
                val autoCast = DialogueVoiceCaster.buildAutoCastForLore(
                    bookId = bookId,
                    loreEntities = loreNow,
                    narratorVoice = _state.value.kokoroVoice,
                    existingCast = savedByKey
                ).toMutableList()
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

        val resolvedTitle = bookTitle.ifBlank { document.title.ifBlank { "BookPhone Audio" } }
        val resolvedAuthor = bookAuthor.ifBlank { document.author }
        val chapterTitle = document.chapters.getOrNull(safeCh)?.title.orEmpty()
            .ifBlank { "Chapter ${safeCh + 1}" }

        // Auto-select a downloaded Russian voice if current preferred Russian voice isn't installed yet
        val activeRuVoice = russianPiperManager.firstReadyVoice(_state.value.russianPiperVoice)
            ?: _state.value.russianPiperVoice

        _state.value = _state.value.copy(
            isActive = true,
            isPlaying = true,
            bookId = bookId,
            bookLanguage = detectedLang,
            bookTitle = resolvedTitle,
            bookAuthor = resolvedAuthor,
            chapterTitle = chapterTitle,
            coverPath = coverPath,
            chapterIndex = safeCh,
            russianPiperVoice = activeRuVoice,
            bufferedAheadCount = 0,
            statusError = null
        )
        syncCursorPreview()
        ImmersionAudioService.start(context)
        launchPlaybackLoop()
    }

    fun togglePlayPause() {
        val st = _state.value
        if (!st.isActive) return
        pausedByLookup = false
        pausedByAudioFocus = false
        if (st.isPlaying) {
            pauseInternal(abandonFocus = true)
        } else {
            _state.value = st.copy(isPlaying = true, statusError = null)
            ImmersionAudioService.start(context)
            launchPlaybackLoop()
        }
    }

    fun resumeFromExternal() {
        val st = _state.value
        if (!st.isActive || st.isPlaying) return
        pausedByLookup = false
        pausedByAudioFocus = false
        _state.value = st.copy(isPlaying = true, statusError = null)
        ImmersionAudioService.start(context)
        launchPlaybackLoop()
    }

    fun pauseFromSystemEvent(reason: String) {
        if (!_state.value.isActive) return
        android.util.Log.i("BookPhoneKokoro", "Pausing playback: $reason")
        pausedByLookup = false
        pausedByAudioFocus = false
        if (_state.value.isPlaying) {
            pauseInternal(abandonFocus = true)
        }
    }

    fun pauseForLookup() {
        if (_state.value.isActive && _state.value.isPlaying) {
            pausedByLookup = true
            pauseInternal(abandonFocus = false)
        }
    }

    fun resumeAfterLookup() {
        if (pausedByLookup && _state.value.isActive && !_state.value.isPlaying) {
            pausedByLookup = false
            _state.value = _state.value.copy(isPlaying = true)
            ImmersionAudioService.start(context)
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
            var nextCh = _state.value.chapterIndex + 1
            while (nextCh < doc.chapters.size) {
                val built = buildChapterSegments(
                    doc,
                    nextCh,
                    _state.value.multiVoiceCasting,
                    knownCharacterNames
                )
                if (built.isNotEmpty()) {
                    chapterSegments = built
                    segmentCursor = 0
                    val title = doc.chapters.getOrNull(nextCh)?.title.orEmpty().ifBlank { "Chapter ${nextCh + 1}" }
                    _state.value = _state.value.copy(chapterIndex = nextCh, chapterTitle = title)
                    break
                }
                nextCh++
            }
        }
        syncCursorPreview()
        persistCurrentCursorAsync()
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
            var prevCh = _state.value.chapterIndex - 1
            while (prevCh >= 0) {
                val built = buildChapterSegments(
                    doc,
                    prevCh,
                    _state.value.multiVoiceCasting,
                    knownCharacterNames
                )
                if (built.isNotEmpty()) {
                    chapterSegments = built
                    segmentCursor = (built.size - 1).coerceAtLeast(0)
                    val title = doc.chapters.getOrNull(prevCh)?.title.orEmpty().ifBlank { "Chapter ${prevCh + 1}" }
                    _state.value = _state.value.copy(chapterIndex = prevCh, chapterTitle = title)
                    break
                }
                prevCh--
            }
        }
        syncCursorPreview()
        persistCurrentCursorAsync()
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

    fun setRussianPiperVoice(voice: RussianPiperVoice) {
        val wasPlaying = _state.value.isPlaying
        _state.value = _state.value.copy(russianPiperVoice = voice)
        if (wasPlaying && _state.value.bookLanguage.equals("ru", ignoreCase = true)) {
            stopCurrentPlaybackJobs()
            launchPlaybackLoop()
        }
    }

    fun releaseRussianPiperVoice(voice: RussianPiperVoice) {
        synchronized(ttsLock) {
            piperTtsCache.remove(voice)?.let { inst ->
                runCatching { inst.release() }
            }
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
        pausedByAudioFocus = false
        persistCurrentCursorAsync()
        stopCurrentPlaybackJobs()
        abandonAudioFocus()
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
            activeSpeakerName = "",
            bufferedAheadCount = 0
        )
    }

    fun release() {
        stop()
        synchronized(ttsLock) {
            runCatching { offlineTts?.release() }
            offlineTts = null
            piperTtsCache.values.forEach { runCatching { it.release() } }
            piperTtsCache.clear()
        }
        runCatching {
            androidTts?.stop()
            androidTts?.shutdown()
        }
        androidTts = null
        androidTtsReady.set(false)
    }

    private fun pauseInternal(abandonFocus: Boolean) {
        persistCurrentCursorAsync()
        stopCurrentPlaybackJobs()
        if (abandonFocus) abandonAudioFocus()
        _state.value = _state.value.copy(
            isPlaying = false,
            isSynthesizing = false,
            bufferedAheadCount = 0
        )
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

    private fun requestAudioFocus(): Boolean {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
        audioFocusRequest = req
        currentTrackVolume = 1.0f
        val result = runCatching { audioManager.requestAudioFocus(req) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        return result != AudioManager.AUDIOFOCUS_REQUEST_FAILED
    }

    private fun abandonAudioFocus() {
        val req = audioFocusRequest ?: return
        audioFocusRequest = null
        runCatching { audioManager.abandonAudioFocusRequest(req) }
    }

    private fun syncCursorPreview() {
        val seg = chapterSegments.getOrNull(segmentCursor) ?: return
        val doc = currentDoc
        val chTitle = doc?.chapters?.getOrNull(seg.chapterIndex)?.title.orEmpty()
            .ifBlank { "Chapter ${seg.chapterIndex + 1}" }
        _state.value = _state.value.copy(
            chapterIndex = seg.chapterIndex,
            chapterTitle = chTitle,
            blockIndex = seg.blockIndex,
            wordStartInBlock = seg.startInBlock,
            wordEndInBlock = seg.endInBlock,
            sentencePreview = seg.text.take(110),
            isDialogueTurn = _state.value.multiVoiceCasting && seg.isDialogue,
            activeSpeakerName = if (_state.value.multiVoiceCasting && seg.isDialogue) seg.speakerDisplayName else ""
        )
    }

    private fun persistCurrentCursorAsync() {
        val doc = currentDoc ?: return
        val seg = chapterSegments.getOrNull(segmentCursor) ?: return
        persistReadingProgressAsync(doc, seg, finishedBook = false)
    }

    private fun persistReadingProgressAsync(
        doc: BookDocument,
        seg: SentenceSegment,
        finishedBook: Boolean = false
    ) {
        val bId = currentBookId
        if (bId <= 0L) return
        val chapter = doc.chapters.getOrNull(seg.chapterIndex) ?: return
        val charOffsetInChapter = computeBlockCharOffset(chapter, seg.blockIndex) + seg.startInBlock
        val charsBefore = doc.chapters.take(seg.chapterIndex).sumOf { it.estimatedCharCount }
        val progress = if (finishedBook) {
            1f
        } else {
            ((charsBefore + charOffsetInChapter).toFloat() / doc.totalEstimatedChars.toFloat()).coerceIn(0f, 1f)
        }
        val status = when {
            finishedBook || progress >= 0.98f -> ReadingStatus.FINISHED
            else -> ReadingStatus.READING
        }
        appScope.launch(Dispatchers.IO) {
            runCatching {
                bookDao.updateReadingProgress(
                    bookId = bId,
                    progress = progress,
                    chapterIndex = seg.chapterIndex,
                    pageIndex = 0,
                    charOffset = charOffsetInChapter,
                    totalChapters = doc.chapters.size,
                    totalPages = 0,
                    lastReadAt = System.currentTimeMillis(),
                    status = status
                )
            }
        }
    }

    private fun computeBlockCharOffset(chapter: BookChapter, targetBlockIndex: Int): Int {
        var acc = 0
        val limit = targetBlockIndex.coerceIn(0, chapter.blocks.size)
        for (i in 0 until limit) {
            acc += when (val block = chapter.blocks[i]) {
                is DocBlock.Heading -> block.text.length + 2
                is DocBlock.Paragraph -> block.text.length + 1
                is DocBlock.Quote -> block.text.length + (block.attribution?.length ?: 0) + 2
                is DocBlock.Poem -> block.lines.sumOf { it.length + 1 }
                is DocBlock.Image -> 200
                is DocBlock.Divider -> 20
            }
        }
        return acc
    }

    private fun detectEffectiveBookLanguage(doc: BookDocument): String {
        if (doc.language.equals("ru", ignoreCase = true)) return "ru"
        if (doc.language.equals("en", ignoreCase = true)) return "en"
        // Inspect first text blocks if metadata language was "unknown"
        val sample = doc.chapters.asSequence()
            .flatMap { it.blocks.asSequence() }
            .mapNotNull { blk ->
                when (blk) {
                    is DocBlock.Paragraph -> blk.text
                    is DocBlock.Heading -> blk.text
                    is DocBlock.Quote -> blk.text
                    else -> null
                }
            }
            .take(6)
            .joinToString(" ")
        val cyr = sample.count { it in '\u0400'..'\u04FF' }
        val lat = sample.count { it in 'A'..'Z' || it in 'a'..'z' }
        return if (cyr > lat) "ru" else "en"
    }

    private fun selectBackend(mode: ImmersionEngineMode, bookLang: String): ResolvedBackend {
        val isRu = bookLang.equals("ru", ignoreCase = true)
        if (mode == ImmersionEngineMode.ANDROID_TTS) return ResolvedBackend.SYSTEM_TTS_GAPLESS
        if (isRu) {
            return if (russianPiperManager.anyVoiceReady()) {
                ResolvedBackend.PIPER_RU
            } else {
                ResolvedBackend.SYSTEM_TTS_GAPLESS
            }
        }
        return if (kokoroManager.isReady()) {
            ResolvedBackend.KOKORO_EN
        } else {
            ResolvedBackend.SYSTEM_TTS_GAPLESS
        }
    }

    private fun launchPlaybackLoop() {
        stopCurrentPlaybackJobs()
        if (!requestAudioFocus()) {
            _state.value = _state.value.copy(
                isPlaying = false,
                isSynthesizing = false,
                statusError = "Another app currently holds audio focus."
            )
            return
        }
        playbackJob = appScope.launch(Dispatchers.Default) {
            try {
                val doc = currentDoc ?: return@launch
                val lang = _state.value.bookLanguage.ifBlank { detectEffectiveBookLanguage(doc) }
                val backend = selectBackend(_state.value.engineMode, lang)
                val ranGapless = runUnifiedGaplessStream(doc, lang, backend)
                if (!ranGapless) {
                    coroutineContext.ensureActive()
                    runAndroidTtsFallbackLoop(doc, lang)
                }
            } catch (_: CancellationException) {
                // Cleanly paused, skipped, or stopped
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    isPlaying = false,
                    isSynthesizing = false,
                    bufferedAheadCount = 0,
                    statusError = t.localizedMessage ?: t.message ?: "Audio playback error"
                )
                abandonAudioFocus()
            }
        }
    }

    /**
     * Unified gapless 3-ahead streaming engine shared by:
     *  - English Kokoro-82M (24 kHz)
     *  - Russian Piper VITS FP16 (22.05 kHz, with 97k 'ё' restoration & Russian Multi-Voice)
     *  - Gapless Android System TTS (renders WAV via synthesizeToFile() -> 5 ms RMS trim -> persistent AudioTrack!)
     *
     * Returns false ONLY if the selected backend cannot initialize (e.g., OEM System TTS refuses
     * synthesizeToFile on the first sentence), allowing an immediate seamless fallback to tts.speak().
     */
    private suspend fun runUnifiedGaplessStream(
        doc: BookDocument,
        bookLang: String,
        backend: ResolvedBackend
    ): Boolean {
        val isRussian = bookLang.equals("ru", ignoreCase = true)
        if (isRussian) {
            RussianTextNormalizer.warmUp(context)
            RussianIpaG2p.warmUp(context)
        }

        val kokoroTts: OfflineTts? = if (backend == ResolvedBackend.KOKORO_EN) {
            ensureKokoroInstance() ?: return false
        } else null

        if (backend == ResolvedBackend.PIPER_RU) {
            val baseVoice = russianPiperManager.firstReadyVoice(_state.value.russianPiperVoice) ?: return false
            ensureRussianPiperInstance(baseVoice) ?: return false
        }

        if (backend == ResolvedBackend.SYSTEM_TTS_GAPLESS) {
            val ready = ensureAndroidTts()
            if (!ready || androidTts == null) return false
        }

        val chapterCache = HashMap<Int, List<SentenceSegment>>()
        val startCh = _state.value.chapterIndex.coerceIn(0, (doc.chapters.size - 1).coerceAtLeast(0))
        chapterCache[startCh] = chapterSegments

        fun getCachedSegments(chIdx: Int): List<SentenceSegment> {
            return chapterCache.getOrPut(chIdx) {
                buildChapterSegments(
                    document = doc,
                    chapterIndex = chIdx,
                    multiVoiceCasting = _state.value.multiVoiceCasting,
                    knownCharacterNames = knownCharacterNames
                )
            }
        }

        fun findNextCursor(chIdx: Int, segIdx: Int): Pair<Int, Int>? {
            var ch = chIdx
            var idx = segIdx + 1
            while (ch < doc.chapters.size) {
                val list = getCachedSegments(ch)
                if (idx < list.size) return ch to idx
                ch++
                idx = 0
            }
            return null
        }

        var fallbackRequested = false

        coroutineScope {
            val preparedChannel = Channel<PreparedAudioItem>(capacity = 3)
            val bufferedCounter = AtomicInteger(0)

            // Producer: stays up to 3 sentences ahead, including cross-chapter lookahead
            val producerJob = launch(Dispatchers.Default) {
                try {
                    var prodCh = startCh
                    var prodIdx = segmentCursor
                    var producedAny = false

                    while (isActive && prodCh < doc.chapters.size) {
                        val segs = getCachedSegments(prodCh)
                        if (prodIdx >= segs.size) {
                            prodCh++
                            prodIdx = 0
                            continue
                        }
                        val seg = segs[prodIdx]
                        val curIdx = prodIdx
                        val nextPos = findNextCursor(prodCh, curIdx)
                        val nextSeg = nextPos?.let { (nCh, nIdx) -> getCachedSegments(nCh).getOrNull(nIdx) }

                        if (nextPos != null) {
                            prodCh = nextPos.first
                            prodIdx = nextPos.second
                        } else {
                            prodCh = doc.chapters.size
                        }

                        val normText = if (isRussian) {
                            RussianTextNormalizer.normalizeForSpeech(seg.text, context)
                        } else {
                            normalizeTextForKokoro(seg.text)
                        }
                        if (normText.isBlank()) continue

                        val stNow = _state.value
                        val pacing = computeVocabAwarePacing(
                            sentence = seg.text,
                            baseSpeed = stNow.baseSpeed,
                            enabled = stNow.vocabAwarePacing && !isRussian,
                            wordMemoryMap = currentWordMemoryProvider()
                        )
                        val isDialogueNow = stNow.multiVoiceCasting && seg.isDialogue
                        val chapterTitle = doc.chapters.getOrNull(seg.chapterIndex)?.title.orEmpty()
                            .ifBlank { "Chapter ${seg.chapterIndex + 1}" }

                        val synthStart = System.currentTimeMillis()
                        var rawSamples: FloatArray? = null
                        var sampleRate = 24000
                        var engineLabel = ""
                        var voiceLogTag = ""

                        when (backend) {
                            ResolvedBackend.KOKORO_EN -> {
                                val resolvedVoice = if (isDialogueNow) {
                                    DialogueVoiceCaster.resolveVoice(
                                        speakerKey = seg.speakerKey,
                                        speakerDisplayName = seg.speakerDisplayName,
                                        narratorVoice = stNow.kokoroVoice,
                                        savedCast = savedCastMap
                                    )
                                } else {
                                    stNow.kokoroVoice
                                }
                                engineLabel = "Kokoro · ${resolvedVoice.shortTag}"
                                voiceLogTag = "kokoro-sid=${resolvedVoice.sid}"
                                val audio = runCatching {
                                    synchronized(ttsLock) {
                                        kokoroTts!!.generate(
                                            text = normText,
                                            sid = resolvedVoice.sid,
                                            speed = pacing.effectiveSpeed
                                        )
                                    }
                                }.getOrNull()
                                if (audio != null && audio.samples.isNotEmpty()) {
                                    rawSamples = audio.samples
                                    sampleRate = audio.sampleRate.coerceAtLeast(8000)
                                }
                            }

                            ResolvedBackend.PIPER_RU -> {
                                val baseRuVoice = russianPiperManager.firstReadyVoice(stNow.russianPiperVoice)
                                    ?: RussianPiperVoice.IRINA
                                val chosenRuVoice = if (isDialogueNow) {
                                    val gender = DialogueVoiceCaster.inferGender(seg.speakerKey, seg.speakerDisplayName)
                                    val preferFemale = when (gender) {
                                        "F" -> true
                                        "M" -> false
                                        else -> null
                                    }
                                    russianPiperManager.resolveDialogueVoice(baseRuVoice, preferFemale)
                                } else {
                                    baseRuVoice
                                }
                                engineLabel = "Piper · ${chosenRuVoice.shortTag}"
                                voiceLogTag = "piper=${chosenRuVoice.displayName}"
                                val piper = ensureRussianPiperInstance(chosenRuVoice)
                                val ipa = RussianIpaG2p.textToPiperIpa(normText, context)
                                val codepoints = RussianIpaG2p.toCodepointsArray(ipa)
                                val audio = if (piper != null && codepoints.isNotEmpty()) {
                                    runCatching {
                                        synchronized(ttsLock) {
                                            val genCfg = GenerationConfig(
                                                silenceScale = 0.05f,
                                                speed = pacing.effectiveSpeed,
                                                sid = 0,
                                                phonemeCodepoints = codepoints
                                            )
                                            piper.generateWithConfig(text = "", config = genCfg)
                                        }
                                    }.getOrNull()
                                } else null
                                if (audio != null && audio.samples.isNotEmpty()) {
                                    rawSamples = audio.samples
                                    sampleRate = audio.sampleRate.coerceAtLeast(8000)
                                }
                            }

                            ResolvedBackend.SYSTEM_TTS_GAPLESS -> {
                                engineLabel = if (isRussian) "System TTS (RU · Gapless)" else "System TTS (Gapless)"
                                voiceLogTag = "sys-wav-${bookLang}"
                                val decoded = synthesizeAndroidTtsToFloatPcm(
                                    text = normText,
                                    bookLanguage = bookLang,
                                    accent = stNow.kokoroVoice.accent,
                                    speed = pacing.effectiveSpeed
                                )
                                if (decoded != null && decoded.samples.isNotEmpty()) {
                                    rawSamples = decoded.samples
                                    sampleRate = decoded.sampleRate
                                } else if (!producedAny) {
                                    // OEM System TTS doesn't support synthesizeToFile cleanly -> fallback immediately
                                    fallbackRequested = true
                                    break
                                }
                            }
                        }

                        val synthElapsed = System.currentTimeMillis() - synthStart
                        coroutineContext.ensureActive()

                        val samples = rawSamples
                        if (samples == null || samples.isEmpty()) {
                            preparedChannel.send(
                                PreparedAudioItem(
                                    chapterIndex = seg.chapterIndex,
                                    segmentIndex = curIdx,
                                    chapterTitle = chapterTitle,
                                    seg = seg,
                                    pcm16 = ShortArray(0),
                                    breathPcm = ShortArray(0),
                                    sampleRate = sampleRate,
                                    wordTimings = emptyList(),
                                    pacing = pacing,
                                    engineLabel = engineLabel,
                                    isDialogueTurn = isDialogueNow,
                                    activeSpeakerName = if (isDialogueNow) seg.speakerDisplayName else "",
                                    isFailure = true
                                )
                            )
                            continue
                        }

                        val trimmed = AudioStreamProcessor.trimSilenceAndConvertToPcm16(
                            samples = samples,
                            sampleRate = sampleRate
                        )
                        if (trimmed.pcm16.isEmpty()) continue

                        producedAny = true
                        val breathMs = AudioStreamProcessor.computeNaturalBreathMs(seg, nextSeg)
                        val breathPcm = AudioStreamProcessor.silencePcm(sampleRate, breathMs)
                        val wordTimings = computeWeightedWordTimeline(seg)
                        val aheadNow = bufferedCounter.incrementAndGet()

                        android.util.Log.i(
                            "BookPhoneKokoro",
                            "Gapless synth ch=${seg.chapterIndex} seg=$curIdx $voiceLogTag sr=$sampleRate " +
                                "rawMs=${trimmed.rawDurationMs} trimmedMs=${trimmed.trimmedDurationMs} " +
                                "(saved=${trimmed.totalTrimmedMs}ms) breathMs=$breathMs synthMs=$synthElapsed bufferedAhead=$aheadNow"
                        )

                        preparedChannel.send(
                            PreparedAudioItem(
                                chapterIndex = seg.chapterIndex,
                                segmentIndex = curIdx,
                                chapterTitle = chapterTitle,
                                seg = seg,
                                pcm16 = trimmed.pcm16,
                                breathPcm = breathPcm,
                                sampleRate = sampleRate,
                                wordTimings = wordTimings,
                                pacing = pacing,
                                engineLabel = engineLabel,
                                isDialogueTurn = isDialogueNow,
                                activeSpeakerName = if (isDialogueNow) seg.speakerDisplayName else ""
                            )
                        )
                    }
                } finally {
                    preparedChannel.close()
                }
            }

            _state.value = _state.value.copy(isSynthesizing = true)

            var track: AudioTrack? = null
            var trackSampleRate = 0
            var karaokeJob: Job? = null
            val windowsLock = Any()
            val queuedWindows = ArrayDeque<QueuedPlaybackWindow>()
            var totalFramesWritten = 0L
            var nextWindowId = 1L
            val finishedWritingAll = AtomicBoolean(false)
            var lastWrittenSegment: SentenceSegment? = null

            fun openPersistentTrack(sampleRate: Int): AudioTrack {
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)
                val bufferBytes = maxOf(minBuf * 3, sampleRate)
                val built = AudioTrack.Builder()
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
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                runCatching { built.setVolume(currentTrackVolume) }
                activeAudioTrack = built
                built.play()
                android.util.Log.i(
                    "BookPhoneKokoro",
                    "Opened SINGLE persistent AudioTrack @ ${sampleRate}Hz (backend=$backend, bufferBytes=$bufferBytes)"
                )
                return built
            }

            fun startFrameLockedKaraokeTracker(activeTrack: AudioTrack): Job {
                return launch(Dispatchers.Default) {
                    var lastWinId = -1L
                    var lastWordStart = -1
                    var lastWordEnd = -1
                    var segmentsSinceSave = 0
                    while (isActive && activeAudioTrack === activeTrack) {
                        val head = runCatching {
                            activeTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        }.getOrDefault(0L)

                        val activeWin = synchronized(windowsLock) {
                            while (queuedWindows.size > 1 && head >= queuedWindows.first().totalEndFrame) {
                                queuedWindows.removeFirst()
                            }
                            queuedWindows.firstOrNull { head in it.startFrame until it.totalEndFrame }
                                ?: queuedWindows.lastOrNull { it.startFrame <= head }
                                ?: queuedWindows.firstOrNull()
                        }

                        if (activeWin != null) {
                            val item = activeWin.item
                            val seg = item.seg
                            val speechLen = (activeWin.speechEndFrame - activeWin.startFrame).coerceAtLeast(1L)
                            val frac = ((head - activeWin.startFrame).toFloat() / speechLen.toFloat()).coerceIn(0f, 0.999f)
                            val span = item.wordTimings.lastOrNull { it.first <= frac }?.second
                            val wStart = if (span != null) seg.startInBlock + span.first else seg.startInBlock
                            val wEnd = if (span != null) seg.startInBlock + span.last + 1 else seg.endInBlock

                            if (activeWin.windowId != lastWinId) {
                                lastWinId = activeWin.windowId
                                lastWordStart = wStart
                                lastWordEnd = wEnd

                                val chapterChanged = seg.chapterIndex != _state.value.chapterIndex
                                if (chapterChanged) {
                                    chapterSegments = getCachedSegments(seg.chapterIndex)
                                }
                                segmentCursor = item.segmentIndex

                                _state.value = _state.value.copy(
                                    isSynthesizing = false,
                                    chapterIndex = seg.chapterIndex,
                                    chapterTitle = item.chapterTitle,
                                    blockIndex = seg.blockIndex,
                                    wordStartInBlock = wStart,
                                    wordEndInBlock = wEnd,
                                    sentencePreview = seg.text.take(110),
                                    effectiveSpeed = item.pacing.effectiveSpeed,
                                    isVocabSlowed = item.pacing.isSlowed,
                                    vocabSlowWordCount = item.pacing.learningWordCount,
                                    activeEngineLabel = item.engineLabel,
                                    isDialogueTurn = item.isDialogueTurn,
                                    activeSpeakerName = item.activeSpeakerName,
                                    bufferedAheadCount = bufferedCounter.get().coerceAtLeast(0),
                                    statusError = null
                                )

                                segmentsSinceSave++
                                if (chapterChanged || segmentsSinceSave >= 4) {
                                    segmentsSinceSave = 0
                                    persistReadingProgressAsync(doc, seg, finishedBook = false)
                                }
                            } else if (wStart != lastWordStart || wEnd != lastWordEnd) {
                                lastWordStart = wStart
                                lastWordEnd = wEnd
                                _state.value = _state.value.copy(
                                    wordStartInBlock = wStart,
                                    wordEndInBlock = wEnd,
                                    bufferedAheadCount = bufferedCounter.get().coerceAtLeast(0)
                                )
                            }
                        }

                        if (finishedWritingAll.get() && head >= totalFramesWritten) break
                        delay(30L)
                    }
                }
            }

            suspend fun writePcmChunks(activeTrack: AudioTrack, data: ShortArray) {
                var offset = 0
                val chunkSize = 2048
                while (offset < data.size) {
                    coroutineContext.ensureActive()
                    val toWrite = minOf(chunkSize, data.size - offset)
                    val written = activeTrack.write(data, offset, toWrite)
                    if (written <= 0) break
                    offset += written
                }
            }

            var consecutiveFailures = 0
            var abortedByError = false
            try {
                for (item in preparedChannel) {
                    coroutineContext.ensureActive()
                    if (item.isFailure) {
                        consecutiveFailures++
                        if (consecutiveFailures >= 2) {
                            abortedByError = true
                            _state.value = _state.value.copy(
                                isPlaying = false,
                                isSynthesizing = false,
                                bufferedAheadCount = 0,
                                statusError = when (backend) {
                                    ResolvedBackend.KOKORO_EN -> "Kokoro produced no audio. Try re-downloading the voice pack or switch to System TTS."
                                    ResolvedBackend.PIPER_RU -> "Russian Piper voice produced no audio. Try re-downloading the voice or switch to System TTS."
                                    ResolvedBackend.SYSTEM_TTS_GAPLESS -> "System TTS produced no audio. Check installed TTS language data."
                                }
                            )
                            break
                        }
                        continue
                    }
                    consecutiveFailures = 0
                    val remAhead = bufferedCounter.decrementAndGet().coerceAtLeast(0)

                    val activeTrack = track ?: openPersistentTrack(item.sampleRate).also { opened ->
                        trackSampleRate = item.sampleRate
                        track = opened
                        karaokeJob = startFrameLockedKaraokeTracker(opened)
                        _state.value = _state.value.copy(isSynthesizing = false, bufferedAheadCount = remAhead)
                    }

                    val startFrame = totalFramesWritten
                    val speechEndFrame = startFrame + item.pcm16.size
                    val totalEndFrame = speechEndFrame + item.breathPcm.size
                    val win = QueuedPlaybackWindow(
                        windowId = nextWindowId++,
                        startFrame = startFrame,
                        speechEndFrame = speechEndFrame,
                        totalEndFrame = totalEndFrame,
                        item = item
                    )
                    synchronized(windowsLock) {
                        queuedWindows.addLast(win)
                    }

                    writePcmChunks(activeTrack, item.pcm16)
                    if (item.breathPcm.isNotEmpty()) {
                        writePcmChunks(activeTrack, item.breathPcm)
                    }
                    totalFramesWritten = totalEndFrame
                    lastWrittenSegment = item.seg
                }

                val finalTrack = track
                if (!fallbackRequested && !abortedByError && finalTrack != null) {
                    finishedWritingAll.set(true)
                    val startHead = runCatching {
                        finalTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                    }.getOrDefault(totalFramesWritten)
                    val remainingFrames = (totalFramesWritten - startHead).coerceAtLeast(0L)
                    val maxWaitMs = ((remainingFrames * 1000L) / trackSampleRate.coerceAtLeast(8000)) + 250L
                    val deadline = System.currentTimeMillis() + maxWaitMs.coerceAtMost(4000L)
                    while (System.currentTimeMillis() < deadline) {
                        coroutineContext.ensureActive()
                        val head = runCatching {
                            finalTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        }.getOrDefault(totalFramesWritten)
                        if (head >= totalFramesWritten) break
                        delay(35L)
                    }
                    lastWrittenSegment?.let { persistReadingProgressAsync(doc, it, finishedBook = true) }
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        isSynthesizing = false,
                        bufferedAheadCount = 0,
                        sentencePreview = "Finished book narration"
                    )
                    abandonAudioFocus()
                } else if (!fallbackRequested && !abortedByError && track == null) {
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        isSynthesizing = false,
                        bufferedAheadCount = 0,
                        sentencePreview = "Finished book narration"
                    )
                    abandonAudioFocus()
                }
            } finally {
                producerJob.cancel()
                karaokeJob?.cancel()
                val t = track
                if (t != null) {
                    if (activeAudioTrack === t) activeAudioTrack = null
                    runCatching {
                        if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.pause()
                        t.flush()
                        t.stop()
                        t.release()
                    }
                }
            }
        }
        return !fallbackRequested
    }

    /**
     * Synthesizes a single sentence via Android TextToSpeech.synthesizeToFile() into a temporary
     * WAV file, parses its 16-bit PCM waveform into memory, and deletes the temp file immediately.
     */
    private suspend fun synthesizeAndroidTtsToFloatPcm(
        text: String,
        bookLanguage: String,
        accent: String,
        speed: Float
    ): AudioStreamProcessor.DecodedWavPcm? {
        val tts = androidTts ?: return null
        val locale = when {
            bookLanguage.equals("ru", ignoreCase = true) -> Locale.forLanguageTag("ru-RU")
            accent == "UK" -> Locale.UK
            else -> Locale.US
        }
        val tmpFile = File(context.cacheDir, "bp_tts_${UUID.randomUUID()}.wav")
        val uttId = "bp_wav_${UUID.randomUUID()}"
        val done = CompletableDeferred<Boolean>()
        try {
            val startedOk = synchronized(androidTtsLock) {
                runCatching { tts.language = locale }
                runCatching { tts.setSpeechRate(speed) }
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == uttId) done.complete(true)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        if (utteranceId == uttId) done.complete(false)
                    }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (utteranceId == uttId) done.complete(false)
                    }
                })
                tts.synthesizeToFile(text, Bundle(), tmpFile, uttId) == TextToSpeech.SUCCESS
            }
            if (!startedOk) return null
            val ok = withTimeoutOrNull(14_000L) { done.await() } ?: false
            if (!ok || !tmpFile.exists() || tmpFile.length() < 128L) return null
            val bytes = withContext(Dispatchers.IO) { tmpFile.readBytes() }
            return AudioStreamProcessor.parseWavToFloatPcm(bytes)
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { tmpFile.delete() }
        }
    }

    private suspend fun runAndroidTtsFallbackLoop(doc: BookDocument, bookLang: String) {
        val isRussian = bookLang.equals("ru", ignoreCase = true)
        var consecutiveFailures = 0
        var segmentsSinceSave = 0
        while (true) {
            coroutineContext.ensureActive()
            if (segmentCursor >= chapterSegments.size) {
                val nextCh = _state.value.chapterIndex + 1
                if (nextCh < doc.chapters.size) {
                    chapterSegments = buildChapterSegments(
                        doc,
                        nextCh,
                        _state.value.multiVoiceCasting,
                        knownCharacterNames
                    )
                    segmentCursor = 0
                    val title = doc.chapters.getOrNull(nextCh)?.title.orEmpty().ifBlank { "Chapter ${nextCh + 1}" }
                    _state.value = _state.value.copy(chapterIndex = nextCh, chapterTitle = title)
                    if (chapterSegments.isEmpty()) continue
                } else {
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        isSynthesizing = false,
                        sentencePreview = "Finished book narration"
                    )
                    abandonAudioFocus()
                    break
                }
            }

            val seg = chapterSegments[segmentCursor]
            val st = _state.value
            val pacing = computeVocabAwarePacing(
                sentence = seg.text,
                baseSpeed = st.baseSpeed,
                enabled = st.vocabAwarePacing && !isRussian,
                wordMemoryMap = currentWordMemoryProvider()
            )
            val resolvedVoice = st.kokoroVoice
            val isDialogueNow = st.multiVoiceCasting && seg.isDialogue
            val engineLabel = if (isRussian) "System TTS (RU)" else "System TTS (${resolvedVoice.accent})"
            val chTitle = doc.chapters.getOrNull(seg.chapterIndex)?.title.orEmpty()
                .ifBlank { "Chapter ${seg.chapterIndex + 1}" }

            _state.value = _state.value.copy(
                isSynthesizing = false,
                chapterIndex = seg.chapterIndex,
                chapterTitle = chTitle,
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

            val spokeOk = speakWithAndroidTts(seg, bookLang, resolvedVoice.accent, pacing.effectiveSpeed)
            coroutineContext.ensureActive()
            if (!spokeOk) {
                consecutiveFailures++
                if (consecutiveFailures >= 2) {
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        isSynthesizing = false,
                        statusError = if (isRussian) {
                            "System TTS failed. Download an offline Russian Piper voice in Audio Settings."
                        } else {
                            "System TTS failed. Check Android TTS language data or download Kokoro-82M."
                        }
                    )
                    abandonAudioFocus()
                    break
                }
            } else {
                consecutiveFailures = 0
                segmentsSinceSave++
                if (segmentsSinceSave >= 4) {
                    segmentsSinceSave = 0
                    persistReadingProgressAsync(doc, seg, finishedBook = false)
                }
            }
            segmentCursor++
        }
    }

    private fun ensureKokoroInstance(): OfflineTts? {
        synchronized(ttsLock) {
            offlineTts?.let { return it }
            val paths = kokoroManager.resolvePaths() ?: return null
            val threads = AudioStreamProcessor.optimalKokoroThreads(Runtime.getRuntime().availableProcessors())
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
                numThreads = threads,
                debug = false,
                provider = "cpu"
            )
            val cfg = OfflineTtsConfig(
                model = modelCfg,
                maxNumSentences = 1,
                silenceScale = 0.05f
            )
            val instance = OfflineTts(assetManager = null, config = cfg)
            android.util.Log.i(
                "BookPhoneKokoro",
                "Kokoro OfflineTts ready: sampleRate=${instance.sampleRate()}, speakers=${instance.numSpeakers()}, threads=$threads"
            )
            offlineTts = instance
            return instance
        }
    }

    private fun ensureRussianPiperInstance(voice: RussianPiperVoice): OfflineTts? {
        synchronized(ttsLock) {
            piperTtsCache[voice]?.let { return it }
            val paths = russianPiperManager.resolvePaths(voice) ?: return null
            // Keep at most 2 Russian Piper instances resident (e.g. Narrator + Dialogue) to cap RAM
            while (piperTtsCache.size >= 2) {
                val eldestKey = piperTtsCache.keys.firstOrNull() ?: break
                piperTtsCache.remove(eldestKey)?.let { runCatching { it.release() } }
            }
            val threads = AudioStreamProcessor.optimalKokoroThreads(Runtime.getRuntime().availableProcessors())
            val vitsCfg = OfflineTtsVitsModelConfig(
                model = paths.modelPath,
                lexicon = "",
                tokens = paths.tokensPath,
                dataDir = paths.dataDirPath,
                dictDir = ""
            )
            val modelCfg = OfflineTtsModelConfig(
                vits = vitsCfg,
                numThreads = threads,
                debug = false,
                provider = "cpu"
            )
            val cfg = OfflineTtsConfig(
                model = modelCfg,
                maxNumSentences = 1,
                silenceScale = 0.05f
            )
            val instance = OfflineTts(assetManager = null, config = cfg)
            android.util.Log.i(
                "BookPhoneKokoro",
                "Russian Piper VITS ready (${voice.displayName}): sampleRate=${instance.sampleRate()}, threads=$threads"
            )
            piperTtsCache[voice] = instance
            return instance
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

        val status = tts.speak(seg.text, TextToSpeech.QUEUE_FLUSH, Bundle(), uttId)
        if (status != TextToSpeech.SUCCESS) {
            fallbackTimer.cancel()
            if (currentUtteranceDeferred === compatDone) currentUtteranceDeferred = null
            return false
        }

        return try {
            val spokeStartMs = System.currentTimeMillis()
            val ok = done.await()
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
        fun normalizeTextForKokoro(raw: String): String {
            val cleaned = raw
                .replace('\u2014', ',')
                .replace('\u2013', ',')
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
