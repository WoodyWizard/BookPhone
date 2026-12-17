package com.bookphone.app

import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.notes.HighlightMarkerColor
import com.bookphone.app.data.notes.QuoteCardTheme
import com.bookphone.app.data.notes.QuoteExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPhoneV23Test {

    private fun sampleQuotes(): List<QuoteHighlightEntity> = listOf(
        QuoteHighlightEntity(
            id = 1L,
            bookId = 10L,
            bookTitle = "Midnight Signal at North Pier",
            bookAuthor = "Elena Vance",
            chapterIndex = 0,
            chapterTitle = "Chapter 1: Voices on the Breakwater",
            blockIndex = 2,
            charOffset = 180,
            quoteText = "A pale amber beam swept across the wet flagstones and lingered on the silver compass inside Elena's palm.",
            noteText = "Great visual atmosphere & foreshadowing of the cipher.",
            colorKey = HighlightMarkerColor.AMBER.key,
            tags = "imagery, foreshadowing"
        ),
        QuoteHighlightEntity(
            id = 2L,
            bookId = 10L,
            bookTitle = "Midnight Signal at North Pier",
            bookAuthor = "Elena Vance",
            chapterIndex = 1,
            chapterTitle = "Chapter 2: The Obsidian Cipher",
            blockIndex = 1,
            charOffset = 20,
            quoteText = "The clockwork meridian aligns every seventh autumn.",
            noteText = "Ключевая загадка серии про 7-летний цикл.",
            colorKey = HighlightMarkerColor.SAGE.key,
            tags = "plot, mystery"
        ),
        QuoteHighlightEntity(
            id = 3L,
            bookId = 12L,
            bookTitle = "Tides of Glass",
            bookAuthor = "Elena Vance",
            chapterIndex = 0,
            chapterTitle = "Prologue",
            blockIndex = 0,
            charOffset = 0,
            quoteText = "Salt remembers every hull that ever crossed the sound.",
            noteText = "",
            colorKey = HighlightMarkerColor.SKY.key,
            tags = ""
        )
    )

    @Test
    fun highlightMarkerColors_resolveFourSoftMarkersAndFallbackSafely() {
        assertEquals(4, HighlightMarkerColor.entries.size)
        assertEquals(HighlightMarkerColor.AMBER, HighlightMarkerColor.fromKey("amber"))
        assertEquals(HighlightMarkerColor.SAGE, HighlightMarkerColor.fromKey("SAGE"))
        assertEquals(HighlightMarkerColor.SKY, HighlightMarkerColor.fromKey("sky"))
        assertEquals(HighlightMarkerColor.ROSE, HighlightMarkerColor.fromKey("rose"))
        assertEquals(HighlightMarkerColor.AMBER, HighlightMarkerColor.fromKey("unknown"))

        assertEquals(QuoteCardTheme.WARM_PAPER, QuoteCardTheme.recommendedFor(HighlightMarkerColor.AMBER))
        assertEquals(QuoteCardTheme.SAGE_FOLIO, QuoteCardTheme.recommendedFor(HighlightMarkerColor.SAGE))
        assertEquals(QuoteCardTheme.MIDNIGHT_INK, QuoteCardTheme.recommendedFor(HighlightMarkerColor.SKY))
        assertEquals(QuoteCardTheme.ROSE_DUSK, QuoteCardTheme.recommendedFor(HighlightMarkerColor.ROSE))
    }

    @Test
    fun quoteExporter_buildsValidObsidianNotionMarkdownWithFrontmatterAndNotes() {
        val md = QuoteExporter.buildObsidianMarkdown(sampleQuotes(), "My Reading Commonplace")
        assertTrue(md.startsWith("---\n"))
        assertTrue(md.contains("title: \"My Reading Commonplace\""))
        assertTrue(md.contains("books_count: 2"))
        assertTrue(md.contains("highlights_count: 3"))
        assertTrue(md.contains("## Midnight Signal at North Pier"))
        assertTrue(md.contains("### Chapter 1: Voices on the Breakwater"))
        assertTrue(md.contains("**[Amber]**"))
        assertTrue(md.contains("> A pale amber beam swept across the wet flagstones"))
        assertTrue(md.contains("> **Margin Note:** Great visual atmosphere & foreshadowing of the cipher."))
        assertTrue(md.contains("#imagery #foreshadowing"))
        assertTrue(md.contains("## Tides of Glass"))
    }

    @Test
    fun quoteExporter_buildsValidAnkiTsvDeckWithHeadersAndEscapedCells() {
        val quotes = sampleQuotes().map {
            it.copy(quoteText = it.quoteText + "\t<tag>")
        }
        val tsv = QuoteExporter.buildAnkiTsv(quotes)
        val lines = tsv.trim().lines()
        assertEquals("#separator:tab", lines[0])
        assertEquals("#html:true", lines[1])
        assertEquals("#tags column:3", lines[2])
        assertEquals(6, lines.size) // 3 header directives + 3 cards

        val firstCardCols = lines[3].split('\t')
        assertEquals(3, firstCardCols.size)
        assertTrue(firstCardCols[0].contains("Midnight Signal at North Pier"))
        assertTrue(firstCardCols[1].contains("&lt;tag&gt;"))
        assertFalse(firstCardCols[1].contains("<tag>"))
        assertTrue(firstCardCols[2].contains("bookphone"))
        assertTrue(firstCardCols[2].contains("marker_amber"))
        assertTrue(firstCardCols[2].contains("foreshadowing"))
    }

    @Test
    fun quoteExporter_parsesTagsAndSuggestedFileNamesCleanly() {
        assertEquals(listOf("insight", "style", "dialogue"), QuoteExporter.parseTags("#insight, style; dialogue, insight"))
        val fn = QuoteExporter.suggestedFileName("highlights", "Midnight Signal: Vol. 3!", "md")
        assertTrue(fn.startsWith("highlights_midnight_signal_vol_3_"))
        assertTrue(fn.endsWith(".md"))
    }
}
