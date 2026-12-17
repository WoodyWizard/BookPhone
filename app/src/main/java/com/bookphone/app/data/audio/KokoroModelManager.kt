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

enum class KokoroVoice(
    val sid: Int,
    val displayName: String,
    val accent: String,
    val gender: String
) {
    AF_BELLA(1, "Bella", "US", "Female"),
    AF_SARAH(3, "Sarah", "US", "Female"),
    AF_NICOLE(2, "Nicole", "US", "Female"),
    AF_SKY(4, "Sky", "US", "Female"),
    AF_DEFAULT(0, "Heart", "US", "Female"),
    AM_ADAM(5, "Adam", "US", "Male"),
    AM_MICHAEL(6, "Michael", "US", "Male"),
    BF_EMMA(7, "Emma", "UK", "Female"),
    BF_ISABELLA(8, "Isabella", "UK", "Female"),
    BM_GEORGE(9, "George", "UK", "Male"),
    BM_LEWIS(10, "Lewis", "UK", "Male");

    val shortTag: String get() = "$displayName ($accent)"

    companion object {
        fun fromSid(sid: Int): KokoroVoice = entries.firstOrNull { it.sid == sid } ?: AF_BELLA
    }
}

sealed class KokoroModelState {
    data object NotDownloaded : KokoroModelState()
    data class Downloading(val progress: Float, val detail: String) : KokoroModelState()
    data class Extracting(val progress: Float, val detail: String) : KokoroModelState()
    data object Ready : KokoroModelState()
    data class Error(val message: String) : KokoroModelState()
}

data class KokoroModelPaths(
    val modelPath: String,
    val voicesPath: String,
    val tokensPath: String,
    val lexiconPath: String,
    val dataDirPath: String
)

/**
 * Manages the on-demand 98 MB Kokoro-82M int8 ONNX neural TTS model pack (11 US/UK voices).
 * Downloads from official k2-fsa/sherpa-onnx GitHub Releases and unpacks safely into filesDir.
 */
class KokoroModelManager(
    private val context: Context,
    private val appScope: CoroutineScope
) {
    companion object {
        const val MODEL_DIR_NAME = "kokoro-int8-en-v0_19"
        const val LEXICON_FILE_NAME = "lexicon-en-us.txt"
        const val BUNDLED_LEXICON_ASSET = "kokoro_lexicon_en_us.txt"
        const val DOWNLOAD_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-en-v0_19.tar.bz2"
        const val APPROX_SIZE_LABEL = "~98 MB"
    }

    private val rootDir: File
        get() = File(context.filesDir, "tts_models").apply { mkdirs() }

    private val modelDir: File
        get() = File(rootDir, MODEL_DIR_NAME)

    private val _state = MutableStateFlow(checkCurrentState())
    val state: StateFlow<KokoroModelState> = _state.asStateFlow()

    private var downloadJob: Job? = null

    fun isReady(): Boolean {
        val dir = modelDir
        val model = File(dir, "model.int8.onnx")
        val voices = File(dir, "voices.bin")
        val tokens = File(dir, "tokens.txt")
        return model.exists() && model.length() > 1_000_000L &&
            voices.exists() && voices.length() > 10_000L &&
            tokens.exists()
    }

    /**
     * Resolves Kokoro-82M paths and ensures the sherpa-onnx >= 2.0 required English phoneme lexicon
     * (`lexicon-en-us.txt`) is unpacked from the bundled 1.2 MB gzip asset into the model folder.
     */
    fun resolvePaths(): KokoroModelPaths? {
        if (!isReady()) return null
        val dir = modelDir
        val model = File(dir, "model.int8.onnx")
        val voices = File(dir, "voices.bin")
        val tokens = File(dir, "tokens.txt")
        val dataDir = File(dir, "espeak-ng-data")
        val lexicon = ensureLexiconUnpacked(dir) ?: return null
        return KokoroModelPaths(
            modelPath = model.absolutePath,
            voicesPath = voices.absolutePath,
            tokensPath = tokens.absolutePath,
            lexiconPath = lexicon.absolutePath,
            dataDirPath = if (dataDir.exists() && dataDir.isDirectory) dataDir.absolutePath else ""
        )
    }

    @Synchronized
    private fun ensureLexiconUnpacked(dir: File): File? {
        val target = File(dir, LEXICON_FILE_NAME)
        if (target.exists() && target.length() > 1_000_000L) return target
        val tmp = File(dir, "$LEXICON_FILE_NAME.tmp")
        return try {
            dir.mkdirs()
            context.assets.open(BUNDLED_LEXICON_ASSET).use { assetStream ->
                BufferedInputStream(assetStream, 64 * 1024).use { bis ->
                    FileOutputStream(tmp).use { fos ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = bis.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            if (target.exists() && target.length() > 1_000_000L) target else null
        } catch (t: Throwable) {
            android.util.Log.e("BookPhoneKokoro", "Failed to unpack Kokoro lexicon asset", t)
            tmp.delete()
            null
        }
    }

    fun installedSizeMb(): Int {
        val dir = modelDir
        if (!dir.exists()) return 0
        val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return (bytes / (1024L * 1024L)).toInt()
    }

    fun startDownload() {
        if (isReady()) {
            _state.value = KokoroModelState.Ready
            return
        }
        if (downloadJob?.isActive == true) return

        downloadJob = appScope.launch(Dispatchers.IO) {
            val tmpFile = File(context.cacheDir, "$MODEL_DIR_NAME.tar.bz2.part")
            try {
                _state.value = KokoroModelState.Downloading(0.01f, "Connecting to GitHub Releases...")
                downloadArchive(tmpFile)

                _state.value = KokoroModelState.Extracting(0.76f, "Unpacking neural voice pack...")
                extractTarBz2(tmpFile, rootDir)

                tmpFile.delete()
                if (isReady()) {
                    _state.value = KokoroModelState.Ready
                } else {
                    _state.value = KokoroModelState.Error("Extracted files were incomplete. Please retry.")
                }
            } catch (_: CancellationException) {
                tmpFile.delete()
                _state.value = checkCurrentState()
            } catch (t: Throwable) {
                tmpFile.delete()
                _state.value = KokoroModelState.Error(t.localizedMessage ?: t.message ?: "Download failed")
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _state.value = checkCurrentState()
    }

    fun deleteModel() {
        downloadJob?.cancel()
        downloadJob = null
        runCatching { modelDir.deleteRecursively() }
        _state.value = KokoroModelState.NotDownloaded
    }

    private fun checkCurrentState(): KokoroModelState {
        return if (isReady()) KokoroModelState.Ready else KokoroModelState.NotDownloaded
    }

    private suspend fun downloadArchive(dest: File) {
        dest.parentFile?.mkdirs()
        val conn = (URL(DOWNLOAD_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "BookPhone/2.0 (Android)")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code while downloading Kokoro-82M voice pack")
            }
            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: (98L * 1024L * 1024L)
            var downloaded = 0L
            val buf = ByteArray(32 * 1024)
            BufferedInputStream(conn.inputStream, 32 * 1024).use { ins ->
                FileOutputStream(dest).use { out ->
                    var lastEmit = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = ins.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 160L) {
                            lastEmit = now
                            val frac = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            val mbDone = downloaded / (1024f * 1024f)
                            val mbTotal = totalBytes / (1024f * 1024f)
                            _state.value = KokoroModelState.Downloading(
                                progress = frac * 0.75f,
                                detail = String.format("Downloading %.1f / %.0f MB...", mbDone, mbTotal)
                            )
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun extractTarBz2(archive: File, targetRoot: File) {
        val canonicalRoot = targetRoot.canonicalPath
        if (modelDir.exists()) modelDir.deleteRecursively()

        FileInputStream(archive).use { fis ->
            BufferedInputStream(fis, 64 * 1024).use { bis ->
                BZip2CompressorInputStream(bis).use { bzis ->
                    TarArchiveInputStream(bzis).use { tais ->
                        var entry = tais.nextEntry
                        var count = 0
                        val buf = ByteArray(32 * 1024)
                        while (entry != null) {
                            coroutineContext.ensureActive()
                            val outFile = File(targetRoot, entry.name)
                            // Guard against tar-slip path traversal
                            if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                                entry = tais.nextEntry
                                continue
                            }
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos ->
                                    while (true) {
                                        val n = tais.read(buf)
                                        if (n <= 0) break
                                        fos.write(buf, 0, n)
                                    }
                                }
                            }
                            count++
                            if (count % 15 == 0) {
                                val frac = 0.76f + (minOf(count, 420) / 420f) * 0.23f
                                _state.value = KokoroModelState.Extracting(
                                    progress = frac.coerceAtMost(0.99f),
                                    detail = "Unpacking voice files ($count)..."
                                )
                            }
                            entry = tais.nextEntry
                        }
                    }
                }
            }
        }
    }
}
