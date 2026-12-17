package com.bookphone.app.data.audio

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

enum class RussianPiperVoice(
    val id: String,
    val displayName: String,
    val gender: String,
    val styleLabel: String,
    val archiveUrl: String,
    val approxSizeLabel: String
) {
    IRINA(
        id = "vits-piper-ru_RU-irina-medium-fp16",
        displayName = "Irina",
        gender = "Female",
        styleLabel = "Warm Literary (RU)",
        archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ru_RU-irina-medium-fp16.tar.bz2",
        approxSizeLabel = "~34 MB"
    ),
    RUSLAN(
        id = "vits-piper-ru_RU-ruslan-medium-fp16",
        displayName = "Ruslan",
        gender = "Male",
        styleLabel = "Deep Narrator (RU)",
        archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ru_RU-ruslan-medium-fp16.tar.bz2",
        approxSizeLabel = "~34 MB"
    ),
    DENIS(
        id = "vits-piper-ru_RU-denis-medium-fp16",
        displayName = "Denis",
        gender = "Male",
        styleLabel = "Calm Studio (RU)",
        archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ru_RU-denis-medium-fp16.tar.bz2",
        approxSizeLabel = "~34 MB"
    ),
    DMITRI(
        id = "vits-piper-ru_RU-dmitri-medium-fp16",
        displayName = "Dmitri",
        gender = "Male",
        styleLabel = "Expressive (RU)",
        archiveUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-ru_RU-dmitri-medium-fp16.tar.bz2",
        approxSizeLabel = "~34 MB"
    );

    val shortTag: String get() = "$displayName (RU)"

    companion object {
        fun fromId(id: String): RussianPiperVoice = entries.firstOrNull { it.id == id } ?: IRINA
    }
}

sealed class RussianVoiceDownloadState {
    data object NotDownloaded : RussianVoiceDownloadState()
    data class Downloading(val progress: Float, val detail: String) : RussianVoiceDownloadState()
    data class Extracting(val progress: Float, val detail: String) : RussianVoiceDownloadState()
    data object Ready : RussianVoiceDownloadState()
    data class Error(val message: String) : RussianVoiceDownloadState()
}

data class RussianPiperModelPaths(
    val modelPath: String,
    val tokensPath: String,
    val dataDirPath: String
)

data class RussianPiperPackState(
    val voiceStates: Map<RussianPiperVoice, RussianVoiceDownloadState> = emptyMap(),
    val activeDownloadVoice: RussianPiperVoice? = null
) {
    val readyVoices: Set<RussianPiperVoice>
        get() = voiceStates.filterValues { it is RussianVoiceDownloadState.Ready }.keys

    fun isReady(voice: RussianPiperVoice): Boolean =
        voiceStates[voice] is RussianVoiceDownloadState.Ready

    val anyReady: Boolean get() = readyVoices.isNotEmpty()
}

/**
 * Manages on-demand 100% offline Russian neural voices (Piper VITS medium FP16 via sherpa-onnx).
 * Each voice pack (~34 MB) bundles its ONNX model, tokens, and espeak-ng-data directory and
 * streams through BookPhone's unified gapless 3-ahead AudioTrack engine.
 */
class RussianPiperModelManager(
    private val context: Context,
    private val appScope: CoroutineScope
) {
    private val rootDir: File
        get() = File(context.filesDir, "tts_models/piper_ru").apply { mkdirs() }

    private fun voiceDir(voice: RussianPiperVoice): File = File(rootDir, voice.id)

    private val _state = MutableStateFlow(scanAllStates())
    val state: StateFlow<RussianPiperPackState> = _state.asStateFlow()

    private var downloadJob: Job? = null

    private fun scanAllStates(): RussianPiperPackState {
        val map = RussianPiperVoice.entries.associateWith { voice ->
            if (isVoiceReady(voice)) RussianVoiceDownloadState.Ready else RussianVoiceDownloadState.NotDownloaded
        }
        return RussianPiperPackState(voiceStates = map, activeDownloadVoice = null)
    }

    fun isVoiceReady(voice: RussianPiperVoice): Boolean = resolvePaths(voice) != null

    fun anyVoiceReady(): Boolean = RussianPiperVoice.entries.any { isVoiceReady(it) }

    fun firstReadyVoice(preferred: RussianPiperVoice): RussianPiperVoice? {
        if (isVoiceReady(preferred)) return preferred
        return RussianPiperVoice.entries.firstOrNull { isVoiceReady(it) }
    }

    /**
     * Picks a contrasting downloaded Russian voice for dialogue turns when 2+ voices are installed
     * (e.g., Irina for female lines / narration and Ruslan or Denis for male dialogue).
     */
    fun resolveDialogueVoice(
        narratorVoice: RussianPiperVoice,
        preferFemale: Boolean?
    ): RussianPiperVoice {
        val ready = RussianPiperVoice.entries.filter { isVoiceReady(it) }
        if (ready.size <= 1) return ready.firstOrNull() ?: narratorVoice

        if (preferFemale == true) {
            ready.firstOrNull { it.gender == "Female" && it != narratorVoice }?.let { return it }
            ready.firstOrNull { it.gender == "Female" }?.let { return it }
        } else if (preferFemale == false) {
            ready.firstOrNull { it.gender == "Male" && it != narratorVoice }?.let { return it }
            ready.firstOrNull { it.gender == "Male" }?.let { return it }
        }
        return ready.firstOrNull { it != narratorVoice } ?: narratorVoice
    }

    fun resolvePaths(voice: RussianPiperVoice): RussianPiperModelPaths? {
        val dir = voiceDir(voice)
        if (!dir.exists() || !dir.isDirectory) return null
        val onnx = dir.listFiles()?.firstOrNull {
            it.isFile && it.name.endsWith(".onnx", ignoreCase = true) && it.length() > 500_000L
        } ?: return null
        val tokens = File(dir, "tokens.txt")
        val espeakDir = File(dir, "espeak-ng-data")
        if (!tokens.exists() || !espeakDir.exists() || !espeakDir.isDirectory) return null
        return RussianPiperModelPaths(
            modelPath = onnx.absolutePath,
            tokensPath = tokens.absolutePath,
            dataDirPath = espeakDir.absolutePath
        )
    }

    fun startDownload(voice: RussianPiperVoice) {
        if (downloadJob?.isActive == true) return
        if (isVoiceReady(voice)) {
            updateVoiceState(voice, RussianVoiceDownloadState.Ready, active = null)
            return
        }

        downloadJob = appScope.launch(Dispatchers.IO) {
            val archiveFile = File(rootDir, "${voice.id}.tar.bz2.tmp")
            val stageDir = File(rootDir, "${voice.id}_stage")
            try {
                updateVoiceState(
                    voice,
                    RussianVoiceDownloadState.Downloading(0.01f, "Connecting to GitHub Releases..."),
                    active = voice
                )
                downloadFileWithProgress(voice.archiveUrl, archiveFile) { frac, downloadedMb, totalMb ->
                    val detail = if (totalMb > 0f) {
                        String.format(java.util.Locale.US, "%.1f / %.1f MB", downloadedMb, totalMb)
                    } else {
                        String.format(java.util.Locale.US, "%.1f MB downloaded", downloadedMb)
                    }
                    updateVoiceState(
                        voice,
                        RussianVoiceDownloadState.Downloading(frac.coerceIn(0.01f, 0.99f), detail),
                        active = voice
                    )
                }

                coroutineContext.ensureActive()
                updateVoiceState(
                    voice,
                    RussianVoiceDownloadState.Extracting(0.1f, "Unpacking ${voice.displayName} neural voice..."),
                    active = voice
                )

                if (stageDir.exists()) stageDir.deleteRecursively()
                stageDir.mkdirs()
                extractTarBz2(archiveFile, stageDir) { extractedFiles ->
                    val frac = (extractedFiles / 150f).coerceIn(0.1f, 0.96f)
                    updateVoiceState(
                        voice,
                        RussianVoiceDownloadState.Extracting(frac, "Extracting voice files ($extractedFiles)..."),
                        active = voice
                    )
                }

                coroutineContext.ensureActive()
                val nestedRoot = stageDir.listFiles()?.firstOrNull {
                    it.isDirectory && File(it, "tokens.txt").exists()
                } ?: stageDir

                val targetDir = voiceDir(voice)
                if (targetDir.exists()) targetDir.deleteRecursively()
                if (!nestedRoot.renameTo(targetDir)) {
                    nestedRoot.copyRecursively(targetDir, overwrite = true)
                }
                stageDir.deleteRecursively()
                archiveFile.delete()

                if (isVoiceReady(voice)) {
                    updateVoiceState(voice, RussianVoiceDownloadState.Ready, active = null)
                } else {
                    targetDir.deleteRecursively()
                    updateVoiceState(
                        voice,
                        RussianVoiceDownloadState.Error("Voice archive unpacked incompletely. Please retry."),
                        active = null
                    )
                }
            } catch (_: CancellationException) {
                archiveFile.delete()
                stageDir.deleteRecursively()
                updateVoiceState(voice, RussianVoiceDownloadState.NotDownloaded, active = null)
            } catch (t: Throwable) {
                archiveFile.delete()
                stageDir.deleteRecursively()
                updateVoiceState(
                    voice,
                    RussianVoiceDownloadState.Error(t.localizedMessage ?: t.message ?: "Download failed"),
                    active = null
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _state.value = scanAllStates()
    }

    fun deleteVoice(voice: RussianPiperVoice) {
        if (_state.value.activeDownloadVoice == voice) {
            downloadJob?.cancel()
            downloadJob = null
        }
        runCatching { voiceDir(voice).deleteRecursively() }
        updateVoiceState(voice, RussianVoiceDownloadState.NotDownloaded, active = _state.value.activeDownloadVoice)
    }

    private fun updateVoiceState(
        voice: RussianPiperVoice,
        newState: RussianVoiceDownloadState,
        active: RussianPiperVoice?
    ) {
        val current = _state.value
        val updated = current.voiceStates.toMutableMap()
        updated[voice] = newState
        _state.value = current.copy(voiceStates = updated, activeDownloadVoice = active)
    }

    private suspend fun downloadFileWithProgress(
        urlString: String,
        target: File,
        onProgress: (Float, Float, Float) -> Unit
    ) {
        var currentUrl = urlString
        var conn: HttpURLConnection? = null
        for (redirect in 0 until 6) {
            val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 45_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "BookPhone-Android/2.5")
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) throw IllegalStateException("Redirect missing Location header")
                currentUrl = loc
            } else if (code in 200..299) {
                conn = c
                break
            } else {
                c.disconnect()
                throw IllegalStateException("Server returned HTTP $code while downloading Russian voice")
            }
        }
        val activeConn = conn ?: throw IllegalStateException("Too many redirects while downloading Russian voice")
        try {
            val totalBytes = activeConn.contentLengthLong.coerceAtLeast(0L)
            val totalMb = totalBytes / (1024f * 1024f)
            activeConn.inputStream.use { rawIn ->
                FileOutputStream(target).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var readTotal = 0L
                    var lastEmit = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = rawIn.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        readTotal += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 160L) {
                            lastEmit = now
                            val frac = if (totalBytes > 0L) readTotal.toFloat() / totalBytes.toFloat() else 0.35f
                            onProgress(frac, readTotal / (1024f * 1024f), totalMb)
                        }
                    }
                    onProgress(1f, readTotal / (1024f * 1024f), totalMb)
                }
            }
        } finally {
            activeConn.disconnect()
        }
    }

    private suspend fun extractTarBz2(
        archive: File,
        destDir: File,
        onFileExtracted: (Int) -> Unit
    ) {
        val canonicalDest = destDir.canonicalPath
        var count = 0
        FileInputStream(archive).use { fis ->
            BufferedInputStream(fis, 64 * 1024).use { bis ->
                BZip2CompressorInputStream(bis, true).use { bzIn ->
                    TarArchiveInputStream(bzIn).use { tar ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val entry = tar.nextEntry ?: break
                            val outFile = File(destDir, entry.name)
                            if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                                continue
                            }
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos ->
                                    while (true) {
                                        val n = tar.read(buf)
                                        if (n <= 0) break
                                        fos.write(buf, 0, n)
                                    }
                                }
                                count++
                                if (count % 12 == 0) onFileExtracted(count)
                            }
                        }
                    }
                }
            }
        }
    }
}
