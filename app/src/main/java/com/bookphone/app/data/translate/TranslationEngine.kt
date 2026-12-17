package com.bookphone.app.data.translate

import kotlinx.coroutines.flow.StateFlow

data class TranslationResult(
    val sourceText: String,
    val isPhrase: Boolean,
    val lemma: String = "",
    val ipa: String = "",
    val dictionaryEntries: List<DictEntry> = emptyList(),
    val primaryTranslation: String = "",
    val mlKitTranslation: String? = null,
    val phrasalMatch: DictionaryMatch? = null,
    val contextSentence: String = "",
    val sentenceTranslation: String? = null,
    val isTranslatingSentence: Boolean = false,
    val needsModelDownload: Boolean = false
) {
    val bestShortTranslation: String
        get() = when {
            isPhrase && !mlKitTranslation.isNullOrBlank() -> mlKitTranslation
            dictionaryEntries.isNotEmpty() -> dictionaryEntries.first().translations
            !mlKitTranslation.isNullOrBlank() -> mlKitTranslation
            else -> ""
        }

    val bestPartOfSpeech: String
        get() = dictionaryEntries.firstOrNull()?.pos.orEmpty()
}

class TranslationEngine(
    private val dictionary: OfflineDictionary,
    private val mlKit: MlKitTranslator
) {
    val mlKitModelState: StateFlow<MlKitModelState> = mlKit.modelState

    suspend fun warmUp() {
        dictionary.ensureInitialized()
        mlKit.refreshModelState()
    }

    suspend fun downloadOfflineModel(wifiOnly: Boolean = false): Boolean {
        return mlKit.downloadModel(wifiOnly)
    }

    suspend fun translateSingleWord(
        rawWord: String,
        sentenceWords: List<String>,
        tappedWordIndex: Int,
        contextSentence: String
    ): TranslationResult {
        val cleanedDisplay = rawWord.trim { !it.isLetter() && it != '\'' && it != '-' }
        if (cleanedDisplay.isEmpty()) {
            return TranslationResult(sourceText = rawWord, isPhrase = false, contextSentence = contextSentence)
        }

        val dictMatch = dictionary.lookupWord(cleanedDisplay)
        val phrasalMatch = dictionary.lookupContextPhrasal(sentenceWords, tappedWordIndex)

        if (dictMatch != null) {
            val firstIpa = dictMatch.entries.firstOrNull { it.ipa.isNotBlank() }?.ipa.orEmpty()
            return TranslationResult(
                sourceText = cleanedDisplay,
                isPhrase = false,
                lemma = dictMatch.matchedLemma,
                ipa = firstIpa,
                dictionaryEntries = dictMatch.entries,
                primaryTranslation = dictMatch.entries.first().translations,
                phrasalMatch = phrasalMatch,
                contextSentence = contextSentence
            )
        }

        // Rare or inflected word not in local dictionary: fall back to offline ML Kit
        val mlTranslation = mlKit.translate(cleanedDisplay)
        return TranslationResult(
            sourceText = cleanedDisplay,
            isPhrase = false,
            lemma = EnglishLemmatizer.cleanWord(cleanedDisplay),
            primaryTranslation = mlTranslation.orEmpty(),
            mlKitTranslation = mlTranslation,
            phrasalMatch = phrasalMatch,
            contextSentence = contextSentence,
            needsModelDownload = mlTranslation == null && mlKit.modelState.value != MlKitModelState.READY
        )
    }

    suspend fun translatePhrase(
        phrase: String,
        contextSentence: String
    ): TranslationResult {
        val cleaned = phrase.trim().replace(Regex("\\s+"), " ")
        val dictMatch = dictionary.lookupExactPhrase(cleaned)
        val mlTranslation = mlKit.translate(cleaned)
        val firstIpa = dictMatch?.entries?.firstOrNull { it.ipa.isNotBlank() }?.ipa.orEmpty()

        return TranslationResult(
            sourceText = cleaned,
            isPhrase = true,
            lemma = dictMatch?.matchedLemma ?: cleaned.lowercase(),
            ipa = firstIpa,
            dictionaryEntries = dictMatch?.entries.orEmpty(),
            primaryTranslation = mlTranslation ?: dictMatch?.entries?.firstOrNull()?.translations.orEmpty(),
            mlKitTranslation = mlTranslation,
            contextSentence = contextSentence,
            needsModelDownload = mlTranslation == null && dictMatch == null && mlKit.modelState.value != MlKitModelState.READY
        )
    }

    suspend fun translateSentence(sentence: String): Pair<String?, Boolean> {
        val translated = mlKit.translate(sentence)
        val needsModel = translated == null && mlKit.modelState.value != MlKitModelState.READY
        return translated to needsModel
    }
}
