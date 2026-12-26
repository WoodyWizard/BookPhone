package com.bookphone.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.companion.CharacterHighlightStyle
import com.bookphone.app.data.companion.CharacterSemanticPalette
import com.bookphone.app.data.prefs.WordTierHighlightMode
import com.bookphone.app.data.translate.WordMemoryEntry
import com.bookphone.app.data.translate.WordMemoryLevel
import com.bookphone.app.ui.reader.CHAR_DOT_ALT_TEXT
import com.bookphone.app.ui.reader.TextSelectionHelper
import com.bookphone.app.ui.reader.applyCharacterDotPlaceholdersForMeasure
import com.bookphone.app.ui.reader.buildStyledParagraphRenderData
import com.bookphone.app.ui.reader.normalizeCharacterTokenKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPhoneV311Test {

    private fun sampleCharacters(isDark: Boolean = true): Map<String, CharacterHighlightStyle> {
        val clara = CharacterHighlightStyle(
            canonicalName = "Clara Vance",
            color = CharacterSemanticPalette.colorForSlot(0, isDark),
            colorSlot = 0,
            roleTag = "Protagonist",
            faction = "Harbor"
        )
        val rowan = CharacterHighlightStyle(
            canonicalName = "Captain Rowan",
            color = CharacterSemanticPalette.colorForSlot(1, isDark),
            colorSlot = 1,
            roleTag = "Captain",
            faction = "Fleet"
        )
        val ellis = CharacterHighlightStyle(
            canonicalName = "Harbor Master Ellis",
            color = CharacterSemanticPalette.colorForSlot(2, isDark),
            colorSlot = 2,
            roleTag = "Master",
            faction = "Guild"
        )
        return mapOf(
            "clara" to clara,
            "vance" to clara,
            "rowan" to rowan,
            "ellis" to ellis
        )
    }

    @Test
    fun characterDots_startMidEnd_preserveExactVocabAndTapMappings() {
        val raw = "Clara stepped onto the wet timber pier before sunrise while Captain Rowan adjusted the brass lantern. Harbor Master Ellis murmured softly."
        val base = buildAnnotatedString {
            pushStyle(ParagraphStyle(textIndent = TextIndent(firstLine = 22.sp)))
            append(raw)
            val italicStart = raw.indexOf("brass")
            addStyle(SpanStyle(fontStyle = FontStyle.Italic), italicStart, italicStart + "brass".length)
            pop()
        }
        val chars = sampleCharacters()
        // Deliberately include "clara" in wordMemoryMap to prove recognized characters NEVER get vocab underlines.
        val wordMem = mapOf(
            "clara" to WordMemoryEntry(WordMemoryLevel.LOOKED_UP, 5),
            "timber" to WordMemoryEntry(WordMemoryLevel.LOOKED_UP, 2),
            "pier" to WordMemoryEntry(WordMemoryLevel.LOOKED_UP, 4),
            "adjusted" to WordMemoryEntry(WordMemoryLevel.LEARNING, 7),
            "lantern" to WordMemoryEntry(WordMemoryLevel.LEARNING, 12),
            "murmured" to WordMemoryEntry(WordMemoryLevel.LEARNING, 22)
        )

        val render = buildStyledParagraphRenderData(
            baseAnnotated = base,
            rawText = raw,
            isHeading = false,
            blockIndex = 0,
            blockCharOffset = 0,
            itemId = "c0_i0",
            activeSelection = null,
            audioHighlight = null,
            wordMemoryMap = wordMem,
            wordTierMode = WordTierHighlightMode.UNDERLINE_TINT,
            highlightLearningWords = true,
            characterHighlightMap = chars,
            showCharacterHighlights = true,
            highlightWordColor = Color.Yellow,
            accentColor = Color.Cyan,
            isDark = true
        )

        val dispText = render.displayAnnotated.text
        assertEquals(raw.length + 3, dispText.length)
        assertTrue(dispText.startsWith("${CHAR_DOT_ALT_TEXT}Clara"))
        assertTrue(dispText.contains("Captain ${CHAR_DOT_ALT_TEXT}Rowan"))
        assertTrue(dispText.contains("Master ${CHAR_DOT_ALT_TEXT}Ellis"))
        assertEquals(listOf(0, 1, 2), render.characterDotSpans.map { it.colorSlot })
        assertEquals(
            listOf(0, dispText.indexOf("${CHAR_DOT_ALT_TEXT}Rowan"), dispText.indexOf("${CHAR_DOT_ALT_TEXT}Ellis")),
            render.characterDotSpans.map { it.dispIndex }
        )

        // Paragraph first-line indent still spans full display paragraph including leading dot
        assertEquals(1, render.displayAnnotated.paragraphStyles.size)
        assertEquals(0, render.displayAnnotated.paragraphStyles[0].start)
        assertEquals(dispText.length, render.displayAnnotated.paragraphStyles[0].end)

        // Italic span for "brass" stays aligned on exact word "brass"
        val italicSpan = render.displayAnnotated.spanStyles.first { it.item.fontStyle == FontStyle.Italic }
        assertEquals("brass", dispText.substring(italicSpan.start, italicSpan.end))

        // Vocab spans exclude "Clara" completely and map every single vocab word to its exact shifted text
        val underlinedWords = render.tierSpans.map { dispText.substring(it.start, it.end) }
        assertFalse(underlinedWords.any { it.equals("Clara", ignoreCase = true) })
        assertEquals(listOf("timber", "pier", "adjusted", "lantern", "murmured"), underlinedWords)

        // Tap mapping: tapping the dot before Clara -> raw index 0 ('C'), tapping murmured -> exact raw index
        assertEquals(0, render.dispToRaw[0])
        assertEquals(0, render.dispToRaw[1])
        val dispMurmuredStart = dispText.indexOf("murmured")
        val rawMurmuredStart = raw.indexOf("murmured")
        assertEquals(rawMurmuredStart, render.dispToRaw[dispMurmuredStart])
        val dispRowanDot = dispText.indexOf("${CHAR_DOT_ALT_TEXT}Rowan")
        assertEquals(raw.indexOf("Rowan"), render.dispToRaw[dispRowanDot])
    }

    @Test
    fun multiWordCharacterName_andPossessive_insertSingleDotWithoutDuplication() {
        val raw = "Clara Vance checked Clara's brass lantern while Vance watched."
        val base = AnnotatedString(raw)
        val chars = sampleCharacters()
        val wordMem = mapOf(
            "clara" to WordMemoryEntry(WordMemoryLevel.LOOKED_UP, 3),
            "vance" to WordMemoryEntry(WordMemoryLevel.LOOKED_UP, 3),
            "lantern" to WordMemoryEntry(WordMemoryLevel.LEARNING, 6)
        )

        val render = buildStyledParagraphRenderData(
            baseAnnotated = base,
            rawText = raw,
            isHeading = false,
            blockIndex = 0,
            blockCharOffset = 0,
            itemId = "c0_i1",
            activeSelection = null,
            audioHighlight = null,
            wordMemoryMap = wordMem,
            wordTierMode = WordTierHighlightMode.UNDERLINE_TINT,
            highlightLearningWords = true,
            characterHighlightMap = chars,
            showCharacterHighlights = true,
            highlightWordColor = Color.Yellow,
            accentColor = Color.Cyan,
            isDark = false
        )

        val dispText = render.displayAnnotated.text
        // "Clara Vance" gets ONE leading dot; "Clara's" gets ONE dot; standalone "Vance" gets ONE dot.
        assertEquals(
            "${CHAR_DOT_ALT_TEXT}Clara Vance checked ${CHAR_DOT_ALT_TEXT}Clara's brass lantern while ${CHAR_DOT_ALT_TEXT}Vance watched.",
            dispText
        )
        assertEquals(listOf("lantern"), render.tierSpans.map { dispText.substring(it.start, it.end) })
        // Both "Clara" and "Vance" in "Clara Vance" receive semantic ink coloring
        val coloredTokens = render.displayAnnotated.spanStyles
            .filter { it.item.fontWeight == FontWeight.Medium && it.item.color == chars["clara"]!!.color }
            .map { dispText.substring(it.start, it.end) }
        assertEquals(listOf("Clara", "Vance", "Clara's", "Vance"), coloredTokens)
    }

    @Test
    fun characterHighlightsOff_stillSuppressesVocabUnderlinesOnKnownCharacters() {
        val raw = "Clara stepped onto the wet timber pier."
        val base = AnnotatedString(raw)
        val chars = sampleCharacters()
        val wordMem = mapOf(
            "clara" to WordMemoryEntry(WordMemoryLevel.LOOKED_UP, 8),
            "timber" to WordMemoryEntry(WordMemoryLevel.LOOKED_UP, 4)
        )

        val render = buildStyledParagraphRenderData(
            baseAnnotated = base,
            rawText = raw,
            isHeading = false,
            blockIndex = 0,
            blockCharOffset = 0,
            itemId = "c0_i2",
            activeSelection = null,
            audioHighlight = null,
            wordMemoryMap = wordMem,
            wordTierMode = WordTierHighlightMode.UNDERLINE_TINT,
            highlightLearningWords = true,
            characterHighlightMap = chars,
            showCharacterHighlights = false,
            highlightWordColor = Color.Yellow,
            accentColor = Color.Cyan,
            isDark = true
        )

        assertEquals(raw, render.displayAnnotated.text)
        assertTrue(render.characterDotSpans.isEmpty())
        assertEquals(listOf("timber"), render.tierSpans.map { render.displayAnnotated.text.substring(it.start, it.end) })
    }

    @Test
    fun paginatorDotLayout_andActiveSelectionAudioHighlights_stayAlignedAfterDots() {
        val raw = "Clara waited for Rowan while Ellis murmured softly."
        val base = buildAnnotatedString {
            pushStyle(ParagraphStyle(textIndent = TextIndent(firstLine = 22.sp)))
            append(raw)
            pop()
        }
        val chars = sampleCharacters()

        val measureLayout = applyCharacterDotPlaceholdersForMeasure(
            baseAnnotated = base,
            rawText = raw,
            characterHighlightMap = chars,
            fontSizeSp = 19f
        )
        assertEquals(3, measureLayout.placeholders.size)
        assertEquals(raw.length + 3, measureLayout.annotated.length)
        val rawMurmuredIdx = raw.indexOf("murmured")
        val dispMurmuredIdx = measureLayout.annotated.text.indexOf("murmured")
        assertEquals(rawMurmuredIdx, measureLayout.dispToRaw[dispMurmuredIdx])

        val sel = TextSelectionHelper.selectWordAtOffset("c0_i3", raw, rawMurmuredIdx + 2)!!
        val audioStart = raw.indexOf("waited")
        val audioEnd = audioStart + "waited".length

        val render = buildStyledParagraphRenderData(
            baseAnnotated = base,
            rawText = raw,
            isHeading = false,
            blockIndex = 2,
            blockCharOffset = 0,
            itemId = "c0_i3",
            activeSelection = sel,
            audioHighlight = Triple(2, audioStart, audioEnd),
            wordMemoryMap = emptyMap(),
            wordTierMode = WordTierHighlightMode.UNDERLINE_TINT,
            highlightLearningWords = true,
            characterHighlightMap = chars,
            showCharacterHighlights = true,
            highlightWordColor = Color.Yellow,
            accentColor = Color.Cyan,
            isDark = true
        )

        val disp = render.displayAnnotated.text
        val activeSpan = render.displayAnnotated.spanStyles.first { it.item.background == Color.Yellow }
        assertEquals("murmured", disp.substring(activeSpan.start, activeSpan.end))

        val audioSpan = render.displayAnnotated.spanStyles.first { it.item.background == Color.Cyan.copy(alpha = 0.36f) }
        assertEquals("waited", disp.substring(audioSpan.start, audioSpan.end))

        assertEquals("clara", normalizeCharacterTokenKey("Clara's"))
        assertEquals("clara", normalizeCharacterTokenKey("Clara\u2019s"))
    }
}
