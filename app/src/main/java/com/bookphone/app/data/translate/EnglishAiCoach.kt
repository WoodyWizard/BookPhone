package com.bookphone.app.data.translate

import com.bookphone.app.data.booktranslate.OpenAiCompatClient
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.ContextMeaningEntity
import com.bookphone.app.data.db.GrammarAnalysisEntity
import com.bookphone.app.data.db.SentenceTranslationEntity
import com.bookphone.app.data.db.WordLookupEntity
import com.bookphone.app.data.prefs.AiTranslatorConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

data class GrammarClausePart(
    val role: String,
    val text: String,
    val note: String = ""
)

data class GrammarTrickyPart(
    val phrase: String,
    val explanation: String
)

data class GrammarBreakdown(
    val sentenceHash: String,
    val sentence: String,
    val bookTitle: String,
    val naturalTranslation: String,
    val literalMeaning: String,
    val tenseName: String,
    val tenseExplanation: String,
    val clauses: List<GrammarClausePart>,
    val trickyParts: List<GrammarTrickyPart>,
    val modelId: String,
    val fromCache: Boolean = false
)

data class ContextualWordMeaning(
    val word: String,
    val sentence: String,
    val contextualTranslation: String,
    val nuanceExplanation: String,
    val modelId: String,
    val fromCache: Boolean = false
)

enum class WordMemoryLevel {
    LOOKED_UP, // Tapped before (not yet in flashcards)
    LEARNING,  // Saved in SM-2 flashcards, still learning
    MASTERED   // High SM-2 interval/reps -> no underline clutter
}

class EnglishAiCoach(private val database: BookPhoneDatabase) {

    private val dao = database.englishLearningDao()

    suspend fun recordWordLookup(rawWord: String, matchedLemma: String): Int = withContext(Dispatchers.IO) {
        val lemma = matchedLemma.ifBlank { EnglishLemmatizer.cleanWord(rawWord) }
            .trim()
            .lowercase(Locale.ROOT)
        if (lemma.length < 2 || lemma.contains(' ')) return@withContext 1

        val existing = dao.getWordLookup(lemma)
        val nextCount = (existing?.lookupCount ?: 0) + 1
        dao.upsertWordLookup(
            WordLookupEntity(
                lemma = lemma,
                displayWord = existing?.displayWord?.ifBlank { rawWord.trim() } ?: rawWord.trim(),
                lookupCount = nextCount,
                lastSeenAt = System.currentTimeMillis()
            )
        )
        nextCount
    }

    suspend fun removeWordLookup(rawWord: String, matchedLemma: String) = withContext(Dispatchers.IO) {
        val keys = collectLookupKeys(rawWord, matchedLemma)
        if (keys.isNotEmpty()) {
            dao.deleteWordLookups(keys)
        }
    }

    suspend fun analyzeSentenceGrammar(
        sentence: String,
        bookId: Long?,
        bookTitle: String,
        config: AiTranslatorConfig,
        forceRefresh: Boolean = false
    ): Result<GrammarBreakdown> = withContext(Dispatchers.IO) {
        val cleaned = normalizeSentence(sentence)
        if (cleaned.length < 3) {
            return@withContext Result.failure(IllegalArgumentException("Sentence is too short to analyze."))
        }
        val hash = sentenceCacheHash(cleaned)

        if (!forceRefresh) {
            dao.getGrammarAnalysis(hash)?.let { cached ->
                return@withContext Result.success(entityToBreakdown(cached, fromCache = true))
            }
        }

        if (!config.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("Connect an API key (such as OpenCode Go or DeepSeek) in Settings to run Grammar X-Ray.")
            )
        }

        val systemPrompt = """
            You are an expert English grammar tutor explaining literary English sentences to a Russian-speaking reader.
            Return ONLY valid JSON (no markdown fences, no commentary outside JSON) with this exact schema:
            {
              "natural_translation": "Естественный литературный перевод предложения на русский",
              "literal_meaning": "Короткий буквальный/структурный смысл (только если структура заметно отличается от русской, иначе пустая строка)",
              "tense_name": "Название основного времени/залога/конструкции по-английски (например: Past Perfect + Passive Voice)",
              "tense_explanation": "1-2 понятных предложения по-русски, почему автор использовал именно эту грамматическую форму",
              "clauses": [
                {"role": "Подлежащее", "text": "точный фрагмент из оригинала", "note": "короткое пояснение 3-7 слов"}
              ],
              "tricky_parts": [
                {"phrase": "фразовый глагол / идиома / модальный оборот / союз", "explanation": "краткое ясное объяснение по-русски"}
              ]
            }
            Keep explanations concise, vivid, and practical for reading fluency (max 5 clauses, max 5 tricky_parts).
        """.trimIndent()

        val userPrompt = buildString {
            append("Analyze this English sentence")
            if (bookTitle.isNotBlank()) append(" from the book \"$bookTitle\"")
            append(":\n")
            append(cleaned)
        }

        val rawResult = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.2
        )

        rawResult.fold(
            onFailure = { err -> Result.failure(err) },
            onSuccess = { rawText ->
                val parsed = parseGrammarJson(
                    rawText = rawText,
                    hash = hash,
                    sentence = cleaned,
                    bookTitle = bookTitle,
                    modelId = config.modelId
                )
                dao.upsertGrammarAnalysis(
                    GrammarAnalysisEntity(
                        sentenceHash = hash,
                        sentence = cleaned,
                        bookId = bookId,
                        bookTitle = bookTitle,
                        naturalTranslation = parsed.naturalTranslation,
                        literalMeaning = parsed.literalMeaning,
                        tenseName = parsed.tenseName,
                        tenseExplanation = parsed.tenseExplanation,
                        clausesJson = encodeClauses(parsed.clauses),
                        trickyPartsJson = encodeTrickyParts(parsed.trickyParts),
                        modelId = config.modelId,
                        createdAt = System.currentTimeMillis()
                    )
                )
                if (parsed.naturalTranslation.isNotBlank()) {
                    cacheSentenceTranslation(cleaned, parsed.naturalTranslation, source = "AI_GRAMMAR")
                }
                Result.success(parsed)
            }
        )
    }

    suspend fun getCachedContextMeaning(
        wordOrPhrase: String,
        matchedLemma: String,
        sentence: String
    ): ContextualWordMeaning? = withContext(Dispatchers.IO) {
        val cleanWord = wordOrPhrase.trim()
        val cleanSentence = normalizeSentence(sentence)
        if (cleanWord.isBlank() || cleanSentence.isBlank()) return@withContext null

        val candidateWords = buildList {
            add(cleanWord)
            val lem = matchedLemma.trim()
            if (lem.isNotBlank() && !lem.equals(cleanWord, ignoreCase = true)) add(lem)
        }
        for (w in candidateWords) {
            val cached = dao.getContextMeaning(contextMeaningCacheKey(w, cleanSentence))
            if (cached != null) {
                return@withContext ContextualWordMeaning(
                    word = cached.word,
                    sentence = cached.sentence,
                    contextualTranslation = cached.contextualTranslation,
                    nuanceExplanation = cached.nuanceExplanation,
                    modelId = cached.modelId,
                    fromCache = true
                )
            }
        }
        null
    }

    suspend fun getPreviousContextNotesForWord(
        wordOrPhrase: String,
        matchedLemma: String,
        excludeSentence: String
    ): List<ContextualWordMeaning> = withContext(Dispatchers.IO) {
        val keys = collectLookupKeys(wordOrPhrase, matchedLemma)
        if (keys.isEmpty()) return@withContext emptyList()
        val excludedNorm = normalizeSentence(excludeSentence).lowercase(Locale.ROOT)
        val seenTranslations = HashSet<String>()
        dao.getContextMeaningsForWords(keys)
            .filter { entity ->
                val normSent = normalizeSentence(entity.sentence).lowercase(Locale.ROOT)
                val normTr = entity.contextualTranslation.trim().lowercase(Locale.ROOT)
                normTr.isNotBlank() &&
                    (excludedNorm.isBlank() || normSent != excludedNorm) &&
                    seenTranslations.add(normTr)
            }
            .take(2)
            .map { cached ->
                ContextualWordMeaning(
                    word = cached.word,
                    sentence = cached.sentence,
                    contextualTranslation = cached.contextualTranslation,
                    nuanceExplanation = cached.nuanceExplanation,
                    modelId = cached.modelId,
                    fromCache = true
                )
            }
    }

    suspend fun getCachedSentenceTranslation(sentence: String): String? = withContext(Dispatchers.IO) {
        val cleaned = normalizeSentence(sentence)
        if (cleaned.length < 3) return@withContext null
        val hash = sentenceCacheHash(cleaned)
        dao.getGrammarAnalysis(hash)?.naturalTranslation?.trim()?.takeIf { it.isNotBlank() }
            ?: dao.getSentenceTranslation(hash)?.translation?.trim()?.takeIf { it.isNotBlank() }
    }

    suspend fun cacheSentenceTranslation(
        sentence: String,
        translation: String,
        source: String = "MLKIT"
    ) = withContext(Dispatchers.IO) {
        val cleaned = normalizeSentence(sentence)
        val cleanTr = translation.trim()
        if (cleaned.length < 3 || cleanTr.isBlank()) return@withContext
        val hash = sentenceCacheHash(cleaned)
        val existing = dao.getSentenceTranslation(hash)
        if (existing != null && existing.source == "AI_GRAMMAR" && source != "AI_GRAMMAR") {
            return@withContext
        }
        dao.upsertSentenceTranslation(
            SentenceTranslationEntity(
                sentenceHash = hash,
                sentence = cleaned,
                translation = cleanTr,
                source = source,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun explainWordInContext(
        wordOrPhrase: String,
        sentence: String,
        config: AiTranslatorConfig,
        forceRefresh: Boolean = false
    ): Result<ContextualWordMeaning> = withContext(Dispatchers.IO) {
        val cleanWord = wordOrPhrase.trim()
        val cleanSentence = normalizeSentence(sentence)
        if (cleanWord.isBlank() || cleanSentence.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("No sentence context available."))
        }
        val key = contextMeaningCacheKey(cleanWord, cleanSentence)

        if (!forceRefresh) {
            dao.getContextMeaning(key)?.let { cached ->
                return@withContext Result.success(
                    ContextualWordMeaning(
                        word = cached.word,
                        sentence = cached.sentence,
                        contextualTranslation = cached.contextualTranslation,
                        nuanceExplanation = cached.nuanceExplanation,
                        modelId = cached.modelId,
                        fromCache = true
                    )
                )
            }
        }

        if (!config.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("Add an API key (OpenCode Go / DeepSeek / OpenAI) in Settings for contextual AI meanings.")
            )
        }

        val systemPrompt = """
            You are a concise English-to-Russian reading assistant.
            Explain the EXACT meaning of the target word or phrase inside the given English sentence.
            Return ONLY valid JSON:
            {
              "contextual_translation": "точный перевод именно для этого контекста (2-6 слов)",
              "nuance": "1-2 коротких предложения по-русски: оттенок смысла, почему здесь именно это значение, или буквальный образ идиомы"
            }
        """.trimIndent()

        val userPrompt = "Target: \"$cleanWord\"\nSentence: \"$cleanSentence\""

        val rawResult = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.2
        )

        rawResult.fold(
            onFailure = { err -> Result.failure(err) },
            onSuccess = { rawText ->
                val (tr, nuance) = parseContextMeaningJson(rawText)
                dao.upsertContextMeaning(
                    ContextMeaningEntity(
                        cacheKey = key,
                        word = cleanWord,
                        sentence = cleanSentence,
                        contextualTranslation = tr,
                        nuanceExplanation = nuance,
                        modelId = config.modelId,
                        createdAt = System.currentTimeMillis()
                    )
                )
                Result.success(
                    ContextualWordMeaning(
                        word = cleanWord,
                        sentence = cleanSentence,
                        contextualTranslation = tr,
                        nuanceExplanation = nuance,
                        modelId = config.modelId,
                        fromCache = false
                    )
                )
            }
        )
    }

    companion object {

        fun entityToBreakdown(entity: GrammarAnalysisEntity, fromCache: Boolean = true): GrammarBreakdown {
            return GrammarBreakdown(
                sentenceHash = entity.sentenceHash,
                sentence = entity.sentence,
                bookTitle = entity.bookTitle,
                naturalTranslation = entity.naturalTranslation,
                literalMeaning = entity.literalMeaning,
                tenseName = entity.tenseName,
                tenseExplanation = entity.tenseExplanation,
                clauses = decodeClauses(entity.clausesJson),
                trickyParts = decodeTrickyParts(entity.trickyPartsJson),
                modelId = entity.modelId,
                fromCache = fromCache
            )
        }

        fun parseGrammarJson(
            rawText: String,
            hash: String,
            sentence: String,
            bookTitle: String,
            modelId: String
        ): GrammarBreakdown {
            val jsonStr = extractJsonObject(rawText)
            if (jsonStr != null) {
                try {
                    val obj = JSONObject(jsonStr)
                    val clauses = mutableListOf<GrammarClausePart>()
                    val cArr = obj.optJSONArray("clauses")
                    if (cArr != null) {
                        for (i in 0 until cArr.length()) {
                            val item = cArr.optJSONObject(i) ?: continue
                            val role = item.optString("role").trim()
                            val text = item.optString("text").trim()
                            val note = item.optString("note").trim()
                            if (role.isNotEmpty() && text.isNotEmpty()) {
                                clauses.add(GrammarClausePart(role, text, note))
                            }
                        }
                    }

                    val tricky = mutableListOf<GrammarTrickyPart>()
                    val tArr = obj.optJSONArray("tricky_parts")
                    if (tArr != null) {
                        for (i in 0 until tArr.length()) {
                            val item = tArr.optJSONObject(i) ?: continue
                            val phrase = item.optString("phrase").trim()
                            val exp = item.optString("explanation").trim()
                            if (phrase.isNotEmpty() && exp.isNotEmpty()) {
                                tricky.add(GrammarTrickyPart(phrase, exp))
                            }
                        }
                    }

                    return GrammarBreakdown(
                        sentenceHash = hash,
                        sentence = sentence,
                        bookTitle = bookTitle,
                        naturalTranslation = obj.optString("natural_translation").trim()
                            .ifBlank { rawText.trim().take(400) },
                        literalMeaning = obj.optString("literal_meaning").trim(),
                        tenseName = obj.optString("tense_name").trim(),
                        tenseExplanation = obj.optString("tense_explanation").trim(),
                        clauses = clauses,
                        trickyParts = tricky,
                        modelId = modelId,
                        fromCache = false
                    )
                } catch (_: Throwable) {
                }
            }

            // Graceful fallback if model returned plain text instead of strict JSON
            return GrammarBreakdown(
                sentenceHash = hash,
                sentence = sentence,
                bookTitle = bookTitle,
                naturalTranslation = rawText.trim().take(800),
                literalMeaning = "",
                tenseName = "Sentence Analysis",
                tenseExplanation = "",
                clauses = emptyList(),
                trickyParts = emptyList(),
                modelId = modelId,
                fromCache = false
            )
        }

        fun parseContextMeaningJson(rawText: String): Pair<String, String> {
            val jsonStr = extractJsonObject(rawText)
            if (jsonStr != null) {
                try {
                    val obj = JSONObject(jsonStr)
                    val tr = obj.optString("contextual_translation").trim()
                    val nuance = obj.optString("nuance").trim()
                    if (tr.isNotEmpty() || nuance.isNotEmpty()) {
                        return tr.ifBlank { nuance } to nuance
                    }
                } catch (_: Throwable) {
                }
            }
            val cleaned = rawText.trim()
            return cleaned.lines().firstOrNull().orEmpty().take(120) to cleaned.take(360)
        }

        fun extractJsonObject(raw: String): String? {
            val stripped = raw
                .replace(Regex("(?s)^\\s*```(?:json)?\\s*"), "")
                .replace(Regex("(?s)\\s*```\\s*$"), "")
                .trim()
            val start = stripped.indexOf('{')
            val end = stripped.lastIndexOf('}')
            return if (start >= 0 && end > start) stripped.substring(start, end + 1) else null
        }

        private fun encodeClauses(list: List<GrammarClausePart>): String {
            val arr = JSONArray()
            for (c in list) {
                arr.put(JSONObject().put("role", c.role).put("text", c.text).put("note", c.note))
            }
            return arr.toString()
        }

        private fun decodeClauses(json: String): List<GrammarClausePart> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(GrammarClausePart(o.optString("role"), o.optString("text"), o.optString("note")))
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }

        private fun encodeTrickyParts(list: List<GrammarTrickyPart>): String {
            val arr = JSONArray()
            for (t in list) {
                arr.put(JSONObject().put("phrase", t.phrase).put("explanation", t.explanation))
            }
            return arr.toString()
        }

        private fun decodeTrickyParts(json: String): List<GrammarTrickyPart> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        add(GrammarTrickyPart(o.optString("phrase"), o.optString("explanation")))
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }

        private fun sha256(input: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return bytes.take(16).joinToString("") { "%02x".format(it) }
        }

        fun normalizeSentence(sentence: String): String {
            return sentence.trim().replace(Regex("\\s+"), " ")
        }

        fun sentenceCacheHash(sentence: String): String {
            return sha256(normalizeSentence(sentence).lowercase(Locale.ROOT))
        }

        fun contextMeaningCacheKey(wordOrPhrase: String, sentence: String): String {
            val w = wordOrPhrase.trim().lowercase(Locale.ROOT)
            val s = normalizeSentence(sentence).lowercase(Locale.ROOT)
            return sha256("$w||$s")
        }

        fun mergeContextualTranslation(
            existing: String,
            incoming: String,
            replaceExisting: Boolean = false
        ): String {
            val inc = incoming.trim()
            val ext = existing.trim()
            if (inc.isBlank()) return ext
            if (replaceExisting || ext.isBlank()) return inc

            val existingParts = ext.split(" · ")
                .map { it.trim() }
                .filter { it.isNotBlank() }
            if (existingParts.any { it.equals(inc, ignoreCase = true) }) {
                val reordered = buildList {
                    add(inc)
                    existingParts.forEach { part ->
                        if (!part.equals(inc, ignoreCase = true)) add(part)
                    }
                }
                return reordered.joinToString(" · ").take(220)
            }
            val merged = (listOf(inc) + existingParts).take(4).joinToString(" · ")
            return if (merged.length <= 220) merged else inc
        }

        val PASSIVE_UNDERLINE_STOPWORDS: Set<String> = setOf(
            "the", "and", "for", "that", "with", "this", "from", "are", "was", "were",
            "not", "but", "you", "his", "her", "she", "they", "have", "had", "has",
            "what", "when", "where", "into", "out", "all", "can", "who", "will"
        )

        fun collectLookupKeys(rawWord: String, matchedLemma: String): List<String> {
            val keys = LinkedHashSet<String>()
            val cleanLemma = matchedLemma.trim().lowercase(Locale.ROOT)
            if (cleanLemma.isNotBlank()) keys += cleanLemma
            val cleanRaw = rawWord.trim().lowercase(Locale.ROOT)
            if (cleanRaw.isNotBlank()) keys += cleanRaw
            val enClean = EnglishLemmatizer.cleanWord(rawWord)
            if (enClean.isNotBlank()) keys += enClean
            EnglishLemmatizer.candidates(rawWord).forEach { if (it.isNotBlank()) keys += it }
            if (cleanLemma.isNotBlank()) {
                EnglishLemmatizer.candidates(cleanLemma).forEach { if (it.isNotBlank()) keys += it }
            }
            val ruClean = RussianLemmatizer.cleanAndNormalize(rawWord)
            if (ruClean.isNotBlank()) keys += ruClean
            RussianLemmatizer.candidates(rawWord).forEach { if (it.isNotBlank()) keys += it }
            if (cleanLemma.isNotBlank() && RussianLemmatizer.isCyrillicWord(cleanLemma)) {
                RussianLemmatizer.candidates(cleanLemma).forEach { if (it.isNotBlank()) keys += it }
            }
            return keys.toList()
        }
    }
}
