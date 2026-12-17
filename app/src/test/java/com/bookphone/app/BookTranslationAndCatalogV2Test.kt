package com.bookphone.app

import com.bookphone.app.data.booktranslate.EpubWriter
import com.bookphone.app.data.booktranslate.OpenAiCompatClient
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.parser.EpubParser
import com.bookphone.app.ui.library.BookSortOption
import com.bookphone.app.ui.library.LibraryLanguageFilter
import com.bookphone.app.ui.library.LibraryViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BookTranslationAndCatalogV2Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun epubWriterRoundTripPreservesSeriesCoverAndChapters() {
        val fakeCover = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
        val doc = BookDocument(
            title = "Road Through the Mist",
            author = "Анна Соколова",
            language = "en",
            chapters = listOf(
                BookChapter(
                    index = 0,
                    title = "Chapter 1. The Old Map",
                    blocks = listOf(
                        DocBlock.Heading("Chapter 1. The Old Map", 1),
                        DocBlock.Paragraph("The wind quieted before dawn & silver mist rose over the trail."),
                        DocBlock.Quote("Never trust an unmarked pass.", attribution = "Old Proverb")
                    )
                ),
                BookChapter(
                    index = 1,
                    title = "Chapter 2. High Ridge",
                    blocks = listOf(
                        DocBlock.Paragraph("By noon the sky cleared over distant peaks.")
                    )
                )
            )
        )

        val outFile = File(tempFolder.root, "translated_test.epub")
        EpubWriter.writeEpub(
            outputFile = outFile,
            document = doc,
            seriesName = "Хроники перевала",
            seriesIndex = 1f,
            annotation = "AI translation test",
            coverBytes = fakeCover,
            coverMimeType = "image/png"
        )

        val meta = EpubParser.parseMetadata(outFile)
        assertEquals("Road Through the Mist", meta.title)
        assertEquals("Хроники перевала", meta.seriesName)
        assertEquals(1f, meta.seriesIndex)
        assertEquals("en", meta.language)
        assertNotNull(meta.coverBytes)
        assertEquals(fakeCover.size, meta.coverBytes!!.size)

        val reparsed = EpubParser.parseDocument(outFile)
        assertEquals(2, reparsed.chapters.size)
        assertEquals("Chapter 1. The Old Map", reparsed.chapters[0].title)
        val firstPara = reparsed.chapters[0].blocks.filterIsInstance<DocBlock.Paragraph>().first()
        assertTrue(firstPara.text.contains("dawn & silver mist"))
    }

    @Test
    fun baseUrlNormalizationStripsTrailingEndpoint() {
        assertEquals(
            "https://opencode.ai/zen/go/v1",
            OpenAiCompatClient.normalizeBaseUrl("https://opencode.ai/zen/go/v1/")
        )
        assertEquals(
            "https://opencode.ai/zen/go/v1",
            OpenAiCompatClient.normalizeBaseUrl("https://opencode.ai/zen/go/v1/chat/completions")
        )
    }

    @Test
    fun librarySortingAndLanguageMatchingWorkCorrectly() {
        val books = listOf(
            BookEntity(
                id = 1, filePath = "/a.fb2", fileName = "a.fb2", format = BookFormat.FB2,
                title = "Beta Book", authorRaw = "B", authorNormalized = "B", authorSortKey = "b",
                language = "ru", progressPercent = 0.2f, addedAt = 100L
            ),
            BookEntity(
                id = 2, filePath = "/b.epub", fileName = "b.epub", format = BookFormat.EPUB,
                title = "Alpha Book", authorRaw = "A", authorNormalized = "A", authorSortKey = "a",
                language = "en", progressPercent = 0.8f, addedAt = 300L
            ),
            BookEntity(
                id = 3, filePath = "/c.pdf", fileName = "c.pdf", format = BookFormat.PDF,
                title = "Gamma Book", authorRaw = "C", authorNormalized = "C", authorSortKey = "c",
                language = "ru", progressPercent = 0.5f, addedAt = 200L
            )
        )

        val byTitleAsc = LibraryViewModel.sortBookList(books, BookSortOption.TITLE, asc = true)
        assertEquals(listOf("Alpha Book", "Beta Book", "Gamma Book"), byTitleAsc.map { it.title })

        val byProgressDesc = LibraryViewModel.sortBookList(books, BookSortOption.PROGRESS, asc = false)
        assertEquals(listOf(2L, 3L, 1L), byProgressDesc.map { it.id })

        val byAddedDesc = LibraryViewModel.sortBookList(books, BookSortOption.ADDED_AT, asc = false)
        assertEquals(listOf(2L, 3L, 1L), byAddedDesc.map { it.id })

        assertEquals(2, books.count { LibraryViewModel.matchesLanguage(it, LibraryLanguageFilter.RU) })
        assertEquals(1, books.count { LibraryViewModel.matchesLanguage(it, LibraryLanguageFilter.EN) })
    }
}
