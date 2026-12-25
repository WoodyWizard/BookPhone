package com.bookphone.app

import com.bookphone.app.data.companion.BookAnalysisManager
import com.bookphone.app.data.companion.CharacterSemanticPalette
import com.bookphone.app.data.companion.LoreEdge
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.LoreEntity
import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.parser.SmartChapterSplitter
import com.bookphone.app.data.smartlib.CuratorTemplate
import com.bookphone.app.data.smartlib.LibraryCuratorEngine
import com.bookphone.app.data.translate.WordLookupTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPhoneV30Test {

    @Test
    fun wordLookupTierMatchesSixTierRpgLadder() {
        assertEquals(WordLookupTier.COMMON, WordLookupTier.fromLookupCount(0))
        assertEquals(WordLookupTier.COMMON, WordLookupTier.fromLookupCount(1))
        assertEquals(WordLookupTier.UNCOMMON, WordLookupTier.fromLookupCount(2))
        assertEquals(WordLookupTier.UNCOMMON, WordLookupTier.fromLookupCount(3))
        assertEquals(WordLookupTier.RARE, WordLookupTier.fromLookupCount(4))
        assertEquals(WordLookupTier.RARE, WordLookupTier.fromLookupCount(6))
        assertEquals(WordLookupTier.EPIC, WordLookupTier.fromLookupCount(7))
        assertEquals(WordLookupTier.EPIC, WordLookupTier.fromLookupCount(11))
        assertEquals(WordLookupTier.LEGENDARY, WordLookupTier.fromLookupCount(12))
        assertEquals(WordLookupTier.LEGENDARY, WordLookupTier.fromLookupCount(24))
        assertEquals(WordLookupTier.MYTHIC, WordLookupTier.fromLookupCount(25))
        assertEquals(WordLookupTier.MYTHIC, WordLookupTier.fromLookupCount(50))
    }

    @Test
    fun smartChapterSplitterSplitsFlatMarkedBookAndLeavesMultiChapterBooksUntouched() {
        val filler = "A quiet lantern burned along the harbor stone while mist gathered across the docks. ".repeat(14)
        val flatBlocks = mutableListOf<DocBlock>()
        for (ch in 1..4) {
            flatBlocks += DocBlock.Paragraph("Chapter $ch: Harbor Watch")
            repeat(10) {
                flatBlocks += DocBlock.Paragraph(filler)
            }
        }
        val flatDoc = BookDocument(
            title = "Flat Novel",
            author = "Test Author",
            language = "en",
            chapters = listOf(BookChapter(0, "Full Text", flatBlocks))
        )
        val split = SmartChapterSplitter.normalizeIfNeeded(flatDoc)
        assertEquals(4, split.chapters.size)
        assertEquals("Chapter 1: Harbor Watch", split.chapters[0].title)
        assertEquals("Chapter 4: Harbor Watch", split.chapters[3].title)
        assertTrue(split.chapters[0].blocks.first() is DocBlock.Heading)

        // Markerless giant text falls back to balanced Section N slices
        val markerlessBlocks = List(40) { idx ->
            DocBlock.Paragraph("Paragraph $idx. " + filler)
        }
        val markerlessDoc = flatDoc.copy(
            chapters = listOf(BookChapter(0, "Monolith", markerlessBlocks))
        )
        val fallbackSplit = SmartChapterSplitter.normalizeIfNeeded(markerlessDoc)
        assertTrue("Expected >= 2 fallback sections, got ${fallbackSplit.chapters.size}", fallbackSplit.chapters.size >= 2)
        assertEquals("Section 1", fallbackSplit.chapters.first().title)

        // Already multi-chapter book passes through untouched
        val alreadyMulti = flatDoc.copy(
            chapters = List(5) { idx ->
                BookChapter(idx, "Existing $idx", listOf(DocBlock.Paragraph(filler)))
            }
        )
        val untouched = SmartChapterSplitter.normalizeIfNeeded(alreadyMulti)
        assertEquals(5, untouched.chapters.size)
        assertEquals("Existing 2", untouched.chapters[2].title)
    }

    @Test
    fun zeroSpoilerSnapshotResolutionHidesFutureTraitsAndRelationships() {
        var snaps = "[]"
        snaps = BookAnalysisManager.appendChapterSnapshot(
            existingJson = snaps,
            chapterIndex = 1,
            blurbRu = "Штурман маяка и давний друг Клары.",
            blurbEn = "Lighthouse navigator and Clara's trusted friend.",
            status = "Active",
            edges = listOf(LoreEdge("Clara", "ally"))
        )
        snaps = BookAnalysisManager.appendChapterSnapshot(
            existingJson = snaps,
            chapterIndex = 9,
            blurbRu = "Тайный агент Синдиката, предавший Клару в бухте.",
            blurbEn = "Secret Syndicate agent who betrayed Clara at the bay.",
            status = "Traitor",
            edges = listOf(LoreEdge("Clara", "betrayed"), LoreEdge("Syndicate", "agent"))
        )

        val entity = LoreEntity(
            id = 7L,
            bookId = 1L,
            canonicalName = "Rowan",
            aliasesJson = "[\"Captain Rowan\"]",
            category = "CHARACTER",
            blurbRu = "Тайный агент Синдиката, предавший Клару в бухте.",
            blurbEn = "Secret Syndicate agent who betrayed Clara at the bay.",
            firstChapter = 1,
            upToChapter = 9,
            colorSlot = 2,
            faction = "Harbor Watch",
            roleTag = "Navigator",
            statusTag = "Traitor",
            edgesJson = "[{\"target\":\"Clara\",\"relation\":\"betrayed\"}]",
            chapterSnapshotsJson = snaps
        )

        // Reading at Chapter 3: MUST NOT leak Chapter 9 betrayal or Syndicate edge!
        val atCh3 = CharacterSemanticPalette.resolveAtChapter(entity, maxChapter = 3)
        assertEquals("Active", atCh3.statusTag)
        assertTrue(atCh3.blurbEn.contains("trusted friend"))
        assertFalse(atCh3.blurbEn.contains("Syndicate"))
        assertEquals(1, atCh3.edges.size)
        assertEquals("ally", atCh3.edges.first().relation)

        // Reading at Chapter 10: Chapter 9 facts are now legitimately unlocked!
        val atCh10 = CharacterSemanticPalette.resolveAtChapter(entity, maxChapter = 10)
        assertEquals("Traitor", atCh10.statusTag)
        assertTrue(atCh10.blurbEn.contains("Syndicate"))
        assertEquals(2, atCh10.edges.size)
        assertTrue(atCh10.edges.any { it.target == "Clara" && it.relation == "betrayed" })
    }

    @Test
    fun characterHighlightMapRespectsSpoilerCeilingAndStopsCommonWords() {
        val clara = LoreEntity(
            bookId = 1L,
            canonicalName = "Clara",
            aliasesJson = "[\"Lady Clara\"]",
            category = "CHARACTER",
            firstChapter = 0,
            upToChapter = 2,
            colorSlot = 0
        )
        val ellis = LoreEntity(
            bookId = 1L,
            canonicalName = "Harbor Master Ellis",
            category = "CHARACTER",
            firstChapter = 0,
            upToChapter = 2,
            colorSlot = -1
        )
        val futureVillain = LoreEntity(
            bookId = 1L,
            canonicalName = "Vesper",
            category = "CHARACTER",
            firstChapter = 8,
            upToChapter = 10,
            colorSlot = 3
        )
        val mapAtCh2 = CharacterSemanticPalette.buildCharacterHighlightMap(
            entities = listOf(clara, ellis, futureVillain),
            maxChapter = 2,
            isDark = false
        )
        assertNotNull(mapAtCh2["clara"])
        assertNotNull(mapAtCh2["ellis"])
        assertNull("Stopword 'lady' must not be colored", mapAtCh2["lady"])
        assertNull("Common noun 'harbor' must not be colored", mapAtCh2["harbor"])
        assertNull("Common noun 'master' must not be colored", mapAtCh2["master"])
        assertNull("Future character from Ch. 8 must not appear at Ch. 2", mapAtCh2["vesper"])
    }

    @Test
    fun libraryCuratorScalePoolTasteDnaAndRoadmapJsonParsing() {
        val books = (1..260).map { i ->
            val authorIdx = if (i <= 20) 1 else (i % 65) + 2
            val isPhil = i % 10 == 0
            BookEntity(
                id = i.toLong(),
                filePath = "/books/book_$i.epub",
                fileName = "book_$i.epub",
                format = "EPUB",
                fileSize = 180_000L + i * 2000L,
                title = if (isPhil) "Philosophy Treatise $i" else "Chronicle $i",
                authorRaw = "Author $authorIdx",
                authorNormalized = "Author $authorIdx",
                authorSortKey = "author $authorIdx",
                language = if (i % 2 == 0) "en" else "ru",
                genres = if (isPhil) "Philosophy, Essays" else "Sci-Fi, Adventure",
                readingStatus = when {
                    i <= 4 -> ReadingStatus.FINISHED
                    i == 5 -> ReadingStatus.READING
                    else -> ReadingStatus.UNREAD
                }
            )
        }

        val quotes = listOf(
            QuoteHighlightEntity(bookId = 1L, bookTitle = "Chronicle 1", bookAuthor = "Author 1", quoteText = "Sample quote 1"),
            QuoteHighlightEntity(bookId = 1L, bookTitle = "Chronicle 1", bookAuthor = "Author 1", quoteText = "Sample quote 2")
        )
        val dna = LibraryCuratorEngine.computeLocalTasteDna(books, quotes, vocabCardsCount = 42, estimatedVocabSize = 5800)
        assertEquals(260, dna.totalBooks)
        assertEquals(4, dna.finishedCount)
        assertEquals("B2+", dna.cefrLabel)
        assertEquals("Chronicle 1", dna.mostQuotedBooks.first().first)

        // Scale-aware candidate pool caps at 185 and limits prolific Author 1 to <= 4 books
        val pool = LibraryCuratorEngine.selectCandidatePool(
            books = books,
            compassScores = emptyMap(),
            template = CuratorTemplate.PHILOSOPHY_LADDER,
            query = "philosophy stoicism essays",
            tasteDna = dna,
            maxCandidates = 185
        )
        assertEquals(185, pool.size)
        val author1Count = pool.count { it.authorNormalized == "Author 1" }
        assertTrue("Expected author diversity cap <= 4, got $author1Count", author1Count <= 4)

        // Roadmap JSON parsing resolves owned book_ids AND preserves optional missing classics
        val jsonResponse = """
            {
              "title": "Stoic & Modern Philosophy Ladder",
              "description": "From crisp essays to deep systems.",
              "accent_color": "plum",
              "steps": [
                {"book_id": 10, "step_tag": "Entry", "rationale": "Gentle start into philosophy."},
                {"book_id": 20, "step_tag": "Core", "rationale": "Deepens ethical reasoning."}
              ],
              "missing_recommendations": [
                {"title": "Meditations", "author": "Marcus Aurelius", "step_tag": "Missing Classic", "rationale": "Essential Stoic companion."}
              ]
            }
        """.trimIndent()
        val draft = LibraryCuratorEngine.parseRoadmapJson(
            rawText = jsonResponse,
            booksById = books.associateBy { it.id },
            allBooks = books,
            fallbackTitle = "Fallback",
            fallbackColor = "terracotta",
            sourcePrompt = "philosophy",
            includeMissing = true
        )
        assertTrue(draft.isAiGenerated)
        assertEquals("Stoic & Modern Philosophy Ladder", draft.title)
        assertEquals(3, draft.steps.size)
        assertEquals(10L, draft.steps[0].book?.id)
        assertEquals(20L, draft.steps[1].book?.id)
        assertTrue(draft.steps[2].isMissingFromLibrary)
        assertEquals("Meditations", draft.steps[2].missingTitle)
    }
}
