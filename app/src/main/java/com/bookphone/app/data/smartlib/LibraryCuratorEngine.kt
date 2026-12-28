package com.bookphone.app.data.smartlib

import com.bookphone.app.data.booktranslate.OpenAiCompatClient
import com.bookphone.app.data.db.BookCollectionEntity
import com.bookphone.app.data.db.BookCollectionItemEntity
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.ExternalBookRatingEntity
import com.bookphone.app.data.db.LibraryTasteProfileEntity
import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.lexical.BookCompassScore
import com.bookphone.app.data.prefs.AiTranslatorConfig
import com.bookphone.app.data.translate.EnglishAiCoach
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

enum class CuratorTemplate(
    val title: String,
    val subtitle: String,
    val accentColorKey: String,
    val defaultPrompt: String,
    val preferredKeywords: List<String>
) {
    PHILOSOPHY_LADDER(
        title = "Philosophy & Ideas",
        subtitle = "Step-by-step from accessible intros to deep classics",
        accentColorKey = "plum",
        defaultPrompt = "Build an ordered reading roadmap on philosophy, worldview, and big ideas from my library, starting with the most approachable entry book and progressing to deeper classics.",
        preferredKeywords = listOf("philosophy", "philosoph", "философ", "stoic", "стоиц", "ethics", "этик", "logic", "essay", "эссе", "meaning", "смысл", "nietzsche", "ницше", "plato", "платон", "seneca", "сенек", "camus", "камю", "sartre", "сартр", "dostoevsky", "достоевск", "existential")
    ),
    ENGLISH_ESCALATOR(
        title = "English i+1 Ladder",
        subtitle = "Gradual climb from comfortable English to rich prose",
        accentColorKey = "cobalt",
        defaultPrompt = "Build a 6-8 book English reading escalator from my library ordered strictly from easiest vocabulary to richer literary English so I grow smoothly without burnout.",
        preferredKeywords = listOf("en", "english", "novel", "fiction", "adventure", "mystery", "sci-fi", "fantasy")
    ),
    HIDDEN_GEMS(
        title = "Unread Hidden Gems",
        subtitle = "Standout unread books hiding in your collection",
        accentColorKey = "amber",
        defaultPrompt = "Pick 6-8 remarkable unread books hiding in my library that deserve immediate attention, mixing strong storytelling with memorable ideas.",
        preferredKeywords = emptyList()
    ),
    WEEKEND_READS(
        title = "Short Weekend Reads",
        subtitle = "Compact books you can finish in 1-2 evenings",
        accentColorKey = "sage",
        defaultPrompt = "Curate a crisp 5-7 book shelf of shorter, fast-moving books from my library ideal for finishing over a weekend.",
        preferredKeywords = listOf("novella", "stories", "рассказ", "повесть", "short")
    ),
    WORLDBUILDING(
        title = "Sci-Fi & Fantasy",
        subtitle = "Immersive worlds ordered by depth & entry ease",
        accentColorKey = "terracotta",
        defaultPrompt = "Build an immersive Sci-Fi & Fantasy reading vector from my library, ordering from gripping entry points to expansive worldbuilding epics.",
        preferredKeywords = listOf("sci-fi", "science fiction", "fantasy", "фантаст", "фэнтез", "space", "космос", "magic", "маги", "dystopia", "антиутоп", "cyberpunk", "киберпанк", "dune", "дюна")
    ),
    NONFICTION_TRACK(
        title = "History & Science",
        subtitle = "Structured non-fiction & psychology curriculum",
        accentColorKey = "slate",
        defaultPrompt = "Design a structured History, Science, and Psychology reading track from my library ordered from accessible overviews to deeper analytical works.",
        preferredKeywords = listOf("history", "истор", "science", "наук", "psycholog", "психолог", "biolog", "биолог", "physics", "физик", "econom", "эконом", "biography", "биограф", "non-fiction", "nonfiction", "нон-фикшн", "popsci")
    ),
    TASTE_DNA_MATCH(
        title = "Matches My DNA",
        subtitle = "Tailored to books you finished & quoted most",
        accentColorKey = "terracotta",
        defaultPrompt = "Analyze my Taste DNA (finished books, favorite genres, and quoted passages) and curate 6-8 unread books in my library that match the exact atmosphere and depth I enjoy most.",
        preferredKeywords = emptyList()
    )
}

data class LocalTasteDna(
    val totalBooks: Int = 0,
    val finishedCount: Int = 0,
    val readingCount: Int = 0,
    val unreadCount: Int = 0,
    val quotesCount: Int = 0,
    val vocabCardsCount: Int = 0,
    val estimatedVocabSize: Int = 3500,
    val cefrLabel: String = "B1-B2",
    val languageCounts: Map<String, Int> = emptyMap(),
    val topGenres: List<Pair<String, Int>> = emptyList(),
    val topAuthors: List<Pair<String, Int>> = emptyList(),
    val mostQuotedBooks: List<Pair<String, Int>> = emptyList(),
    val ratedLibraryCount: Int = 0,
    val ratedExternalCount: Int = 0,
    val averageRating: Float = 0f,
    val lovedBooksCount: Int = 0,
    val topRatedBooks: List<Triple<String, String, Int>> = emptyList() // (title, author, rating)
) {
    val totalRatedCount: Int get() = ratedLibraryCount + ratedExternalCount
}

data class RatedBookSignal(
    val normalizedKey: String,
    val title: String,
    val author: String,
    val genres: String,
    val rating: Int,
    val reviewNote: String,
    val isExternal: Boolean,
    val updatedAt: Long
)

data class RatingTasteProfile(
    val loved: List<RatedBookSignal>,
    val mixed: List<RatedBookSignal>,
    val disliked: List<RatedBookSignal>,
    val authorAffinityBySurname: Map<String, Float>,
    val lovedGenres: Set<String>,
    val dislikedGenres: Set<String>,
    val alreadyRatedKeys: Set<String>
) {
    val totalCount: Int get() = loved.size + mixed.size + disliked.size

    fun formatPromptBlock(maxLoved: Int = 14, maxDisliked: Int = 8): String {
        if (totalCount == 0) return ""
        return buildString {
            if (loved.isNotEmpty()) {
                appendLine("Reader's HIGHLY RATED favorites (4-5 stars; includes both library & online books - strongly align tone, depth & quality with these):")
                loved.take(maxLoved).forEach { r ->
                    val origin = if (r.isExternal) " [External/Online]" else ""
                    val genrePart = r.genres.takeIf { it.isNotBlank() }?.let { " | $it" }.orEmpty()
                    val notePart = r.reviewNote.takeIf { it.isNotBlank() }?.let { " | Reader note: \"${it.take(120)}\"" }.orEmpty()
                    appendLine("- ${r.rating}/5 \"${r.title}\" by ${r.author}$origin$genrePart$notePart")
                }
            }
            if (disliked.isNotEmpty()) {
                appendLine("Reader's LOW RATED dislikes (1-2 stars - avoid similar flaws, pacing, or authors):")
                disliked.take(maxDisliked).forEach { r ->
                    val notePart = r.reviewNote.takeIf { it.isNotBlank() }?.let { " | Reader note: \"${it.take(120)}\"" }.orEmpty()
                    appendLine("- ${r.rating}/5 \"${r.title}\" by ${r.author}$notePart")
                }
            }
            if (mixed.isNotEmpty()) {
                val sample = mixed.take(4).joinToString("; ") { "3/5 \"${it.title}\" (${it.author})" }
                appendLine("Reader's 3/5 mixed books: $sample")
            }
        }.trim()
    }
}

data class CuratedStepDraft(
    val book: BookEntity?, // null when missing classic / ghost slot
    val stepTag: String,
    val rationale: String,
    val missingTitle: String = "",
    val missingAuthor: String = ""
) {
    val isMissingFromLibrary: Boolean get() = book == null
}

data class CuratedRoadmapDraft(
    val title: String,
    val description: String,
    val accentColorKey: String,
    val sourcePrompt: String,
    val isAiGenerated: Boolean,
    val steps: List<CuratedStepDraft>
)

/**
 * Scale-aware AI Library Curator, Collection Architect, and Taste DNA analyzer.
 * Handles libraries from 10 books to 5,000+ books by locally scoring and compacting
 * a high-signal candidate pool before calling the LLM, while guaranteeing 80-90%
 * of picks map to real bookIds already on the user's device.
 */
class LibraryCuratorEngine(
    private val database: BookPhoneDatabase
) {
    private val collectionDao = database.collectionDao()

    suspend fun curateRoadmap(
        allBooks: List<BookEntity>,
        externalRatings: List<ExternalBookRatingEntity> = emptyList(),
        compassScores: Map<Long, BookCompassScore>,
        quotes: List<QuoteHighlightEntity>,
        tasteDna: LocalTasteDna,
        tasteProfile: LibraryTasteProfileEntity?,
        template: CuratorTemplate?,
        customQuestion: String,
        languageFilter: String?, // null = any, "en", "ru"
        includeMissingSuggestions: Boolean,
        config: AiTranslatorConfig
    ): Result<CuratedRoadmapDraft> = withContext(Dispatchers.IO) {
        val effectivePrompt = customQuestion.trim().ifBlank {
            template?.defaultPrompt ?: "Build an ordered reading roadmap from my library."
        }
        val langScoped = if (languageFilter.isNullOrBlank()) {
            allBooks
        } else {
            allBooks.filter { it.language.equals(languageFilter, ignoreCase = true) }
                .ifEmpty { allBooks }
        }

        if (langScoped.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Add a book folder first so the curator can analyze your library."))
        }

        val ratingSignals = buildRatingTasteProfile(allBooks, externalRatings)
        val candidates = selectCandidatePool(
            books = langScoped,
            compassScores = compassScores,
            template = template,
            query = effectivePrompt,
            tasteDna = tasteDna,
            ratingProfile = ratingSignals,
            maxCandidates = 185
        )

        if (!config.isConfigured) {
            return@withContext Result.success(
                buildOfflineRoadmapFallback(
                    candidates = candidates,
                    compassScores = compassScores,
                    template = template,
                    prompt = effectivePrompt,
                    ratingProfile = ratingSignals
                )
            )
        }

        val booksById = allBooks.associateBy { it.id }
        val catalogLines = candidates.joinToString("\n") { b ->
            val hours = ((b.fileSize.coerceAtLeast(30_000L) / 140_000.0).coerceIn(0.5, 40.0) * 10.0).roundToInt() / 10.0
            val comp = compassScores[b.id]
            val cefrPart = comp?.let { " | ${it.cefrBand} (${it.knownCoveragePercent.roundToInt()}% known)" }.orEmpty()
            val serPart = b.seriesName?.takeIf { it.isNotBlank() }?.let { s ->
                val idx = b.seriesIndex?.let { if (it % 1f == 0f) " #${it.toInt()}" else " #$it" }.orEmpty()
                " | Series: $s$idx"
            }.orEmpty()
            val genrePart = b.genres.takeIf { it.isNotBlank() }?.let { " | $it" }.orEmpty()
            val statusPart = when (b.readingStatus) {
                ReadingStatus.FINISHED -> "FINISHED"
                ReadingStatus.READING -> "READING ${(b.progressPercent * 100).roundToInt()}%"
                ReadingStatus.WANT_TO_READ -> "UP_NEXT"
                else -> "UNREAD"
            }
            val ratingPart = if (b.userRating in 1..5) " | Rated ${b.userRating}/5" else ""
            "[${b.id}] ${b.title.take(70)} - ${b.authorNormalized.take(40)} | ${b.language.uppercase()}$serPart$genrePart | $statusPart$ratingPart | ~${hours}h$cefrPart"
        }

        val missingRule = if (includeMissingSuggestions) {
            "Also include 1-2 optional 'missing_recommendations' for foundational books NOT in the catalog and NOT already rated by the user that would elevate this vector (keep 80-90% strictly from the user's catalog!)."
        } else {
            "Return an empty 'missing_recommendations' array and recommend ONLY books from the provided catalog."
        }

        val systemPrompt = """
            You are an expert personal librarian & reading-vector architect inside BookPhone.
            The user has a personal library of ${allBooks.size} total books (${tasteDna.finishedCount} finished, ${tasteDna.unreadCount} unread, ${ratingSignals.totalCount} rated across library & online).
            Below is the pre-filtered candidate pool of ${candidates.size} books from their actual device library.
            RULES:
            1. Select 5 to 9 books strictly using exact integer "book_id" values from the [id] brackets in the catalog below, ordered as a coherent progression (e.g., Entry -> Core -> Deep -> Masterpiece).
            2. Prefer UNREAD or IN-PROGRESS books unless a finished/highly-rated book is an essential anchor. Actively prioritize styles, themes, and authors aligned with their 4-5/5 favorites and steer away from their 1-2/5 dislikes.
            3. $missingRule
            4. Write the collection title, description, and each book's 1-2 sentence rationale in the SAME language as the user's question (or concise Russian if the request is in Russian, English if English).
            5. Return ONLY valid JSON:
            {
              "title": "Crisp collection title (3-7 words)",
              "description": "1-2 sentence explanation of this reading vector and how it progresses",
              "accent_color": "terracotta|sage|cobalt|plum|amber|slate",
              "steps": [
                {
                  "book_id": 123,
                  "step_tag": "Entry|Core|Deep|Masterpiece|Bonus",
                  "rationale": "1-2 concise sentences on why to read this book at this exact step and its difficulty"
                }
              ],
              "missing_recommendations": [
                {
                  "title": "Book Title",
                  "author": "Author Name",
                  "step_tag": "Missing Classic",
                  "rationale": "1 sentence on why adding this book would complement the library"
                }
              ]
            }
        """.trimIndent()

        val ratingsPromptBlock = ratingSignals.formatPromptBlock()
        val userPrompt = buildString {
            appendLine("User Request: $effectivePrompt")
            if (tasteProfile != null && tasteProfile.archetype.isNotBlank()) {
                appendLine("User Taste DNA: ${tasteProfile.archetype} - ${tasteProfile.summaryRu.ifBlank { tasteProfile.summaryEn }}")
            } else if (tasteDna.topGenres.isNotEmpty() || tasteDna.topAuthors.isNotEmpty()) {
                appendLine(
                    "User Taste Signals: top genres=${tasteDna.topGenres.take(4).joinToString { it.first }}, " +
                        "top authors=${tasteDna.topAuthors.take(4).joinToString { it.first }}, " +
                        "English level=${tasteDna.cefrLabel} (~${tasteDna.estimatedVocabSize} words)"
                )
            }
            if (ratingsPromptBlock.isNotBlank()) {
                appendLine()
                appendLine(ratingsPromptBlock)
            }
            if (quotes.isNotEmpty()) {
                val sampleQuotes = quotes.take(3).joinToString(" / ") { "\"${it.quoteText.take(90)}\" (${it.bookTitle})" }
                appendLine("Favorite saved quotes: $sampleQuotes")
            }
            appendLine()
            appendLine("USER LIBRARY CANDIDATES:")
            append(catalogLines)
        }

        val rawRes = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.35
        )

        rawRes.map { rawText ->
            parseRoadmapJson(
                rawText = rawText,
                booksById = booksById,
                allBooks = allBooks,
                fallbackTitle = template?.title ?: "AI Reading Roadmap",
                fallbackColor = template?.accentColorKey ?: "terracotta",
                sourcePrompt = effectivePrompt,
                includeMissing = includeMissingSuggestions,
                alreadyRatedExternalKeys = ratingSignals.alreadyRatedKeys
            )
        }
    }

    suspend fun generateAiTastePortrait(
        allBooks: List<BookEntity>,
        externalRatings: List<ExternalBookRatingEntity> = emptyList(),
        quotes: List<QuoteHighlightEntity>,
        dna: LocalTasteDna,
        config: AiTranslatorConfig
    ): Result<LibraryTasteProfileEntity> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext Result.failure(
                IllegalStateException("Connect an AI API key in Settings to generate an AI Taste Portrait.")
            )
        }

        val ratingSignals = buildRatingTasteProfile(allBooks, externalRatings)
        val ratingsPromptBlock = ratingSignals.formatPromptBlock(maxLoved = 18, maxDisliked = 10)
        val finishedTitles = allBooks.filter { it.readingStatus == ReadingStatus.FINISHED }
            .sortedByDescending { it.lastReadAt }
            .take(25)
            .joinToString("; ") {
                val r = if (it.userRating in 1..5) " [${it.userRating}/5]" else ""
                "${it.title} (${it.authorNormalized})$r"
            }
        val readingTitles = allBooks.filter { it.readingStatus == ReadingStatus.READING }
            .sortedByDescending { it.lastReadAt }
            .take(10)
            .joinToString("; ") { "${it.title} (${(it.progressPercent * 100).roundToInt()}%)" }
        val sampleCatalog = allBooks.shuffled().take(35).joinToString("; ") { "${it.title} (${it.authorNormalized})" }
        val sampleQuotes = quotes.take(8).joinToString("\n") { "- \"${it.quoteText.take(140)}\" (${it.bookTitle})" }

        val systemPrompt = """
            You are a perceptive literary critic creating a concise personal "Reading Taste DNA" portrait from a reader's explicit book ratings (both library & online books), finished books, and saved quotes.
            Pay special attention to their 4-5/5 favorites, 1-2/5 dislikes, and personal notes.
            Return ONLY valid JSON:
            {
              "archetype": "Memorable 2-4 word reader archetype in English (e.g., 'Atmospheric Worldbuilder')",
              "summary_ru": "2-3 vivid sentences in Russian describing what draws this reader in, their pacing, what they dislike, and recurring themes",
              "summary_en": "2 vivid sentences in English",
              "favorite_themes": ["theme 1", "theme 2", "theme 3", "theme 4"],
              "blind_spots": ["1-2 genres or eras under-explored in their reading that they might love"]
            }
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("Library stats: ${dna.totalBooks} books (${dna.finishedCount} finished, ${dna.readingCount} reading, ${dna.totalRatedCount} rated, ${dna.quotesCount} quotes, EN level ${dna.cefrLabel}).")
            appendLine("Top genres: ${dna.topGenres.take(6).joinToString { "${it.first} (${it.second})" }}")
            appendLine("Top authors: ${dna.topAuthors.take(6).joinToString { "${it.first} (${it.second})" }}")
            if (ratingsPromptBlock.isNotBlank()) {
                appendLine()
                appendLine(ratingsPromptBlock)
                appendLine()
            }
            if (finishedTitles.isNotBlank()) appendLine("Finished books: $finishedTitles")
            if (readingTitles.isNotBlank()) appendLine("Currently reading: $readingTitles")
            if (sampleQuotes.isNotBlank()) appendLine("Saved quotes:\n$sampleQuotes")
            if (finishedTitles.isBlank() && sampleQuotes.isBlank() && ratingsPromptBlock.isBlank()) {
                appendLine("Representative books in library: $sampleCatalog")
            }
        }

        val rawRes = OpenAiCompatClient.chatCompletion(
            baseUrl = config.baseUrl,
            apiKey = config.apiKey,
            model = config.modelId,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = 0.45
        )

        rawRes.map { rawText ->
            val entity = parseTastePortraitJson(rawText, dna.totalBooks, config.modelId)
            collectionDao.upsertTasteProfile(entity)
            entity
        }
    }

    suspend fun saveRoadmapAsCollection(draft: CuratedRoadmapDraft): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val colId = collectionDao.upsertCollection(
            BookCollectionEntity(
                title = draft.title.trim().ifBlank { "Reading Collection" },
                description = draft.description.trim(),
                accentColorKey = draft.accentColorKey.ifBlank { "terracotta" },
                isOrderedRoadmap = true,
                isAiGenerated = draft.isAiGenerated,
                sourcePrompt = draft.sourcePrompt,
                createdAt = now,
                updatedAt = now
            )
        )
        val items = draft.steps.mapIndexed { idx, step ->
            BookCollectionItemEntity(
                collectionId = colId,
                bookId = step.book?.id,
                orderIndex = idx,
                stepTag = step.stepTag,
                rationale = step.rationale,
                missingTitle = if (step.book == null) step.missingTitle else "",
                missingAuthor = if (step.book == null) step.missingAuthor else "",
                addedAt = now
            )
        }
        if (items.isNotEmpty()) {
            collectionDao.upsertItems(items)
        }
        colId
    }

    companion object {

        fun buildRatingTasteProfile(
            allBooks: List<BookEntity>,
            externalRatings: List<ExternalBookRatingEntity>
        ): RatingTasteProfile {
            val signals = ArrayList<RatedBookSignal>()
            val seenKeys = HashSet<String>()

            for (b in allBooks) {
                if (b.userRating !in 1..5) continue
                val key = MetadataEnricher.canonicalExternalKey(b.title, b.authorNormalized)
                seenKeys.add(key)
                signals.add(
                    RatedBookSignal(
                        normalizedKey = key,
                        title = b.title,
                        author = b.authorNormalized,
                        genres = b.genres,
                        rating = b.userRating,
                        reviewNote = b.userReviewNote,
                        isExternal = false,
                        updatedAt = b.ratedAt
                    )
                )
            }
            for (ext in externalRatings) {
                if (ext.rating !in 1..5) continue
                val key = ext.normalizedKey.ifBlank { MetadataEnricher.canonicalExternalKey(ext.title, ext.author) }
                if (!seenKeys.add(key)) continue
                signals.add(
                    RatedBookSignal(
                        normalizedKey = key,
                        title = ext.title,
                        author = ext.author,
                        genres = ext.genres,
                        rating = ext.rating,
                        reviewNote = ext.reviewNote,
                        isExternal = true,
                        updatedAt = ext.updatedAt
                    )
                )
            }

            val loved = signals.filter { it.rating >= 4 }
                .sortedWith(compareByDescending<RatedBookSignal> { it.rating }.thenByDescending { it.updatedAt })
            val mixed = signals.filter { it.rating == 3 }
                .sortedByDescending { it.updatedAt }
            val disliked = signals.filter { it.rating <= 2 }
                .sortedWith(compareBy<RatedBookSignal> { it.rating }.thenByDescending { it.updatedAt })

            val authorAffinity = HashMap<String, Float>()
            val lovedGenres = HashSet<String>()
            val dislikedGenres = HashSet<String>()

            for (sig in signals) {
                val delta = when (sig.rating) {
                    5 -> 9f
                    4 -> 5f
                    3 -> 0.5f
                    2 -> -6f
                    else -> -10f
                }
                val surname = LibraryIntelligence.extractAuthorSurnameKey(sig.author)
                if (surname.length >= 3) {
                    authorAffinity[surname] = ((authorAffinity[surname] ?: 0f) + delta).coerceIn(-16f, 18f)
                }
                val gList = sig.genres.split(',').map { it.trim().lowercase(Locale.ROOT) }.filter { it.length >= 3 }
                if (sig.rating >= 4) lovedGenres.addAll(gList)
                else if (sig.rating <= 2) dislikedGenres.addAll(gList)
            }
            dislikedGenres.removeAll(lovedGenres)

            return RatingTasteProfile(
                loved = loved,
                mixed = mixed,
                disliked = disliked,
                authorAffinityBySurname = authorAffinity,
                lovedGenres = lovedGenres,
                dislikedGenres = dislikedGenres,
                alreadyRatedKeys = seenKeys
            )
        }

        fun computeLocalTasteDna(
            allBooks: List<BookEntity>,
            quotes: List<QuoteHighlightEntity>,
            vocabCardsCount: Int,
            estimatedVocabSize: Int,
            externalRatings: List<ExternalBookRatingEntity> = emptyList()
        ): LocalTasteDna {
            val finished = allBooks.filter { it.readingStatus == ReadingStatus.FINISHED }
            val reading = allBooks.filter { it.readingStatus == ReadingStatus.READING }
            val unread = allBooks.count { it.readingStatus == ReadingStatus.UNREAD || it.readingStatus == ReadingStatus.WANT_TO_READ }

            val langCounts = allBooks
                .groupBy { it.language.lowercase(Locale.ROOT).ifBlank { "other" } }
                .mapValues { it.value.size }

            val ratedLib = allBooks.filter { it.userRating in 1..5 }
            val ratedExt = externalRatings.filter { it.rating in 1..5 }
            val allRatings = ratedLib.map { it.userRating } + ratedExt.map { it.rating }
            val avgRating = if (allRatings.isNotEmpty()) allRatings.sum().toFloat() / allRatings.size.toFloat() else 0f
            val lovedCount = allRatings.count { it >= 4 }

            // Weight finished/reading books AND explicit star ratings (both library and online!)
            val genreWeights = HashMap<String, Int>()
            val authorWeights = HashMap<String, Int>()
            for (b in allBooks) {
                val baseW = when (b.readingStatus) {
                    ReadingStatus.FINISHED -> 4
                    ReadingStatus.READING -> 3
                    ReadingStatus.WANT_TO_READ -> 2
                    else -> 1
                }
                val ratingDelta = when (b.userRating) {
                    5 -> 7
                    4 -> 4
                    3 -> 0
                    2 -> -3
                    1 -> -5
                    else -> 0
                }
                val w = baseW + ratingDelta
                if (b.authorNormalized.isNotBlank() && !b.authorNormalized.equals("Unknown Author", true)) {
                    authorWeights[b.authorNormalized] = (authorWeights[b.authorNormalized] ?: 0) + w
                }
                b.genres.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { g ->
                    genreWeights[g] = (genreWeights[g] ?: 0) + w
                }
            }
            for (ext in ratedExt) {
                val extW = when (ext.rating) {
                    5 -> 8
                    4 -> 5
                    3 -> 1
                    2 -> -3
                    else -> -5
                }
                if (ext.author.isNotBlank() && !ext.author.equals("Unknown Author", true)) {
                    authorWeights[ext.author] = (authorWeights[ext.author] ?: 0) + extW
                }
                ext.genres.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { g ->
                    genreWeights[g] = (genreWeights[g] ?: 0) + extW
                }
            }

            val topRated = (
                ratedLib.map { Triple(it.title, it.authorNormalized, it.userRating) to it.ratedAt } +
                    ratedExt.map { Triple(it.title, it.author, it.rating) to it.updatedAt }
                )
                .filter { it.first.third >= 4 }
                .sortedWith(compareByDescending<Pair<Triple<String, String, Int>, Long>> { it.first.third }.thenByDescending { it.second })
                .map { it.first }
                .distinctBy { it.first.lowercase(Locale.ROOT) }
                .take(6)

            val mostQuoted = quotes
                .filter { it.bookTitle.isNotBlank() }
                .groupBy { it.bookTitle }
                .map { (title, list) -> title to list.size }
                .sortedByDescending { it.second }
                .take(4)

            val cefr = when {
                estimatedVocabSize >= 8500 -> "C1"
                estimatedVocabSize >= 5500 -> "B2+"
                estimatedVocabSize >= 3500 -> "B2"
                estimatedVocabSize >= 2000 -> "B1"
                else -> "A2-B1"
            }

            return LocalTasteDna(
                totalBooks = allBooks.size,
                finishedCount = finished.size,
                readingCount = reading.size,
                unreadCount = unread,
                quotesCount = quotes.size,
                vocabCardsCount = vocabCardsCount,
                estimatedVocabSize = estimatedVocabSize,
                cefrLabel = cefr,
                languageCounts = langCounts,
                topGenres = genreWeights.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(6).map { it.key to it.value },
                topAuthors = authorWeights.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(6).map { it.key to it.value },
                mostQuotedBooks = mostQuoted,
                ratedLibraryCount = ratedLib.size,
                ratedExternalCount = ratedExt.size,
                averageRating = avgRating,
                lovedBooksCount = lovedCount,
                topRatedBooks = topRated
            )
        }

        /**
         * Scale-aware candidate pool selector: handles 10..5,000+ books cleanly.
         * Keeps 100% of library when small, or selects the top high-signal diverse books
         * matched to query keywords, template heuristics, i+1 profile, star ratings, and Taste DNA.
         */
        fun selectCandidatePool(
            books: List<BookEntity>,
            compassScores: Map<Long, BookCompassScore>,
            template: CuratorTemplate?,
            query: String,
            tasteDna: LocalTasteDna,
            ratingProfile: RatingTasteProfile? = null,
            maxCandidates: Int = 185
        ): List<BookEntity> {
            if (books.size <= maxCandidates) return books

            val queryTokens = query.lowercase(Locale.ROOT)
                .split(Regex("[^\\p{L}\\p{N}]+"))
                .filter { it.length >= 3 }
                .toSet()
            val templateKeywords = template?.preferredKeywords.orEmpty()
            val favoriteGenres = tasteDna.topGenres.take(4).map { it.first.lowercase(Locale.ROOT) }.toSet()
            val favoriteAuthors = tasteDna.topAuthors.take(5).map { it.first.lowercase(Locale.ROOT) }.toSet()

            val scored = books.map { b ->
                var score = 0.0
                val haystack = "${b.title} ${b.authorNormalized} ${b.seriesName.orEmpty()} ${b.genres} ${b.annotation.take(240)}".lowercase(Locale.ROOT)

                for (tok in queryTokens) {
                    if (haystack.contains(tok)) score += 6.0
                }
                for (kw in templateKeywords) {
                    if (haystack.contains(kw)) score += 4.5
                }

                // Explicit star-rating affinity from BOTH device library AND online rated books!
                if (ratingProfile != null) {
                    val surname = LibraryIntelligence.extractAuthorSurnameKey(b.authorNormalized)
                    val affinity = ratingProfile.authorAffinityBySurname[surname] ?: 0f
                    if (affinity != 0f) score += affinity * 0.75
                    if (ratingProfile.lovedGenres.any { haystack.contains(it) }) score += 3.5
                    if (ratingProfile.dislikedGenres.any { haystack.contains(it) }) score -= 2.5
                    if (b.userRating in 1..2) score -= 9.0
                }

                when (template) {
                    CuratorTemplate.ENGLISH_ESCALATOR -> {
                        if (b.language.equals("en", true)) score += 12.0 else score -= 10.0
                        compassScores[b.id]?.let { score += 5.0 }
                    }
                    CuratorTemplate.WEEKEND_READS -> {
                        if (b.fileSize in 25_000L..420_000L) score += 10.0
                        else if (b.fileSize > 1_200_000L) score -= 4.0
                    }
                    CuratorTemplate.HIDDEN_GEMS -> {
                        if (b.readingStatus == ReadingStatus.UNREAD) score += 6.0
                        if (b.annotation.length >= 60) score += 2.0
                    }
                    CuratorTemplate.TASTE_DNA_MATCH -> {
                        if (b.readingStatus == ReadingStatus.UNREAD) score += 5.0
                        if (b.authorNormalized.lowercase(Locale.ROOT) in favoriteAuthors) score += 7.0
                        if (favoriteGenres.any { haystack.contains(it) }) score += 5.0
                    }
                    else -> {
                        if (b.readingStatus == ReadingStatus.UNREAD || b.readingStatus == ReadingStatus.WANT_TO_READ) score += 2.5
                    }
                }
                // Prefer first volume of a series as entry points
                if (b.seriesIndex == 1f) score += 1.5
                b to score
            }.sortedByDescending { it.second }

            // Enforce author diversity so one prolific author doesn't monopolize all 185 slots
            val selected = mutableListOf<BookEntity>()
            val authorCounts = HashMap<String, Int>()
            for ((book, _) in scored) {
                if (selected.size >= maxCandidates) break
                val ak = book.authorNormalized.lowercase(Locale.ROOT)
                val cnt = authorCounts[ak] ?: 0
                if (cnt < 4) {
                    selected.add(book)
                    authorCounts[ak] = cnt + 1
                }
            }
            return selected
        }

        fun buildOfflineRoadmapFallback(
            candidates: List<BookEntity>,
            compassScores: Map<Long, BookCompassScore>,
            template: CuratorTemplate?,
            prompt: String,
            ratingProfile: RatingTasteProfile? = null
        ): CuratedRoadmapDraft {
            val ordered = when (template) {
                CuratorTemplate.ENGLISH_ESCALATOR -> candidates
                    .filter { it.language.equals("en", true) }
                    .ifEmpty { candidates }
                    .sortedByDescending { compassScores[it.id]?.knownCoveragePercent ?: 75f }
                CuratorTemplate.WEEKEND_READS -> candidates.sortedBy { it.fileSize }
                else -> candidates.sortedWith(
                    compareBy<BookEntity> { it.readingStatus == ReadingStatus.FINISHED || it.userRating in 1..2 }
                        .thenByDescending { b ->
                            val s = LibraryIntelligence.extractAuthorSurnameKey(b.authorNormalized)
                            ratingProfile?.authorAffinityBySurname?.get(s) ?: 0f
                        }
                        .thenBy { it.fileSize }
                )
            }.take(6)

            val tags = listOf("Entry", "Core", "Core", "Deep", "Deep", "Masterpiece")
            val steps = ordered.mapIndexed { idx, b ->
                val comp = compassScores[b.id]
                val s = LibraryIntelligence.extractAuthorSurnameKey(b.authorNormalized)
                val affinity = ratingProfile?.authorAffinityBySurname?.get(s) ?: 0f
                val hint = when {
                    comp != null -> "${comp.cefrBand} · ${comp.knownCoveragePercent.roundToInt()}% familiar vocabulary."
                    affinity >= 5f -> "Aligned with your top-rated favorites (${b.language.uppercase()})."
                    else -> "Selected locally from your library (${b.language.uppercase()})."
                }
                CuratedStepDraft(
                    book = b,
                    stepTag = tags.getOrElse(idx) { "Core" },
                    rationale = hint
                )
            }
            return CuratedRoadmapDraft(
                title = template?.title ?: "Local Reading Roadmap",
                description = "Built offline from your library (connect an AI API key in Settings for deep semantic roadmaps & custom topics).",
                accentColorKey = template?.accentColorKey ?: "terracotta",
                sourcePrompt = prompt,
                isAiGenerated = false,
                steps = steps
            )
        }

        fun parseRoadmapJson(
            rawText: String,
            booksById: Map<Long, BookEntity>,
            allBooks: List<BookEntity>,
            fallbackTitle: String,
            fallbackColor: String,
            sourcePrompt: String,
            includeMissing: Boolean,
            alreadyRatedExternalKeys: Set<String> = emptySet()
        ): CuratedRoadmapDraft {
            val jsonStr = EnglishAiCoach.extractJsonObject(rawText)
            if (jsonStr != null) {
                try {
                    val obj = JSONObject(jsonStr)
                    val title = obj.optString("title").trim().ifBlank { fallbackTitle }
                    val desc = obj.optString("description").trim()
                    val color = obj.optString("accent_color").trim()
                        .takeIf { it in setOf("terracotta", "sage", "cobalt", "plum", "amber", "slate") }
                        ?: fallbackColor

                    val steps = mutableListOf<CuratedStepDraft>()
                    val usedIds = HashSet<Long>()
                    val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
                    for (i in 0 until stepsArr.length()) {
                        val s = stepsArr.optJSONObject(i) ?: continue
                        val id = s.optLong("book_id", -1L)
                        val book = booksById[id]
                            ?: s.optString("title").trim().takeIf { it.isNotEmpty() }?.let { t ->
                                allBooks.firstOrNull { it.title.equals(t, ignoreCase = true) }
                            }
                        val tag = s.optString("step_tag").trim().ifBlank { "Core" }
                        val rationale = s.optString("rationale").trim()
                        if (book != null && usedIds.add(book.id)) {
                            steps.add(CuratedStepDraft(book = book, stepTag = tag, rationale = rationale))
                        }
                    }

                    if (includeMissing) {
                        val missArr = obj.optJSONArray("missing_recommendations") ?: JSONArray()
                        for (i in 0 until minOf(missArr.length(), 4)) {
                            val m = missArr.optJSONObject(i) ?: continue
                            val mTitle = m.optString("title").trim()
                            val mAuthor = m.optString("author").trim()
                            if (mTitle.isNotBlank()) {
                                val extKey = MetadataEnricher.canonicalExternalKey(mTitle, mAuthor)
                                if (extKey in alreadyRatedExternalKeys) continue
                                // Check if user actually owns it by title!
                                val owned = allBooks.firstOrNull { it.title.equals(mTitle, ignoreCase = true) }
                                if (owned != null && usedIds.add(owned.id)) {
                                    steps.add(
                                        CuratedStepDraft(
                                            book = owned,
                                            stepTag = m.optString("step_tag").trim().ifBlank { "Bonus" },
                                            rationale = m.optString("rationale").trim()
                                        )
                                    )
                                } else {
                                    steps.add(
                                        CuratedStepDraft(
                                            book = null,
                                            stepTag = m.optString("step_tag").trim().ifBlank { "Missing Classic" },
                                            rationale = m.optString("rationale").trim(),
                                            missingTitle = mTitle,
                                            missingAuthor = mAuthor
                                        )
                                    )
                                }
                            }
                        }
                    }

                    if (steps.isNotEmpty()) {
                        return CuratedRoadmapDraft(
                            title = title,
                            description = desc,
                            accentColorKey = color,
                            sourcePrompt = sourcePrompt,
                            isAiGenerated = true,
                            steps = steps
                        )
                    }
                } catch (_: Throwable) {
                }
            }

            return buildOfflineRoadmapFallback(
                candidates = allBooks.take(6),
                compassScores = emptyMap(),
                template = null,
                prompt = sourcePrompt
            )
        }

        private fun parseTastePortraitJson(
            rawText: String,
            bookCount: Int,
            modelId: String
        ): LibraryTasteProfileEntity {
            val jsonStr = EnglishAiCoach.extractJsonObject(rawText)
            if (jsonStr != null) {
                try {
                    val obj = JSONObject(jsonStr)
                    val themes = obj.optJSONArray("favorite_themes")?.toString() ?: "[]"
                    val blind = obj.optJSONArray("blind_spots")?.toString() ?: "[]"
                    return LibraryTasteProfileEntity(
                        id = 1,
                        archetype = obj.optString("archetype").trim().ifBlank { "Curious Explorer" },
                        summaryRu = obj.optString("summary_ru").trim(),
                        summaryEn = obj.optString("summary_en").trim(),
                        favoriteThemesJson = themes,
                        blindSpotsJson = blind,
                        bookCountSnapshot = bookCount,
                        modelId = modelId,
                        updatedAt = System.currentTimeMillis()
                    )
                } catch (_: Throwable) {
                }
            }
            return LibraryTasteProfileEntity(
                id = 1,
                archetype = "Literary Explorer",
                summaryRu = rawText.trim().take(420),
                summaryEn = "",
                bookCountSnapshot = bookCount,
                modelId = modelId,
                updatedAt = System.currentTimeMillis()
            )
        }
    }
}
