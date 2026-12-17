package com.bookphone.app.data.translate

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class TtsSpeaker(context: Context) {

    @Volatile
    private var ready = false
    private var tts: TextToSpeech? = null
    private var currentLocale: Locale = Locale.US

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.US)
                ready = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    fun speakEnglish(text: String) {
        speakAuto(text)
    }

    fun speakAuto(text: String) {
        if (!ready || text.isBlank()) return
        val targetLocale = if (RussianLemmatizer.isCyrillicWord(text)) {
            Locale.forLanguageTag("ru-RU")
        } else {
            Locale.US
        }
        if (targetLocale != currentLocale) {
            runCatching { tts?.setLanguage(targetLocale) }
            currentLocale = targetLocale
        }
        tts?.speak(text.trim(), TextToSpeech.QUEUE_FLUSH, null, "bp_${System.nanoTime()}")
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Throwable) {
        }
        tts = null
        ready = false
    }
}
