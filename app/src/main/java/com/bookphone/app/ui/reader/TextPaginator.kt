package com.bookphone.app.ui.reader

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.companion.CharacterHighlightStyle
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.parser.InlineSpan
import com.bookphone.app.data.parser.InlineStyle
import com.bookphone.app.data.prefs.ReaderSettings
import com.bookphone.app.ui.theme.ReaderPalette
import com.bookphone.app.ui.theme.toFontFamily
import kotlin.math.max
import kotlin.math.min

sealed class PageItem {
    data class TextBlock(
        val id: String,
        val annotated: AnnotatedString,
        val rawText: String,
        val textStyle: TextStyle,
        val chapterCharStart: Int,
        val isHeading: Boolean = false,
        val isQuote: Boolean = false,
        val topPaddingPx: Int = 0,
        val bottomPaddingPx: Int = 0,
        val footnoteRefs: List<InlineSpan> = emptyList(),
        val blockIndex: Int = -1,
        val blockCharOffset: Int = 0,
        val sourceText: String? = null
    ) : PageItem()

    data class ImageBlock(
        val id: String,
        val bytes: ByteArray,
        val caption: String?,
        val chapterCharStart: Int
    ) : PageItem()

    data class DividerBlock(
        val id: String,
        val chapterCharStart: Int
    ) : PageItem()
}

data class ReaderPage(
    val pageIndex: Int,
    val chapterCharStart: Int,
    val items: List<PageItem>
)

data class WordToken(
    val index: Int,
    val text: String,
    val start: Int,
    val end: Int
)

data class TappedWordSelection(
    val blockId: String,
    val rawBlockText: String,
    val tokens: List<WordToken>,
    val startTokenIndex: Int,
    val endTokenIndex: Int,
    val contextSentence: String,
    val sentenceTokens: List<String>,
    val tappedIndexInSentence: Int
) {
    val selectedText: String
        get() {
            val s = startTokenIndex.coerceIn(0, tokens.lastIndex)
            val e = endTokenIndex.coerceIn(s, tokens.lastIndex)
            return rawBlockText.substring(tokens[s].start, tokens[e].end).trim()
        }

    val highlightStart: Int
        get() = tokens.getOrNull(startTokenIndex)?.start ?: 0

    val highlightEnd: Int
        get() = tokens.getOrNull(endTokenIndex)?.end ?: 0

    val isMultiWord: Boolean
        get() = endTokenIndex > startTokenIndex

    val canExpandLeft: Boolean
        get() = startTokenIndex > 0 && (endTokenIndex - startTokenIndex) < 9

    val canExpandRight: Boolean
        get() = endTokenIndex < tokens.lastIndex && (endTokenIndex - startTokenIndex) < 9
}

object TextSelectionHelper {

    fun tokenize(text: String): List<WordToken> {
        val tokens = mutableListOf<WordToken>()
        var i = 0
        while (i < text.length) {
            if (isWordChar(text[i])) {
                val start = i
                i++
                while (i < text.length && isWordInnerChar(text, i)) i++
                var end = i
                while (end > start && !isWordChar(text[end - 1])) end--
                if (end > start) {
                    tokens.add(WordToken(tokens.size, text.substring(start, end), start, end))
                }
            } else {
                i++
            }
        }
        return tokens
    }

    fun selectWordAtOffset(blockId: String, text: String, charOffset: Int): TappedWordSelection? {
        if (text.isBlank()) return null
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return null

        val clamped = charOffset.coerceIn(0, text.length - 1)
        val exact = tokens.firstOrNull { clamped in it.start..it.end }
            ?: tokens.minByOrNull { tok ->
                when {
                    clamped < tok.start -> tok.start - clamped
                    clamped > tok.end -> clamped - tok.end
                    else -> 0
                }
            }
            ?: return null

        // Only match if user actually tapped close to a word (within 4 chars)
        val distance = when {
            clamped < exact.start -> exact.start - clamped
            clamped > exact.end -> clamped - exact.end
            else -> 0
        }
        if (distance > 5) return null

        val (sentenceText, sentenceWords, indexInSentence) = extractSentenceContext(text, tokens, exact.index)

        return TappedWordSelection(
            blockId = blockId,
            rawBlockText = text,
            tokens = tokens,
            startTokenIndex = exact.index,
            endTokenIndex = exact.index,
            contextSentence = sentenceText,
            sentenceTokens = sentenceWords,
            tappedIndexInSentence = indexInSentence
        )
    }

    fun extendSelectionToOffset(current: TappedWordSelection, blockId: String, charOffset: Int): TappedWordSelection? {
        if (current.blockId != blockId || current.tokens.isEmpty()) return null
        val clamped = charOffset.coerceIn(0, current.rawBlockText.length - 1)
        val target = current.tokens.firstOrNull { clamped in it.start..it.end }
            ?: current.tokens.minByOrNull { tok ->
                when {
                    clamped < tok.start -> tok.start - clamped
                    clamped > tok.end -> clamped - tok.end
                    else -> 0
                }
            }
            ?: return null

        val newStart = min(current.startTokenIndex, target.index)
        val newEnd = max(current.endTokenIndex, target.index)
        // Limit accidental huge range taps to a sensible phrase length (up to 10 words)
        if (newEnd - newStart > 10) return null
        if (newStart == current.startTokenIndex && newEnd == current.endTokenIndex) return null
        return current.copy(startTokenIndex = newStart, endTokenIndex = newEnd)
    }

    fun expandLeft(current: TappedWordSelection): TappedWordSelection {
        if (!current.canExpandLeft) return current
        return current.copy(startTokenIndex = current.startTokenIndex - 1)
    }

    fun expandRight(current: TappedWordSelection): TappedWordSelection {
        if (!current.canExpandRight) return current
        return current.copy(endTokenIndex = current.endTokenIndex + 1)
    }

    private fun extractSentenceContext(
        text: String,
        tokens: List<WordToken>,
        tokenIdx: Int
    ): Triple<String, List<String>, Int> {
        val word = tokens[tokenIdx]
        var start = word.start
        while (start > 0) {
            val prev = text[start - 1]
            if (prev == '.' || prev == '!' || prev == '?' || prev == '\n') break
            start--
        }
        while (start < text.length && text[start].isWhitespace()) start++

        var end = word.end
        while (end < text.length) {
            val ch = text[end]
            end++
            if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') break
        }
        val sentence = text.substring(start, end).trim()
        val sentTokens = tokens.filter { it.start >= start && it.end <= end }
        val idxInSent = sentTokens.indexOfFirst { it.index == tokenIdx }.coerceAtLeast(0)
        return Triple(sentence, sentTokens.map { it.text }, idxInSent)
    }

    private fun isWordChar(ch: Char): Boolean = ch.isLetter()

    private fun isWordInnerChar(text: String, idx: Int): Boolean {
        val ch = text[idx]
        if (ch.isLetter()) return true
        if ((ch == '\'' || ch == '\u2019' || ch == '-') && idx + 1 < text.length && text[idx + 1].isLetter()) {
            return true
        }
        return false
    }
}

object TextPaginator {

    fun paginateChapter(
        chapter: BookChapter,
        textMeasurer: TextMeasurer,
        settings: ReaderSettings,
        palette: ReaderPalette,
        pageWidthPx: Int,
        pageHeightPx: Int,
        density: Float,
        characterHighlightMap: Map<String, CharacterHighlightStyle> = emptyMap()
    ): List<ReaderPage> {
        if (pageWidthPx <= 40 || pageHeightPx <= 80) return emptyList()

        val fontFamily = settings.font.toFontFamily()
        val bodyStyle = TextStyle(
            fontFamily = fontFamily,
            fontSize = settings.fontSizeSp.sp,
            lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
            color = palette.text,
            textAlign = if (settings.justifyText) TextAlign.Justify else TextAlign.Start,
            hyphens = Hyphens.Auto,
            lineBreak = LineBreak.Paragraph
        )
        val heading1Style = TextStyle(
            fontFamily = fontFamily,
            fontSize = (settings.fontSizeSp * 1.38f).sp,
            lineHeight = (settings.fontSizeSp * 1.38f * 1.28f).sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.text,
            textAlign = TextAlign.Start
        )
        val heading2Style = TextStyle(
            fontFamily = fontFamily,
            fontSize = (settings.fontSizeSp * 1.15f).sp,
            lineHeight = (settings.fontSizeSp * 1.15f * 1.32f).sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.text,
            textAlign = TextAlign.Start
        )
        val quoteStyle = TextStyle(
            fontFamily = fontFamily,
            fontSize = (settings.fontSizeSp * 0.94f).sp,
            lineHeight = (settings.fontSizeSp * 0.94f * settings.lineHeightMultiplier).sp,
            fontStyle = FontStyle.Italic,
            color = palette.secondaryText,
            textAlign = TextAlign.Start
        )
        val poemStyle = TextStyle(
            fontFamily = fontFamily,
            fontSize = (settings.fontSizeSp * 0.95f).sp,
            lineHeight = (settings.fontSizeSp * 0.95f * 1.45f).sp,
            fontStyle = FontStyle.Italic,
            color = palette.text,
            textAlign = TextAlign.Start
        )

        val paraGapPx = (settings.fontSizeSp * 0.48f * density).toInt().coerceAtLeast(6)
        val headingTopPx = (16f * density).toInt()
        val headingBottomPx = (12f * density).toInt()
        val quotePadPx = (12f * density).toInt()
        val imageHeightPx = (pageHeightPx * 0.38f).toInt().coerceIn((160 * density).toInt(), (320 * density).toInt())
        val dividerHeightPx = (24 * density).toInt()

        val pages = mutableListOf<ReaderPage>()
        var currentItems = mutableListOf<PageItem>()
        var usedHeight = 0
        var pageStartChar = 0
        var charCursor = 0
        var itemCounter = 0

        fun flushPage() {
            if (currentItems.isNotEmpty()) {
                pages.add(ReaderPage(pages.size, pageStartChar, currentItems.toList()))
                currentItems = mutableListOf()
                usedHeight = 0
            }
        }

        fun addSplitText(
            rawText: String,
            spans: List<InlineSpan>,
            style: TextStyle,
            indentFirstLine: Boolean,
            isHeading: Boolean,
            isQuote: Boolean,
            topPad: Int,
            bottomPad: Int,
            blockCharStart: Int,
            blockIndex: Int,
            sourceText: String? = null
        ) {
            var offset = 0
            var firstChunk = true
            val maxW = if (isQuote) (pageWidthPx - (22 * density).toInt()).coerceAtLeast(80) else pageWidthPx
            val fontSizeSp = if (style.fontSize.isSp) style.fontSize.value else settings.fontSizeSp
            val activeCharMap = if (!isHeading) characterHighlightMap else emptyMap()

            while (offset < rawText.length) {
                val remaining = rawText.substring(offset)
                val subSpans = spans.mapNotNull { sp ->
                    val s = (sp.start - offset).coerceAtLeast(0)
                    val e = (sp.end - offset).coerceAtMost(remaining.length)
                    if (e > s) sp.copy(start = s, end = e) else null
                }
                val chunkTop = if (currentItems.isEmpty()) 0 else if (firstChunk) topPad else 0
                val annotated = buildStyledText(
                    text = remaining,
                    spans = subSpans,
                    accent = palette.accent,
                    indentFirstLine = indentFirstLine && firstChunk
                )
                val measureLayout = applyCharacterDotPlaceholdersForMeasure(
                    baseAnnotated = annotated,
                    rawText = remaining,
                    characterHighlightMap = activeCharMap,
                    fontSizeSp = fontSizeSp
                )

                val measured = textMeasurer.measure(
                    text = measureLayout.annotated,
                    style = style,
                    placeholders = measureLayout.placeholders,
                    constraints = Constraints(maxWidth = maxW)
                )

                val availH = pageHeightPx - usedHeight - chunkTop
                if (measured.size.height + bottomPad <= availH) {
                    if (currentItems.isEmpty()) pageStartChar = blockCharStart + offset
                    currentItems.add(
                        PageItem.TextBlock(
                            id = "c${chapter.index}_i${itemCounter++}",
                            annotated = annotated,
                            rawText = remaining,
                            textStyle = style,
                            chapterCharStart = blockCharStart + offset,
                            isHeading = isHeading,
                            isQuote = isQuote,
                            topPaddingPx = chunkTop,
                            bottomPaddingPx = bottomPad,
                            footnoteRefs = subSpans.filter { it.style == InlineStyle.FOOTNOTE_REF },
                            blockIndex = blockIndex,
                            blockCharOffset = offset,
                            sourceText = sourceText
                        )
                    )
                    usedHeight += chunkTop + measured.size.height + bottomPad
                    offset = rawText.length
                } else {
                    // Find how many lines fit in availH
                    var fitLines = 0
                    for (line in 0 until measured.lineCount) {
                        if (measured.getLineBottom(line) <= availH) {
                            fitLines = line + 1
                        } else {
                            break
                        }
                    }

                    // Avoid orphan headings or single stray line if page already has content
                    if (fitLines == 0 || (isHeading && currentItems.isNotEmpty()) || (fitLines == 1 && currentItems.isNotEmpty() && measured.lineCount > 2)) {
                        if (currentItems.isNotEmpty()) {
                            flushPage()
                            continue
                        } else {
                            fitLines = 1
                        }
                    }

                    // Verify the sliced standalone paragraph still fits after re-wrapping (LineBreak.Paragraph can add 1 line!)
                    val dispSplitInit = measured.getLineEnd(fitLines - 1, visibleEnd = false)
                        .coerceIn(1, measureLayout.annotated.length)
                    var splitEnd = measureLayout.dispToRaw[dispSplitInit.coerceIn(0, measureLayout.dispToRaw.lastIndex)]
                        .coerceIn(1, remaining.length)
                    var sliceText = remaining.substring(0, splitEnd).trimEnd()
                    var sliceSpans = subSpans.mapNotNull { sp ->
                        val s = sp.start.coerceAtMost(sliceText.length)
                        val e = sp.end.coerceAtMost(sliceText.length)
                        if (e > s) sp.copy(start = s, end = e) else null
                    }
                    var sliceAnnotated = buildStyledText(
                        text = sliceText,
                        spans = sliceSpans,
                        accent = palette.accent,
                        indentFirstLine = indentFirstLine && firstChunk
                    )
                    while (fitLines > 1) {
                        val sliceMeasureLayout = applyCharacterDotPlaceholdersForMeasure(
                            baseAnnotated = sliceAnnotated,
                            rawText = sliceText,
                            characterHighlightMap = activeCharMap,
                            fontSizeSp = fontSizeSp
                        )
                        val reMeasured = textMeasurer.measure(
                            text = sliceMeasureLayout.annotated,
                            style = style,
                            placeholders = sliceMeasureLayout.placeholders,
                            constraints = Constraints(maxWidth = maxW)
                        )
                        if (reMeasured.size.height <= availH) break
                        fitLines--
                        val dispSplit = measured.getLineEnd(fitLines - 1, visibleEnd = false)
                            .coerceIn(1, measureLayout.annotated.length)
                        splitEnd = measureLayout.dispToRaw[dispSplit.coerceIn(0, measureLayout.dispToRaw.lastIndex)]
                            .coerceIn(1, remaining.length)
                        sliceText = remaining.substring(0, splitEnd).trimEnd()
                        sliceSpans = subSpans.mapNotNull { sp ->
                            val s = sp.start.coerceAtMost(sliceText.length)
                            val e = sp.end.coerceAtMost(sliceText.length)
                            if (e > s) sp.copy(start = s, end = e) else null
                        }
                        sliceAnnotated = buildStyledText(
                            text = sliceText,
                            spans = sliceSpans,
                            accent = palette.accent,
                            indentFirstLine = indentFirstLine && firstChunk
                        )
                    }

                    if (currentItems.isEmpty()) pageStartChar = blockCharStart + offset
                    currentItems.add(
                        PageItem.TextBlock(
                            id = "c${chapter.index}_i${itemCounter++}",
                            annotated = sliceAnnotated,
                            rawText = sliceText,
                            textStyle = style,
                            chapterCharStart = blockCharStart + offset,
                            isHeading = isHeading,
                            isQuote = isQuote,
                            topPaddingPx = chunkTop,
                            bottomPaddingPx = 0,
                            footnoteRefs = sliceSpans.filter { it.style == InlineStyle.FOOTNOTE_REF },
                            blockIndex = blockIndex,
                            blockCharOffset = offset,
                            sourceText = sourceText
                        )
                    )
                    flushPage()
                    offset += splitEnd
                    while (offset < rawText.length && rawText[offset] == ' ') offset++
                    firstChunk = false
                }
            }
        }

        chapter.blocks.forEachIndexed { blkIdx, block ->
            val blockStart = charCursor
            when (block) {
                is DocBlock.Heading -> {
                    addSplitText(
                        rawText = block.text,
                        spans = emptyList(),
                        style = if (block.level <= 1) heading1Style else heading2Style,
                        indentFirstLine = false,
                        isHeading = true,
                        isQuote = false,
                        topPad = headingTopPx,
                        bottomPad = headingBottomPx,
                        blockCharStart = blockStart,
                        blockIndex = blkIdx
                    )
                    charCursor += block.text.length + 2
                }
                is DocBlock.Paragraph -> {
                    addSplitText(
                        rawText = block.text,
                        spans = block.spans,
                        style = bodyStyle,
                        indentFirstLine = !block.isFirstAfterHeading,
                        isHeading = false,
                        isQuote = false,
                        topPad = 0,
                        bottomPad = paraGapPx,
                        blockCharStart = blockStart,
                        blockIndex = blkIdx,
                        sourceText = block.sourceText
                    )
                    charCursor += block.text.length + 1
                }
                is DocBlock.Quote -> {
                    val fullQuote = if (!block.attribution.isNullOrBlank()) {
                        "${block.text}\n- ${block.attribution}"
                    } else {
                        block.text
                    }
                    addSplitText(
                        rawText = fullQuote,
                        spans = block.spans,
                        style = quoteStyle,
                        indentFirstLine = false,
                        isHeading = false,
                        isQuote = true,
                        topPad = quotePadPx,
                        bottomPad = quotePadPx,
                        blockCharStart = blockStart,
                        blockIndex = blkIdx
                    )
                    charCursor += fullQuote.length + 2
                }
                is DocBlock.Poem -> {
                    val joined = block.lines.joinToString("\n")
                    addSplitText(
                        rawText = joined,
                        spans = emptyList(),
                        style = poemStyle,
                        indentFirstLine = false,
                        isHeading = false,
                        isQuote = true,
                        topPad = quotePadPx,
                        bottomPad = quotePadPx,
                        blockCharStart = blockStart,
                        blockIndex = blkIdx
                    )
                    charCursor += joined.length + 2
                }
                is DocBlock.Image -> {
                    if (usedHeight + imageHeightPx > pageHeightPx && currentItems.isNotEmpty()) {
                        flushPage()
                    }
                    if (currentItems.isEmpty()) pageStartChar = blockStart
                    currentItems.add(
                        PageItem.ImageBlock(
                            id = "c${chapter.index}_img${itemCounter++}",
                            bytes = block.bytes,
                            caption = block.caption,
                            chapterCharStart = blockStart
                        )
                    )
                    usedHeight += imageHeightPx
                    charCursor += 200
                }
                is DocBlock.Divider -> {
                    if (usedHeight + dividerHeightPx <= pageHeightPx && currentItems.isNotEmpty()) {
                        currentItems.add(PageItem.DividerBlock("c${chapter.index}_div${itemCounter++}", blockStart))
                        usedHeight += dividerHeightPx
                    }
                    charCursor += 20
                }
            }
        }
        flushPage()

        return pages.ifEmpty {
            listOf(ReaderPage(0, 0, emptyList()))
        }
    }

    fun buildStyledText(
        text: String,
        spans: List<InlineSpan>,
        accent: Color,
        indentFirstLine: Boolean
    ): AnnotatedString {
        return buildAnnotatedString {
            if (indentFirstLine) {
                pushStyle(ParagraphStyle(textIndent = TextIndent(firstLine = 22.sp)))
            }
            append(text)
            for (sp in spans) {
                val s = sp.start.coerceIn(0, text.length)
                val e = sp.end.coerceIn(s, text.length)
                if (e <= s) continue
                when (sp.style) {
                    InlineStyle.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.Bold), s, e)
                    InlineStyle.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s, e)
                    InlineStyle.CODE -> addStyle(SpanStyle(fontFamily = FontFamily.Monospace), s, e)
                    InlineStyle.FOOTNOTE_REF -> addStyle(
                        SpanStyle(
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                            baselineShift = BaselineShift.Superscript,
                            fontSize = 11.sp
                        ),
                        s,
                        e
                    )
                }
            }
            if (indentFirstLine) pop()
        }
    }
}
