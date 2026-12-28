package com.bookphone.app

import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.db.ExternalBookRatingEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.smartlib.ConciergeScope
import com.bookphone.app.data.smartlib.CuratorTemplate
import com.bookphone.app.data.smartlib.LibraryCuratorEngine
import com.bookphone.app.data.smartlib.LibraryIntelligence
import com.bookphone.app.data.smartlib.MetadataEnricher
import com.bookphone.app.ui.library.BookSortOption
import com.bookphone.app.ui.library.LibraryViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPhoneV32Test {

    private fun sampleBook(
        id: Long,
        title: String,
        author: String,
        genres: String = "",
        status: String = ReadingStatus.UNREAD,
        rating: Int = 0,
        note: String = "",
        ratedAt: Long = 0L
    ): BookEntity = BookEntity(
        id = id,
        filePath = "/books/$id.epub",
        fileName = "$id.epub",
        format = BookFormat.EPUB,
        title = title,
        authorRaw = author,
        authorNormalized = author,
        authorSortKey = author,
        language = "en",
        genres = genres,
        readingStatus = status,
        userRating = rating,
        userReviewNote = note,
        ratedAt = ratedAt
    )

    @Test
    fun canonicalExternalKey_normalizesTitlesAndSurnames() {
        val k1 = MetadataEnricher.canonicalExternalKey("Dune", "Frank Herbert")
        val k2 = MetadataEnricher.canonicalExternalKey("Dune!", "F. Herbert")
        assertEquals(k1, k2)
        assertTrue(k1.contains("dune"))
    }

    @Test
    fun parseOnlineSearchJson_openLibraryAndFantLab() {
        val olJson = """
            {
              "docs": [
                {
                  "title": "Project Hail Mary",
                  "author_name": ["Andy Weir"],
                  "first_publish_year": 2021,
                  "cover_i": 10847683,
                  "subject": ["Dune (Imaginary place)", "Protected DAISY", "Science Fiction", "Space", "Survival"],
                  "language": ["eng"]
                }
              ]
            }
        """.trimIndent()
        val olList = MetadataEnricher.parseOpenLibrarySearchJson(olJson)
        assertEquals(1, olList.size)
        assertEquals("Project Hail Mary", olList[0].title)
        assertEquals("Andy Weir", olList[0].author)
        assertEquals(2021, olList[0].year)
        assertEquals("en", olList[0].language)
        assertTrue(olList[0].coverUrl.contains("10847683"))
        assertFalse(olList[0].genres.contains("Imaginary place"))
        assertFalse(olList[0].genres.contains("DAISY"))
        assertTrue(olList[0].genres.contains("Science Fiction"))

        val flJson = """
            {
              "matches": [
                {
                  "rusname": "Пикник на обочине",
                  "fullname": "Аркадий и Борис Стругацкие",
                  "year": 1972,
                  "work_type_name": "повесть"
                },
                {
                  "rusname": "Сборник фантастики",
                  "fullname": "Разные авторы",
                  "year": 1990,
                  "work_type_name": "антология"
                }
              ]
            }
        """.trimIndent()
        val flList = MetadataEnricher.parseFantLabSearchJson(flJson)
        assertEquals(1, flList.size)
        assertEquals("Пикник на обочине", flList[0].title)
        assertEquals("ru", flList[0].language)
        assertEquals("FantLab", flList[0].source)
    }

    @Test
    fun ratingTasteProfile_combinesLibraryAndOnlineRatingsForAiPrompt() {
        val books = listOf(
            sampleBook(1, "Dune", "Frank Herbert", "Sci-Fi, Politics", ReadingStatus.FINISHED, rating = 5, note = "Masterful worldbuilding", ratedAt = 100L),
            sampleBook(2, "Boring Manual", "John Dull", "Self-Help", ReadingStatus.FINISHED, rating = 1, note = "Way too repetitive", ratedAt = 90L)
        )
        val external = listOf(
            ExternalBookRatingEntity(
                id = 1,
                normalizedKey = MetadataEnricher.canonicalExternalKey("Project Hail Mary", "Andy Weir"),
                title = "Project Hail Mary",
                author = "Andy Weir",
                year = 2021,
                genres = "Hard Sci-Fi, Space",
                rating = 5,
                reviewNote = "Funny science problem-solving",
                source = "OpenLibrary",
                updatedAt = 200L
            )
        )

        val profile = LibraryCuratorEngine.buildRatingTasteProfile(books, external)
        assertEquals(2, profile.loved.size)
        assertEquals(1, profile.disliked.size)
        assertTrue(profile.lovedGenres.contains("hard sci-fi"))
        assertTrue((profile.authorAffinityBySurname[LibraryIntelligence.extractAuthorSurnameKey("Andy Weir")] ?: 0f) > 5f)
        assertTrue((profile.authorAffinityBySurname[LibraryIntelligence.extractAuthorSurnameKey("John Dull")] ?: 0f) < -5f)

        val prompt = profile.formatPromptBlock()
        assertTrue(prompt.contains("Project Hail Mary"))
        assertTrue(prompt.contains("[External/Online]"))
        assertTrue(prompt.contains("Funny science problem-solving"))
        assertTrue(prompt.contains("Boring Manual"))
        assertTrue(prompt.contains("Way too repetitive"))

        val dna = LibraryCuratorEngine.computeLocalTasteDna(books, emptyList(), 10, 4000, external)
        assertEquals(2, dna.ratedLibraryCount)
        assertEquals(1, dna.ratedExternalCount)
        assertEquals(3, dna.totalRatedCount)
        assertEquals(2, dna.lovedBooksCount)
        assertTrue(dna.topAuthors.any { it.first == "Andy Weir" })
    }

    @Test
    fun candidatePoolAndVibeScoring_honorOnlineAuthorRatings() {
        val filler = (1..210).map { i ->
            sampleBook(i.toLong(), "Filler Novel $i", "Generic Author $i", "Drama")
        }
        val unreadByLovedOnlineAuthor = sampleBook(
            300,
            "Artemis",
            "Andy Weir",
            "Sci-Fi, Space",
            ReadingStatus.UNREAD
        )
        val unreadByDislikedAuthor = sampleBook(
            301,
            "Another Dull Book",
            "John Dull",
            "Drama",
            ReadingStatus.UNREAD
        )
        val all = filler + unreadByLovedOnlineAuthor + unreadByDislikedAuthor
        val external = listOf(
            ExternalBookRatingEntity(
                normalizedKey = MetadataEnricher.canonicalExternalKey("Project Hail Mary", "Andy Weir"),
                title = "Project Hail Mary",
                author = "Andy Weir",
                genres = "Sci-Fi, Space",
                rating = 5
            ),
            ExternalBookRatingEntity(
                normalizedKey = MetadataEnricher.canonicalExternalKey("Dull First Book", "John Dull"),
                title = "Dull First Book",
                author = "John Dull",
                genres = "Drama",
                rating = 1
            )
        )

        val ratingProfile = LibraryCuratorEngine.buildRatingTasteProfile(all, external)
        val dna = LibraryCuratorEngine.computeLocalTasteDna(all, emptyList(), 0, 3500, external)
        val pool = LibraryCuratorEngine.selectCandidatePool(
            books = all,
            compassScores = emptyMap(),
            template = CuratorTemplate.TASTE_DNA_MATCH,
            query = "recommend something I will love",
            tasteDna = dna,
            ratingProfile = ratingProfile,
            maxCandidates = 40
        )
        assertTrue(pool.any { it.id == 300L })
        assertFalse(pool.take(5).any { it.id == 301L })

        val vibePicks = LibraryIntelligence.scoreBooksForVibe(
            books = listOf(unreadByDislikedAuthor, unreadByLovedOnlineAuthor),
            scope = ConciergeScope.UNREAD,
            externalRatings = external
        )
        assertEquals(300L, vibePicks.first().book.id)
        assertTrue(vibePicks.first().reason.contains("Loved author"))
    }

    @Test
    fun parseRoadmapJson_skipsAlreadyRatedExternalBooksInMissingRecommendations() {
        val books = listOf(sampleBook(1, "Dune", "Frank Herbert"))
        val alreadyRatedKey = MetadataEnricher.canonicalExternalKey("Project Hail Mary", "Andy Weir")
        val rawJson = """
            {
              "title": "Sci-Fi Track",
              "description": "Great sci-fi path",
              "accent_color": "cobalt",
              "steps": [
                {"book_id": 1, "step_tag": "Core", "rationale": "Classic foundation"}
              ],
              "missing_recommendations": [
                {"title": "Project Hail Mary", "author": "Andy Weir", "step_tag": "Missing Classic", "rationale": "Fun science"},
                {"title": "Hyperion", "author": "Dan Simmons", "step_tag": "Missing Classic", "rationale": "Literary sci-fi"}
              ]
            }
        """.trimIndent()

        val draft = LibraryCuratorEngine.parseRoadmapJson(
            rawText = rawJson,
            booksById = books.associateBy { it.id },
            allBooks = books,
            fallbackTitle = "Fallback",
            fallbackColor = "cobalt",
            sourcePrompt = "sci-fi",
            includeMissing = true,
            alreadyRatedExternalKeys = setOf(alreadyRatedKey)
        )
        assertEquals(2, draft.steps.size)
        assertFalse(draft.steps.any { it.missingTitle.equals("Project Hail Mary", ignoreCase = true) })
        assertTrue(draft.steps.any { it.missingTitle.equals("Hyperion", ignoreCase = true) })
    }

    @Test
    fun sortBookList_byRating_ordersDescendingHighestFirst() {
        val books = listOf(
            sampleBook(1, "Unrated A", "Author A", rating = 0),
            sampleBook(2, "Three Star", "Author B", rating = 3, ratedAt = 10L),
            sampleBook(3, "Five Star", "Author C", rating = 5, ratedAt = 20L),
            sampleBook(4, "One Star", "Author D", rating = 1, ratedAt = 5L)
        )
        val sortedDesc = LibraryViewModel.sortBookList(books, BookSortOption.RATING, asc = false)
        assertEquals(listOf(3L, 2L, 4L, 1L), sortedDesc.map { it.id })
    }
}
