package com.bookphone.app.data.translate

import android.util.LruCache
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

enum class MlKitModelState {
    CHECKING,
    NOT_DOWNLOADED,
    DOWNLOADING,
    READY,
    ERROR
}

class MlKitTranslator {

    private val _modelState = MutableStateFlow(MlKitModelState.CHECKING)
    val modelState: StateFlow<MlKitModelState> = _modelState.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val cache = LruCache<String, String>(400)
    private val ruEnCache = LruCache<String, String>(300)

    private val translator: Translator by lazy {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.ENGLISH)
            .setTargetLanguage(TranslateLanguage.RUSSIAN)
            .build()
        Translation.getClient(options)
    }

    private val ruToEnTranslator: Translator by lazy {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.RUSSIAN)
            .setTargetLanguage(TranslateLanguage.ENGLISH)
            .build()
        Translation.getClient(options)
    }

    suspend fun refreshModelState() {
        try {
            val manager = RemoteModelManager.getInstance()
            val enModel = TranslateRemoteModel.Builder(TranslateLanguage.ENGLISH).build()
            val ruModel = TranslateRemoteModel.Builder(TranslateLanguage.RUSSIAN).build()
            val enReady = manager.isModelDownloaded(enModel).await()
            val ruReady = manager.isModelDownloaded(ruModel).await()
            _modelState.value = if (enReady && ruReady) {
                MlKitModelState.READY
            } else {
                MlKitModelState.NOT_DOWNLOADED
            }
        } catch (t: Throwable) {
            _lastError.value = t.message
            _modelState.value = MlKitModelState.NOT_DOWNLOADED
        }
    }

    suspend fun downloadModel(wifiOnly: Boolean = false): Boolean {
        if (_modelState.value == MlKitModelState.DOWNLOADING) return false
        _modelState.value = MlKitModelState.DOWNLOADING
        _lastError.value = null
        return try {
            val conditionsBuilder = DownloadConditions.Builder()
            if (wifiOnly) conditionsBuilder.requireWifi()
            translator.downloadModelIfNeeded(conditionsBuilder.build()).await()
            _modelState.value = MlKitModelState.READY
            true
        } catch (t: Throwable) {
            _lastError.value = t.localizedMessage ?: "Failed to download offline model"
            _modelState.value = MlKitModelState.ERROR
            false
        }
    }

    suspend fun translate(text: String): String? {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return null
        cache.get(cleaned)?.let { return it }

        if (_modelState.value != MlKitModelState.READY) {
            refreshModelState()
            if (_modelState.value != MlKitModelState.READY) {
                // Attempt background download automatically if network is available
                val ok = downloadModel(wifiOnly = false)
                if (!ok) return null
            }
        }

        return try {
            val translated = translator.translate(cleaned).await().trim()
            if (translated.isNotEmpty()) {
                cache.put(cleaned, translated)
                translated
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Optional offline RU -> EN lookup when both ML Kit language packs are already present locally.
     * Never triggers a network download on its own.
     */
    suspend fun translateRuToEnIfReady(text: String): String? {
        val cleaned = text.trim()
        if (cleaned.isEmpty() || _modelState.value != MlKitModelState.READY) return null
        ruEnCache.get(cleaned)?.let { return it }
        return try {
            val translated = ruToEnTranslator.translate(cleaned).await().trim()
            if (translated.isNotEmpty() && !translated.equals(cleaned, ignoreCase = true)) {
                ruEnCache.put(cleaned, translated)
                translated
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }
}
