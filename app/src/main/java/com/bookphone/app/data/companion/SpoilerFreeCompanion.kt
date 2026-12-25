package com.bookphone.app.data.companion

import com.bookphone.app.data.booktranslate.OpenAiCompatClient
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.ChapterDigestEntity
import com.bookphone.app.data.db.CompanionChatMessageEntity
import com.bookphone.app.data.db.LoreEntity
import com.bookphone.app.data.db.ReaderTheoryEntity
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.prefs.AiTranslatorConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

enum class RecapScope(val label: String) {
    LAST_CHAPTERS("Last Chapters"),
    STORY_SO_FAR("Story So Far"),
    SERIES_BRIDGE("Series Bridge")
}

enum class RecapLanguage(val label: String, val promptInstruction: String) {
    RU("Russian", "Write the entire recap in vivid, clear Russian."),
    EN_B1_B2("Clear EN (B1-B2)", "Write the entire recap in clear, natural B1-B2 English."),
    EN_LITERARY("Literary EN", "Write the entire recap in rich, engaging literary English.")
}

data class LoreEdge(
    val target: String,
    val relation: String
)

data class MysteryItem(
    val question: String,
    val status: String, // OPEN or RESOLVED
    val chapterIndex: Int
)

data class CompanionDigestProgress(
    val current: Int,
    val total: Int,
    val statusText: String
)

/**
 * Watermark-locked Zero-Spoiler AI Co-Reader engine.
 * Hard invariant: NO text past (currentChapterIndex, currentCharOffset) is ever sliced,
 * read, or sent to any LLM prompt.
 */
class SpoilerFreeCompanion(
    private val database: BookPhoneDatabase
) {
    private val companionDao = database.companionDao()
    private val bookDao = database.bookDao()

    suspend fun ensureDigestsUpTo(
        book: BookEntity,
        document: BookDocument,
        currentChapterIndex: Int,
        currentCharOffset: Int,
        config: AiTranslatorConfig,
        onProgress: (CompanionDigestProgress) -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        val safeMaxChapter = currentChapterIndex.coerceIn(0, (document.chapters.size - 1).coerceAtLeast(0))

        // Always extract local heuristic cast first so Constellation & Tap-Card work immediately even offline!
        if (companionDao.getLoreUpToSync(book.id, safeMaxChapter).isEmpty()) {
            val localCast = extractLocalHeuristicEntitiesUpTo(book.id, document, safeMaxChapter, currentCharOffset)
            for (entity in localCast) {
                if (companionDao.findLoreByName(book.id, entity.canonicalName) == null) {
                    companionDao.upsertLore(entity)
                }
            }
        }

        if (!config.isConfigured) {
            return@withContext Result.success(0)
        }

        val existing = companionDao.getDigestsUpTo(book.id, safeMaxChapter).associateBy { it.chapterIndex }
        val chaptersToDigest = mutableListOf<Pair<Int, String>>()

        // Process at most the last 8 undigested chapters in one burst so catching up is fast & cheap
        val startCh = (safeMaxChapter - 7).coerceAtLeast(0)
        for (chIdx in startCh..safeMaxChapter) {
            val slice = extractChapterTextRespectingWatermark(document, chIdx, safeMaxChapter, currentCharOffset)
            if (slice.length < 80) continue
            val hash = shortHash(slice)
            val prev = existing[chIdx]
            if (prev == null || prev.contentHash != hash) {
                chaptersToDigest.add(chIdx to slice)
            }
        }

        if (chaptersToDigest.isEmpty()) {
            return@withContext Result.success(0)
        }

        var updatedCount = 0
        chaptersToDigest.forEachIndexed { step, (chIdx, slice) ->
            val chTitle = document.chapters.getOrNull(chIdx)?.title ?: "Chapter ${chIdx + 1}"
            onProgress(
                CompanionDigestProgress(
                    current = step + 1,
                    total = chaptersToDigest.size,
                    statusText = "Digesting Ch. ${chIdx + 1} (${chTitle.take(28)})..."
                )
            )
            val knownNames = companionDao.getLoreUpToSync(book.id, chIdx)
                .map { it.canonicalName }
                .take(20)
            val openTheories = companionDao.getTheoriesSync(book.id)
                .filter { it.resolvedChapter == null && it.chapterIndex <= chIdx }

            val digestResult = digestSingleChapterWithAi(
                book = book,
                chapterIndex = chIdx,
                chapterTitle = chTitle,
                chapterText = slice.take(7500),
                knownEntityNames = knownNames,
                openTheories = openTheories,
                config = config
            )

            digestResult.onSuccess { parsed ->
                companionDao.upsertDigest(
                    ChapterDigestEntity(
                        bookId = book.id,
                        chapterIndex = chIdx,
                        contentHash = shortHash(slice),
                        summaryRu = parsed.summaryRu,
                        summaryEn = parsed.summaryEn,
                        endSceneState = parsed.endSceneState,
                        loreDeltasJson = parsed.rawEntitiesJson,
                        mysteriesJson = parsed.rawMysteriesJson
                    )
                )
                for (ent in parsed.entities) {
                    val prevLore = companionDao.findLoreByName(book.id, ent.canonicalName)
                    val firstMention = findFirstMentionUpTo(
                        document = document,
                        names = listOf(ent.canonicalName) + ent.aliases,
                        maxChapter = chIdx
                    )
                    val mergedAliases = (parseStringArray(prevLore?.aliasesJson) + ent.aliases)
                        .distinct()
                        .take(8)
                    val mergedEdges = mergeEdges(parseEdges(prevLore?.edgesJson), ent.edges)

                    companionDao.upsertLore(
                        LoreEntity(
                            id = prevLore?.id ?: 0L,
                            bookId = book.id,
                            canonicalName = prevLore?.canonicalName ?: ent.canonicalName,
                            aliasesJson = JSONArray(mergedAliases).toString(),
                            category = ent.category.ifBlank { prevLore?.category ?: "CHARACTER" },
                            firstChapter = minOf(prevLore?.firstChapter ?: firstMention.first, firstMention.first),
                            firstCharOffset = if (prevLore != null && prevLore.firstChapter <= firstMention.first) {
                                prevLore.firstCharOffset
                            } else {
                                firstMention.second
                            },
                            blurbRu = ent.blurbRu.ifBlank { prevLore?.blurbRu.orEmpty() },
                            blurbEn = ent.blurbEn.ifBlank { prevLore?.blurbEn.orEmpty() },
                            statusTag = ent.statusTag.ifBlank { prevLore?.statusTag.orEmpty() },
                            edgesJson = serializeEdges(mergedEdges),
                            upToChapter = maxOf(prevLore?.upToChapter ?: 0, chIdx)
                        )
                    )
                }

                // Mark any reader theory revealed in this chapter (strictly <= currentChapterIndex!)
                for ((theoryId, payoff) in parsed.resolvedTheoryPayoffs) {
                    val target = openTheories.firstOrNull { it.id == theoryId } ?: continue
                    companionDao.upsertTheory(
                        target.copy(
                            resolvedChapter = chIdx,
                            payoffNote = payoff
                        )
                    )
                }
                updatedCount++
            }.onFailure { err ->
                if (updatedCount == 0) return@withContext Result.failure(err)
            }
        }

        Result.success(updatedCount)
    }

    suspend fun generateRecap(
        book: BookEntity,
        document: BookDocument,
        currentChapterIndex: Int,
        currentCharOffset: Int,
        scope: RecapScope,
        language: RecapLanguage,
        config: AiTranslatorConfig
    ): Result<String> = withContext(Dispatchers.IO) {
        val safeMax = currentChapterIndex.coerceIn(0, (document.chapters.size - 1).coerceAtLeast(0))

        // Build strictly watermark-bounded context
        val contextBlock = when (scope) {
            RecapScope.SERIES_BRIDGE -> buildSeriesBridgeContext(book)
            RecapScope.LAST_CHAPTERS -> {
                val digests = companionDao.getDigestsUpTo(book.id, safeMax)
                val recentDigests = digests.filter { it.chapterIndex >= (safeMax - 2).coerceAtLeast(0) }
                val currentSlice = extractChapterTextRespectingWatermark(document, safeMax, safeMax, currentCharOffset)
                buildString {
                    if (recentDigests.isNotEmpty()) {
                        appendLine("Recent chapter digests (strictly up to reader's bookmark):")
                        recentDigests.forEach { d ->
                            val sum = if (language == RecapLanguage.RU) d.summaryRu.ifBlank { d.summaryEn } else d.summaryEn.ifBlank { d.summaryRu }
                            appendLine("- Chapter ${d.chapterIndex + 1}: $sum")
                        }
                    } else {
                        val prevCh = (safeMax - 1).coerceAtLeast(0)
                        if (prevCh < safeMax) {
                            appendLine("Previous chapter excerpt (Ch. ${prevCh + 1}):")
                            appendLine(extractChapterTextRespectingWatermark(document, prevCh, safeMax, currentCharOffset).takeLast(2400))
                        }
                    }
                    if (currentSlice.isNotBlank()) {
                        appendLine()
                        appendLine("Current chapter (Ch. ${safeMax + 1}) strictly BEFORE the bookmark:")
                        appendLine(currentSlice.takeLast(3200))
                    }
                }
            }
            RecapScope.STORY_SO_FAR -> {
                val digests = companionDao.getDigestsUpTo(book.id, safeMax)
                val currentSlice = extractChapterTextRespectingWatermark(document, safeMax, safeMax, currentCharOffset)
                buildString {
                    if (digests.isNotEmpty()) {
                        appendLine("Chronological chapter digests from Ch. 1 to Ch. ${safeMax + 1}:")
                        digests.forEach { d ->
                            val sum = if (language == RecapLanguage.RU) d.summaryRu.ifBlank { d.summaryEn } else d.summaryEn.ifBlank { d.summaryRu }
                            appendLine("- Ch. ${d.chapterIndex + 1}: $sum")
                        }
                    } else {
                        appendLine("Excerpts from Chapters 1..${safeMax + 1} strictly before bookmark:")
                        appendLine(extractTextUpToWatermark(document, safeMax, currentCharOffset, maxTotalChars = 6500))
                    }
                    if (currentSlice.isNotBlank()) {
                        appendLine()
                        appendLine("Most recent scene right before bookmark:")
                        appendLine(currentSlice.takeLast(1400))
                    }
                }
            }
        }

        if (contextBlock.isBlank()) {
            return@withContext Result.success(
                if (scope == RecapScope.SERIES_BRIDGE) {
                    "This is the first volume in the series (or no earlier books from \"${book.seriesName.orEmpty()}\" are in your library yet)."
                } else {
                    "You are right at the very beginning of \"${book.title}\". Read a few pages and check back for a spoiler-free recap."
                }
            )
        }

        if (!config.isConfigured) {
            // Useful offline fallback built from cached digests or local excerpt!
            val digests = companionDao.getDigestsUpTo(book.id, safeMax)
            if (digests.isNotEmpty()) {
                val joined = digests.takeLast(if (scope == RecapScope.LAST_CHAPTERS) 2 else 8)
                    .joinToString("\n\n") { d ->
                        val text = if (language == RecapLanguage.RU) d.summaryRu.ifBlank { d.summaryEn } else d.summaryEn.ifBlank { d.summaryRu }
                        "Chapter ${d.chapterIndex + 1}: $text"
                    }
                return@withContext Result.success(joined)
            }
            return@withContext Result.failure(
                IllegalStateException("Add an AI API key in Settings to generate spoiler-free recaps.")
            )
        }

        val systemPrompt = buildString {
            appendLine("You are a Zero-Spoiler literary reading companion for BookPhone.")
            appendLine("CRITICAL ANTI-SPOILER RULE:")
            appendLine("- The reader is currently at Chapter ${safeMax + 1} of \"${book.title}\" by ${book.authorNormalized}.")
            appendLine("- Base your recap STRICTLY AND EXCLUSIVELY on the provided excerpts/digests below.")
            appendLine("- NEVER mention, hint at, or foreshadow ANY twist, reveal, character identity, or event beyond what appears in the provided text, EVEN IF you recognize this famous book from pretraining!")
            appendLine(language.promptInstruction)
            appendLine("Structure concisely: 3-4 crisp bullet points + a 1-sentence 'Right where you left off' anchor. Plain text, no markdown tables.")
        }

        val userPrompt = when (scope) {
            RecapScope.SERIES_BRIDGE -> "Summarize the prior books in the series \"${book.seriesName.orEmpty()}\" to prepare the reader for \"${book.title}\" without spoiling \"${book.title}\" itself:\n\n$contextBlock"
            RecapScope.LAST_CHAPTERS -> "Give a spoiler-free 'Previously On...' catch-up for the recent chapters leading right up to the reader's bookmark:\n\n$contextBlock"
            RecapScope.STORY_SO_FAR -> "Give a concise spoiler-free 'Story So Far' recap from Chapter 1 up to the reader's bookmark:\n\n$contextBlock"
        }

        OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.25,
            maxRetries = 2
        )
    }

    suspend fun findLoreForTap(
        bookId: Long,
        wordOrPhrase: String,
        maxChapter: Int
    ): LoreEntity? = withContext(Dispatchers.IO) {
        val cleaned = wordOrPhrase.trim()
            .removeSuffix("'s")
            .removeSuffix("\u2019s")
            .trim('.', ',', '!', '?', ':', ';', '"', '\'')
        if (cleaned.length < 2) return@withContext null

        val entities = companionDao.getLoreUpToSync(bookId, maxChapter)
        val matched = entities.firstOrNull { ent ->
            if (ent.canonicalName.equals(cleaned, ignoreCase = true)) return@firstOrNull true
            val nameParts = ent.canonicalName.split(' ').filter { it.length >= 3 }
            if (nameParts.any { it.equals(cleaned, ignoreCase = true) }) return@firstOrNull true
            val aliases = parseStringArray(ent.aliasesJson)
            aliases.any { it.equals(cleaned, ignoreCase = true) }
        } ?: return@withContext null

        val snap = CharacterSemanticPalette.resolveAtChapter(matched, maxChapter)
        val edgeJson = JSONArray().apply {
            snap.edges.forEach { e ->
                put(JSONObject().put("target", e.target).put("relation", e.relation))
            }
        }.toString()
        matched.copy(
            blurbRu = snap.blurbRu,
            blurbEn = snap.blurbEn,
            statusTag = snap.statusTag,
            edgesJson = edgeJson,
            colorSlot = snap.colorSlot
        )
    }

    suspend fun submitReaderTheory(
        book: BookEntity,
        document: BookDocument,
        currentChapterIndex: Int,
        currentCharOffset: Int,
        theoryText: String,
        config: AiTranslatorConfig
    ): Result<ReaderTheoryEntity> = withContext(Dispatchers.IO) {
        val cleanTheory = theoryText.trim()
        if (cleanTheory.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Write a theory first."))
        }
        val safeMax = currentChapterIndex.coerceIn(0, (document.chapters.size - 1).coerceAtLeast(0))

        val aiReply = if (config.isConfigured) {
            val digests = companionDao.getDigestsUpTo(book.id, safeMax)
            val evidence = if (digests.isNotEmpty()) {
                digests.takeLast(6).joinToString("\n") { "Ch.${it.chapterIndex + 1}: ${it.summaryEn.ifBlank { it.summaryRu }}" }
            } else {
                extractTextUpToWatermark(document, safeMax, currentCharOffset, maxTotalChars = 4200)
            }

            val sys = """
                You are a poker-faced Zero-Spoiler literary reading companion.
                The reader is ONLY at Chapter ${safeMax + 1} of "${book.title}".
                They just logged a prediction/theory.
                ABSOLUTE RULE: NEVER confirm or deny whether the theory comes true in future chapters, even if you know this famous book!
                Respond in 2-3 playful, thoughtful sentences discussing ONLY the clues already visible up to Chapter ${safeMax + 1} that support or complicate their theory.
            """.trimIndent()

            OpenAiCompatClient.chatCompletion(
                baseUrl = config.baseUrl,
                apiKey = config.apiKey,
                model = config.modelId,
                systemPrompt = sys,
                userPrompt = "Evidence read so far (strictly up to Ch. ${safeMax + 1}):\n$evidence\n\nReader's theory:\n$cleanTheory",
                temperature = 0.45,
                maxRetries = 1
            ).getOrDefault("Logged at Chapter ${safeMax + 1}. Keep reading to see how the clues unfold!")
        } else {
            "Logged at Chapter ${safeMax + 1}. Add an API key in Settings for poker-faced AI clue commentary."
        }

        val entity = ReaderTheoryEntity(
            bookId = book.id,
            chapterIndex = safeMax,
            theoryText = cleanTheory,
            aiReply = aiReply
        )
        val id = companionDao.upsertTheory(entity)
        Result.success(entity.copy(id = id))
    }

    /**
     * Zero-Spoiler Free Chat with your book: answers any question in Russian or English
     * strictly bounded by (currentChapterIndex, currentCharOffset), persisting history in Room.
     */
    suspend fun askBookFreeChat(
        book: BookEntity,
        document: BookDocument,
        currentChapterIndex: Int,
        currentCharOffset: Int,
        question: String,
        config: AiTranslatorConfig
    ): Result<CompanionChatMessageEntity> = withContext(Dispatchers.IO) {
        val cleanQ = question.trim()
        if (cleanQ.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Write a question first."))
        }
        val safeMax = currentChapterIndex.coerceIn(0, (document.chapters.size - 1).coerceAtLeast(0))

        // Persist user message immediately so the conversation feels responsive
        companionDao.insertChatMessage(
            CompanionChatMessageEntity(
                bookId = book.id,
                chapterIndex = safeMax,
                role = "USER",
                messageText = cleanQ
            )
        )

        if (!config.isConfigured) {
            val offlineMsg = CompanionChatMessageEntity(
                bookId = book.id,
                chapterIndex = safeMax,
                role = "ASSISTANT",
                messageText = "Connect an API key (OpenRouter, DeepSeek, or Gemini) in Settings to chat freely with \"${book.title}\" without spoilers."
            )
            val id = companionDao.insertChatMessage(offlineMsg)
            return@withContext Result.success(offlineMsg.copy(id = id))
        }

        val digests = companionDao.getDigestsUpTo(book.id, safeMax)
        val lore = companionDao.getLoreUpToSync(book.id, safeMax).take(16)
        val recentExcerpt = extractTextUpToWatermark(
            document = document,
            currentChapterIndex = safeMax,
            currentCharOffset = currentCharOffset,
            maxTotalChars = 4600
        )
        val recentHistory = companionDao.getChatMessagesSync(book.id)
            .dropLast(1) // exclude the question we just inserted
            .takeLast(6)

        val contextBlock = buildString {
            if (digests.isNotEmpty()) {
                appendLine("=== CHAPTER DIGESTS UP TO CHAPTER ${safeMax + 1} ===")
                digests.takeLast(12).forEach { d ->
                    appendLine("Ch.${d.chapterIndex + 1}: ${d.summaryEn.ifBlank { d.summaryRu }}")
                }
            }
            if (lore.isNotEmpty()) {
                appendLine("=== KNOWN CHARACTERS / PLACES UP TO CHAPTER ${safeMax + 1} ===")
                lore.forEach { l ->
                    val desc = l.blurbEn.ifBlank { l.blurbRu }.take(140)
                    appendLine("- ${l.canonicalName} (${l.category}, first seen Ch.${l.firstChapter + 1}): $desc")
                }
            }
            if (recentExcerpt.isNotBlank()) {
                appendLine("=== RECENT TEXT READ SO FAR (STRICTLY STOPPING AT READER'S CURRENT SPOT) ===")
                appendLine(recentExcerpt)
            }
            if (recentHistory.isNotEmpty()) {
                appendLine("=== RECENT CHAT TURNS ===")
                recentHistory.forEach { m ->
                    appendLine("${m.role}: ${m.messageText.take(360)}")
                }
            }
        }

        val systemPrompt = """
            You are a warm, insightful Zero-Spoiler AI Co-Reader for "${book.title}" by ${book.authorNormalized}.
            The reader is currently at Chapter ${safeMax + 1} of ${document.chapters.size}.
            HARD ZERO-SPOILER RULE:
            - NEVER reveal, hint at, confirm, or deny ANY plot twist, death, betrayal, secret identity, or event occurring AFTER Chapter ${safeMax + 1} (even if you recognize this famous book from pretraining!).
            - If the reader asks about something not yet revealed by Chapter ${safeMax + 1}, playfully say it hasn't been revealed yet up to Chapter ${safeMax + 1}.
            - You MAY explain idioms, English nuances, historical/cultural references, character motivations, or recap clues strictly up to Chapter ${safeMax + 1}.
            - Reply in the SAME language the reader used (Russian if they asked in Russian, English if they asked in English).
            - Keep answers clear, vivid, and concise (1-3 short paragraphs).
        """.trimIndent()

        val replyRes = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = "$contextBlock\n\nReader's question:\n$cleanQ",
            temperature = 0.35,
            maxRetries = 1
        )

        replyRes.fold(
            onSuccess = { replyText ->
                val saved = CompanionChatMessageEntity(
                    bookId = book.id,
                    chapterIndex = safeMax,
                    role = "ASSISTANT",
                    messageText = replyText.trim()
                )
                val id = companionDao.insertChatMessage(saved)
                Result.success(saved.copy(id = id))
            },
            onFailure = { err ->
                Result.failure(err)
            }
        )
    }

    suspend fun loadOpenMysteriesUpTo(bookId: Long, maxChapter: Int): List<MysteryItem> = withContext(Dispatchers.IO) {
        val digests = companionDao.getDigestsUpTo(bookId, maxChapter)
        val byQuestion = linkedMapOf<String, MysteryItem>()
        for (d in digests) {
            val arr = runCatching { JSONArray(d.mysteriesJson) }.getOrNull() ?: continue
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val q = obj.optString("question").trim()
                val st = obj.optString("status", "OPEN").uppercase(Locale.ROOT)
                if (q.isNotBlank()) {
                    byQuestion[q.lowercase(Locale.ROOT)] = MysteryItem(q, st, d.chapterIndex)
                }
            }
        }
        byQuestion.values.sortedBy { it.status == "RESOLVED" }
    }

    private suspend fun buildSeriesBridgeContext(book: BookEntity): String {
        val seriesName = book.seriesName?.takeIf { it.isNotBlank() } ?: return ""
        val seriesBooks = bookDao.getBooksBySeriesSync(seriesName)
        val priorBooks = seriesBooks.filter { candidate ->
            candidate.id != book.id &&
                candidate.sourceBookId != book.id &&
                book.sourceBookId != candidate.id &&
                ((candidate.seriesIndex != null && book.seriesIndex != null && candidate.seriesIndex < book.seriesIndex) ||
                    (candidate.seriesIndex == null && candidate.id < book.id))
        }
        if (priorBooks.isEmpty()) return ""

        val sb = StringBuilder()
        for (prev in priorBooks.take(4)) {
            sb.appendLine("=== Prior Volume: ${prev.title} (#${prev.seriesIndex?.toInt() ?: "?"}) ===")
            val digests = companionDao.getDigestsUpTo(prev.id, 999)
            if (digests.isNotEmpty()) {
                digests.takeLast(6).forEach { d ->
                    sb.appendLine("Ch.${d.chapterIndex + 1}: ${d.summaryEn.ifBlank { d.summaryRu }}")
                }
            } else if (prev.annotation.isNotBlank()) {
                sb.appendLine("Synopsis: ${prev.annotation.take(600)}")
            }
        }
        return sb.toString().trim()
    }

    internal data class ParsedEntityDelta(
        val canonicalName: String,
        val aliases: List<String>,
        val category: String,
        val blurbRu: String,
        val blurbEn: String,
        val statusTag: String,
        val edges: List<LoreEdge>
    )

    internal data class ParsedChapterDigest(
        val summaryRu: String,
        val summaryEn: String,
        val endSceneState: String,
        val entities: List<ParsedEntityDelta>,
        val rawEntitiesJson: String,
        val rawMysteriesJson: String,
        val resolvedTheoryPayoffs: List<Pair<Long, String>>
    )

    private suspend fun digestSingleChapterWithAi(
        book: BookEntity,
        chapterIndex: Int,
        chapterTitle: String,
        chapterText: String,
        knownEntityNames: List<String>,
        openTheories: List<ReaderTheoryEntity>,
        config: AiTranslatorConfig
    ): Result<ParsedChapterDigest> {
        val theoriesPrompt = if (openTheories.isEmpty()) {
            ""
        } else {
            "\nOpen reader theories (ONLY mark resolved if explicitly confirmed or disproved INSIDE this chapter text):\n" +
                openTheories.joinToString("\n") { "[ID=${it.id}] ${it.theoryText}" }
        }

        val systemPrompt = """
            You are a Zero-Spoiler literary indexer. Extract ONLY facts explicitly present in the provided chapter text.
            NEVER use outside knowledge from future chapters!
            Return ONLY valid JSON with this exact schema:
            {
              "summary_ru": "2-3 sentence summary in Russian",
              "summary_en": "2-3 sentence summary in clear English",
              "end_scene_state": "1 short sentence of where the scene leaves off",
              "entities": [
                {
                  "name": "Canonical Name",
                  "aliases": ["Nickname"],
                  "category": "CHARACTER",
                  "blurb_ru": "1 short sentence in Russian based ONLY on text so far",
                  "blurb_en": "1 short sentence in English based ONLY on text so far",
                  "status": "Alive / Active / Location",
                  "edges": [{"target": "Other Entity Name", "relation": "mentor / rival / ally / home"}]
                }
              ],
              "mysteries": [{"question": "Short open question raised in this chapter", "status": "OPEN"}],
              "resolved_theories": [{"id": 123, "payoff": "Short spoiler-safe confirmation/twist note from this chapter"}]
            }
            Category must be one of: CHARACTER, PLACE, FACTION. Keep max 6 most important entities and max 3 mysteries.
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("Book: ${book.title} by ${book.authorNormalized}")
            appendLine("Chapter ${chapterIndex + 1}: $chapterTitle")
            if (knownEntityNames.isNotEmpty()) {
                appendLine("Known names so far (reuse canonical spellings when matching): ${knownEntityNames.joinToString(", ")}")
            }
            if (theoriesPrompt.isNotBlank()) appendLine(theoriesPrompt)
            appendLine()
            appendLine("Chapter text (strictly up to reader's bookmark):")
            appendLine(chapterText)
        }

        val rawRes = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.15,
            maxRetries = 2
        )
        val raw = rawRes.getOrElse { return Result.failure(it) }
        return runCatching { parseDigestJson(raw) }
    }

    companion object {

        /**
         * HARD WATERMARK ENFORCEMENT:
         * Extracts text from chapters 0..currentChapterIndex, truncating currentChapterIndex
         * strictly at or before currentCharOffset. Future chapters are NEVER touched.
         */
        fun extractTextUpToWatermark(
            document: BookDocument,
            currentChapterIndex: Int,
            currentCharOffset: Int,
            maxTotalChars: Int = 9000
        ): String {
            if (document.chapters.isEmpty()) return ""
            val safeMax = currentChapterIndex.coerceIn(0, document.chapters.lastIndex)
            val sb = StringBuilder()
            for (idx in 0..safeMax) {
                val slice = extractChapterTextRespectingWatermark(document, idx, safeMax, currentCharOffset)
                if (slice.isBlank()) continue
                val ch = document.chapters[idx]
                sb.append("=== Chapter ").append(idx + 1).append(": ").append(ch.title).appendLine(" ===")
                sb.appendLine(slice)
                sb.appendLine()
            }
            val full = sb.toString().trim()
            return if (full.length <= maxTotalChars) full else full.takeLast(maxTotalChars)
        }

        fun extractChapterTextRespectingWatermark(
            document: BookDocument,
            chapterIndex: Int,
            watermarkChapter: Int,
            watermarkCharOffset: Int
        ): String {
            if (chapterIndex > watermarkChapter) return ""
            val chapter = document.chapters.getOrNull(chapterIndex) ?: return ""
            val full = flattenChapterText(chapter)
            if (chapterIndex < watermarkChapter) return full
            // Strictly truncate current chapter at watermarkCharOffset (never past it!)
            val safeLimit = watermarkCharOffset.coerceIn(0, full.length)
            if (safeLimit == 0) return full.take(minOf(1400, full.length)) // Visible opening page when starting Ch. 1
            return full.substring(0, safeLimit).trimEnd()
        }

        fun flattenChapterText(chapter: BookChapter): String {
            val sb = StringBuilder()
            for (block in chapter.blocks) {
                when (block) {
                    is DocBlock.Heading -> sb.append(block.text).append("\n\n")
                    is DocBlock.Paragraph -> sb.append(block.text).append('\n')
                    is DocBlock.Quote -> sb.append(block.text).append("\n\n")
                    is DocBlock.Poem -> sb.append(block.lines.joinToString("\n")).append("\n\n")
                    is DocBlock.Image, DocBlock.Divider -> Unit
                }
            }
            return sb.toString()
        }

        /**
         * Instant offline proper-noun cast extractor (strictly bounded by watermark!)
         * so Constellation & Jump-to-1st-Mention work immediately even before AI sync.
         */
        fun extractLocalHeuristicEntitiesUpTo(
            bookId: Long,
            document: BookDocument,
            maxChapter: Int,
            currentCharOffset: Int
        ): List<LoreEntity> {
            val safeMax = maxChapter.coerceIn(0, (document.chapters.size - 1).coerceAtLeast(0))
            val stopWords = setOf(
                "The", "And", "But", "For", "Nor", "With", "That", "This", "These", "Those", "There", "Their",
                "They", "When", "Where", "What", "Which", "While", "After", "Before", "From", "Into", "Upon",
                "Then", "Than", "Here", "Some", "Such", "Only", "Over", "Under", "Again", "Still", "Even",
                "Chapter", "Part", "Book", "Prologue", "Epilogue", "Section", "Monday", "Tuesday", "Wednesday",
                "Thursday", "Friday", "Saturday", "Sunday", "January", "February", "March", "April", "May",
                "June", "July", "August", "September", "October", "November", "December", "However", "Perhaps",
                "Because", "Although", "Though", "Through", "Nothing", "Something", "Everything", "Someone",
                "Глава", "Часть", "Книга", "Пролог", "Эпилог", "Когда", "Потом", "Тогда", "Однако", "Только",
                "После", "Перед", "Через", "Вдруг", "Словно", "Чтобы", "Потому", "Никто", "Ничего"
            )

            val counts = HashMap<String, Int>()
            val firstPos = HashMap<String, Pair<Int, Int>>()
            val coAppear = HashMap<String, MutableMap<String, Int>>()
            val nameRegex = Regex("""\b([A-ZА-ЯЁ][a-zа-яё]{2,}(?:\s+[A-ZА-ЯЁ][a-zа-яё]{2,})?)\b""")
            val extraStops = stopWords + setOf(
                "Wait", "Every", "Inside", "Outside", "Always", "Never", "Before", "Suddenly",
                "Quiet", "Silent", "Slowly", "Quickly", "Perhaps", "Almost", "Under", "Above",
                "Between", "Without", "Within", "Across", "Toward", "Towards", "Against", "Around",
                "Did", "Does", "Done", "Stay", "Look", "Let", "Voices", "Wait until", "Inside the", "Every winter"
            )

            for (chIdx in 0..safeMax) {
                val text = extractChapterTextRespectingWatermark(document, chIdx, safeMax, currentCharOffset)
                val paragraphs = text.split('\n')
                var runningOffset = 0
                for (p in paragraphs) {
                    val foundInPara = linkedSetOf<String>()
                    for (m in nameRegex.findAll(p)) {
                        val raw = m.groupValues[1].trim()
                        val parts = raw.split(' ')
                        if (parts.any { it in extraStops }) continue
                        if (raw.length < 3) continue
                        // Skip single capitalized words right at sentence or quote start unless they appear mid-sentence elsewhere or >=2x
                        val idxInP = m.range.first
                        val isQuoteOrParaStart = idxInP == 0 ||
                            (idxInP == 1 && p[0] in "\"'\u201C\u00AB\u2014-") ||
                            (idxInP >= 1 && p[idxInP - 1] in "\"\u201C\u00AB")
                        val isAfterSentenceEnd = (idxInP >= 2 && p[idxInP - 2] in ".!?:;" && p[idxInP - 1].isWhitespace()) ||
                            (idxInP >= 3 && p[idxInP - 3] in ".!?" && p[idxInP - 2] in "\"'\u201D\u00BB" && p[idxInP - 1].isWhitespace())
                        val isSentenceStart = isQuoteOrParaStart || isAfterSentenceEnd
                        val weight = if (isSentenceStart && parts.size == 1) 1 else 2
                        counts[raw] = (counts[raw] ?: 0) + weight
                        firstPos.putIfAbsent(raw, chIdx to (runningOffset + m.range.first))
                        foundInPara.add(raw)
                    }
                    val list = foundInPara.toList()
                    for (i in list.indices) {
                        for (j in i + 1 until list.size) {
                            val a = list[i]
                            val b = list[j]
                            coAppear.getOrPut(a) { mutableMapOf() }.merge(b, 1, Int::plus)
                            coAppear.getOrPut(b) { mutableMapOf() }.merge(a, 1, Int::plus)
                        }
                    }
                    runningOffset += p.length + 1
                }
            }

            val topNames = counts.entries
                .filter { it.value >= 2 }
                .sortedByDescending { it.value }
                .take(12)
                .map { it.key }
            val topSet = topNames.toSet()

            return topNames.map { name ->
                val (fCh, fOff) = firstPos[name] ?: (0 to 0)
                val edges = coAppear[name].orEmpty()
                    .filterKeys { it in topSet && it != name }
                    .entries
                    .sortedByDescending { it.value }
                    .take(3)
                    .map { LoreEdge(target = it.key, relation = "seen together") }
                val mentions = maxOf(1, (counts[name] ?: 2) / 2)

                LoreEntity(
                    bookId = bookId,
                    canonicalName = name,
                    aliasesJson = "[]",
                    category = if (name.contains("Harbor", true) || name.contains("Manor", true) || name.contains("City", true)) "PLACE" else "CHARACTER",
                    firstChapter = fCh,
                    firstCharOffset = fOff,
                    blurbRu = "Упомянут $mentions раз(а) до гл. ${safeMax + 1}. Нажмите Sync для подробного ИИ-досье.",
                    blurbEn = "Mentioned $mentions time(s) up to Ch. ${safeMax + 1}. Tap Sync for a rich AI dossier.",
                    statusTag = "First seen Ch. ${fCh + 1}",
                    edgesJson = serializeEdges(edges),
                    upToChapter = safeMax
                )
            }
        }

        internal fun findFirstMentionUpTo(
            document: BookDocument,
            names: List<String>,
            maxChapter: Int
        ): Pair<Int, Int> {
            val cleanNames = names.map { it.trim() }.filter { it.length >= 2 }
            if (cleanNames.isEmpty()) return 0 to 0
            val safeMax = maxChapter.coerceIn(0, (document.chapters.size - 1).coerceAtLeast(0))
            for (chIdx in 0..safeMax) {
                val text = flattenChapterText(document.chapters[chIdx])
                for (name in cleanNames) {
                    val idx = text.indexOf(name, ignoreCase = true)
                    if (idx >= 0) return chIdx to idx
                }
            }
            return safeMax to 0
        }

        internal fun parseDigestJson(raw: String): ParsedChapterDigest {
            val cleaned = raw
                .replace(Regex("^```(?:json)?\\s*", RegexOption.MULTILINE), "")
                .replace(Regex("```\\s*$", RegexOption.MULTILINE), "")
                .trim()
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start < 0 || end <= start) {
                throw IllegalStateException("Companion AI did not return JSON")
            }
            val json = JSONObject(cleaned.substring(start, end + 1))
            val summaryRu = json.optString("summary_ru").trim()
            val summaryEn = json.optString("summary_en").trim()
            val endScene = json.optString("end_scene_state").trim()

            val entitiesArr = json.optJSONArray("entities") ?: JSONArray()
            val entities = mutableListOf<ParsedEntityDelta>()
            for (i in 0 until entitiesArr.length()) {
                val obj = entitiesArr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isBlank()) continue
                val aliases = parseStringArray(obj.optJSONArray("aliases")?.toString())
                val cat = obj.optString("category", "CHARACTER").trim().uppercase(Locale.ROOT)
                    .takeIf { it in setOf("CHARACTER", "PLACE", "FACTION") } ?: "CHARACTER"
                val edgesArr = obj.optJSONArray("edges") ?: JSONArray()
                val edges = mutableListOf<LoreEdge>()
                for (j in 0 until edgesArr.length()) {
                    val e = edgesArr.optJSONObject(j) ?: continue
                    val target = e.optString("target").trim()
                    val rel = e.optString("relation").trim()
                    if (target.isNotBlank()) edges.add(LoreEdge(target, rel))
                }
                entities.add(
                    ParsedEntityDelta(
                        canonicalName = name,
                        aliases = aliases,
                        category = cat,
                        blurbRu = obj.optString("blurb_ru").trim(),
                        blurbEn = obj.optString("blurb_en").trim(),
                        statusTag = obj.optString("status").trim(),
                        edges = edges
                    )
                )
            }

            val mysteriesArr = json.optJSONArray("mysteries") ?: JSONArray()
            val resolvedArr = json.optJSONArray("resolved_theories") ?: JSONArray()
            val payoffs = mutableListOf<Pair<Long, String>>()
            for (i in 0 until resolvedArr.length()) {
                val obj = resolvedArr.optJSONObject(i) ?: continue
                val id = obj.optLong("id", -1L)
                val note = obj.optString("payoff").trim()
                if (id > 0L && note.isNotBlank()) payoffs.add(id to note)
            }

            return ParsedChapterDigest(
                summaryRu = summaryRu,
                summaryEn = summaryEn,
                endSceneState = endScene,
                entities = entities,
                rawEntitiesJson = entitiesArr.toString(),
                rawMysteriesJson = mysteriesArr.toString(),
                resolvedTheoryPayoffs = payoffs
            )
        }

        fun parseStringArray(json: String?): List<String> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { arr.optString(it)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            } catch (_: Throwable) {
                emptyList()
            }
        }

        fun parseEdges(json: String?): List<LoreEdge> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { idx ->
                    val o = arr.optJSONObject(idx) ?: return@mapNotNull null
                    val t = o.optString("target").trim()
                    if (t.isBlank()) null else LoreEdge(t, o.optString("relation").trim())
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }

        fun serializeEdges(edges: List<LoreEdge>): String {
            val arr = JSONArray()
            edges.forEach { e ->
                arr.put(JSONObject().put("target", e.target).put("relation", e.relation))
            }
            return arr.toString()
        }

        private fun mergeEdges(existing: List<LoreEdge>, incoming: List<LoreEdge>): List<LoreEdge> {
            val map = linkedMapOf<String, LoreEdge>()
            existing.forEach { map[it.target.lowercase(Locale.ROOT)] = it }
            incoming.forEach { map[it.target.lowercase(Locale.ROOT)] = it }
            return map.values.take(10)
        }

        private fun shortHash(text: String): String {
            val d = MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
            return d.take(8).joinToString("") { "%02x".format(it) }
        }
    }
}
