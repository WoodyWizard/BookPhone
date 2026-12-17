package com.bookphone.app.data.translate

import kotlinx.coroutines.flow.StateFlow

data class TranslationResult(
    val sourceText: String,
    val isPhrase: Boolean,
    val isRussianSource: Boolean = false,
    val lemma: String = "",
    val stressedForm: String = "",
    val ipa: String = "",
    val dictionaryEntries: List<DictEntry> = emptyList(),
    val definitions: List<DefinitionEntry> = emptyList(),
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
            isRussianSource && definitions.isNotEmpty() -> definitions.first().definition
            isPhrase && !mlKitTranslation.isNullOrBlank() -> mlKitTranslation
            dictionaryEntries.isNotEmpty() -> dictionaryEntries.first().translations
            !mlKitTranslation.isNullOrBlank() -> mlKitTranslation
            definitions.isNotEmpty() -> definitions.first().definition
            else -> ""
        }

    val bestPartOfSpeech: String
        get() = when {
            isRussianSource -> definitions.firstOrNull()?.pos.orEmpty()
            else -> dictionaryEntries.firstOrNull()?.pos.orEmpty().ifBlank {
                definitions.firstOrNull()?.pos.orEmpty()
            }
        }
}

class TranslationEngine(
    private val dictionary: OfflineDictionary,
    private val definitionsDictionary: OfflineDefinitionsDictionary,
    private val mlKit: MlKitTranslator
) {
    val mlKitModelState: StateFlow<MlKitModelState> = mlKit.modelState

    suspend fun warmUp() {
        dictionary.ensureInitialized()
        definitionsDictionary.ensureInitialized()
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

        // Russian word -> instant 100% offline Russian explanatory definitions (+ stress & synonyms)
        if (RussianLemmatizer.isCyrillicWord(cleanedDisplay)) {
            val ruDefs = definitionsDictionary.lookupRussian(cleanedDisplay)
            val optionalEn = mlKit.translateRuToEnIfReady(ruDefs?.matchedLemma ?: cleanedDisplay)
            return TranslationResult(
                sourceText = cleanedDisplay,
                isPhrase = false,
                isRussianSource = true,
                lemma = ruDefs?.matchedLemma ?: RussianLemmatizer.cleanAndNormalize(cleanedDisplay),
                stressedForm = ruDefs?.stressedForm.orEmpty(),
                definitions = ruDefs?.entries.orEmpty(),
                primaryTranslation = ruDefs?.entries?.firstOrNull()?.definition.orEmpty(),
                mlKitTranslation = optionalEn,
                contextSentence = contextSentence,
                needsModelDownload = false
            )
        }

        // English word -> instant EN->RU translation + English WordNet 2026 explanatory definitions
        val dictMatch = dictionary.lookupWord(cleanedDisplay)
        val phrasalMatch = dictionary.lookupContextPhrasal(sentenceWords, tappedWordIndex)
        val enDefs = definitionsDictionary.lookupEnglish(cleanedDisplay)

        if (dictMatch != null || enDefs != null) {
            val firstIpa = dictMatch?.entries?.firstOrNull { it.ipa.isNotBlank() }?.ipa.orEmpty()
            return TranslationResult(
                sourceText = cleanedDisplay,
                isPhrase = false,
                isRussianSource = false,
                lemma = dictMatch?.matchedLemma ?: enDefs?.matchedLemma ?: EnglishLemmatizer.cleanWord(cleanedDisplay),
                ipa = firstIpa,
                dictionaryEntries = dictMatch?.entries.orEmpty(),
                definitions = enDefs?.entries.orEmpty(),
                primaryTranslation = dictMatch?.entries?.firstOrNull()?.translations
                    ?: enDefs?.entries?.firstOrNull()?.definition.orEmpty(),
                phrasalMatch = phrasalMatch,
                contextSentence = contextSentence
            )
        }

        // Rare or inflected word not in local dictionaries: fall back to offline ML Kit
        val mlTranslation = mlKit.translate(cleanedDisplay)
        return TranslationResult(
            sourceText = cleanedDisplay,
            isPhrase = false,
            isRussianSource = false,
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
        if (RussianLemmatizer.isCyrillicWord(cleaned)) {
            val ruDefs = definitionsDictionary.lookupRussian(cleaned)
            val optionalEn = mlKit.translateRuToEnIfReady(cleaned)
            return TranslationResult(
                sourceText = cleaned,
                isPhrase = true,
                isRussianSource = true,
                lemma = ruDefs?.matchedLemma ?: RussianLemmatizer.cleanAndNormalize(cleaned),
                stressedForm = ruDefs?.stressedForm.orEmpty(),
                definitions = ruDefs?.entries.orEmpty(),
                primaryTranslation = ruDefs?.entries?.firstOrNull()?.definition ?: optionalEn.orEmpty(),
                mlKitTranslation = optionalEn,
                contextSentence = contextSentence,
                needsModelDownload = false
            )
        }

        val dictMatch = dictionary.lookupExactPhrase(cleaned)
        val enDefs = definitionsDictionary.lookupEnglish(cleaned)
        val mlTranslation = mlKit.translate(cleaned)
        val firstIpa = dictMatch?.entries?.firstOrNull { it.ipa.isNotBlank() }?.ipa.orEmpty()

        return TranslationResult(
            sourceText = cleaned,
            isPhrase = true,
            isRussianSource = false,
            lemma = dictMatch?.matchedLemma ?: enDefs?.matchedLemma ?: cleaned.lowercase(),
            ipa = firstIpa,
            dictionaryEntries = dictMatch?.entries.orEmpty(),
            definitions = enDefs?.entries.orEmpty(),
            primaryTranslation = mlTranslation
                ?: dictMatch?.entries?.firstOrNull()?.translations
                ?: enDefs?.entries?.firstOrNull()?.definition.orEmpty(),
            mlKitTranslation = mlTranslation,
            contextSentence = contextSentence,
            needsModelDownload = mlTranslation == null && dictMatch == null && enDefs == null && mlKit.modelState.value != MlKitModelState.READY
        )
    }

    suspend fun translateSentence(sentence: String): Pair<String?, Boolean> {
        if (RussianLemmatizer.isCyrillicWord(sentence)) {
            val translated = mlKit.translateRuToEnIfReady(sentence)
            return translated to false
        }
        val translated = mlKit.translate(sentence)
        val needsModel = translated == null && mlKit.modelState.value != MlKitModelState.READY
        return translated to needsModel
    }
}
