package com.bookphone.app.ui.reader

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.companion.CharacterHighlightStyle
import com.bookphone.app.data.companion.CharacterSemanticPalette
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.ChapterDigestEntity
import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.notes.HighlightMarkerColor
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.prefs.ReaderSettings
import com.bookphone.app.data.prefs.WordTierHighlightMode
import com.bookphone.app.data.translate.EnglishAiCoach
import com.bookphone.app.data.translate.EnglishLemmatizer
import com.bookphone.app.data.translate.WordLookupTier
import com.bookphone.app.data.translate.WordMemoryEntry
import com.bookphone.app.data.translate.WordMemoryLevel
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.ReaderPalette
import com.bookphone.app.ui.theme.toFontFamily
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TextReaderView(
    document: BookDocument,
    chapterIndex: Int,
    targetCharOffset: Int,
    settings: ReaderSettings,
    palette: ReaderPalette,
    isChromeVisible: Boolean = false,
    oneTapTranslateActive: Boolean,
    activeSelection: TappedWordSelection?,
    wordMemoryMap: Map<String, WordMemoryEntry>,
    characterHighlightMap: Map<String, CharacterHighlightStyle> = emptyMap(),
    currentChapterDigest: ChapterDigestEntity? = null,
    audioHighlight: Triple<Int, Int, Int>? = null, // (blockIndex, wordStartInBlock, wordEndInBlock)
    bilingualPeekMode: Boolean = false,
    bilingualShowAllSubtitles: Boolean = false,
    openCurtainBlocks: Set<Int> = emptySet(),
    editedBlockIndices: Set<Int> = emptySet(),
    curtainOfflineTranslations: Map<Int, String> = emptyMap(),
    translatingCurtainBlock: Int? = null,
    chapterHighlights: Map<Int, QuoteHighlightEntity> = emptyMap(),
    nextBookInSeries: BookEntity?,
    bookRating: Int = 0,
    onRateBook: (Int) -> Unit = {},
    pageTurnCommand: Int,
    onPositionChanged: (chapterIndex: Int, pageInChapter: Int, totalPages: Int, charOffset: Int) -> Unit,
    onVisibleBlocksChanged: (List<Int>) -> Unit = {},
    onRequestChapter: (newChapterIndex: Int, startFromEnd: Boolean) -> Unit,
    onWordTapped: (blockId: String, rawText: String, charOffset: Int, tapYFraction: Float, sourceText: String?) -> Unit,
    onPhraseRangeSelected: (blockId: String, rawText: String, startOffset: Int, endOffset: Int, tapYFraction: Float) -> Unit,
    onToggleCurtain: (blockIndex: Int) -> Unit = {},
    onTranslateCurtainOffline: (blockIndex: Int, text: String) -> Unit = { _, _ -> },
    onOpenParagraphRepair: (blockIndex: Int, currentText: String, sourceText: String?) -> Unit = { _, _, _ -> },
    onOpenParagraphHighlight: (blockIndex: Int, currentText: String, charOffset: Int) -> Unit = { _, _, _ -> },
    onToggleSubtitles: () -> Unit = {},
    onExitPeekMode: () -> Unit = {},
    onFootnoteTapped: (refId: String) -> Unit,
    onToggleChrome: () -> Unit,
    onHideChrome: () -> Unit = onToggleChrome,
    onDismissTranslation: () -> Unit,
    onOpenCompanion: () -> Unit = {},
    onOpenNextBookInSeries: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeChapterIdx = chapterIndex.coerceIn(0, (document.chapters.size - 1).coerceAtLeast(0))
    val chapter = document.chapters.getOrNull(safeChapterIdx) ?: return

    if (settings.scrollMode) {
        ScrollChapterReaderView(
            document = document,
            chapterIndex = safeChapterIdx,
            targetCharOffset = targetCharOffset,
            settings = settings,
            palette = palette,
            isChromeVisible = isChromeVisible,
            oneTapTranslateActive = oneTapTranslateActive,
            activeSelection = activeSelection,
            wordMemoryMap = wordMemoryMap,
            characterHighlightMap = characterHighlightMap,
            currentChapterDigest = currentChapterDigest,
            audioHighlight = audioHighlight,
            bilingualPeekMode = bilingualPeekMode,
            bilingualShowAllSubtitles = bilingualShowAllSubtitles,
            openCurtainBlocks = openCurtainBlocks,
            editedBlockIndices = editedBlockIndices,
            curtainOfflineTranslations = curtainOfflineTranslations,
            translatingCurtainBlock = translatingCurtainBlock,
            chapterHighlights = chapterHighlights,
            nextBookInSeries = nextBookInSeries,
            bookRating = bookRating,
            onRateBook = onRateBook,
            onPositionChanged = onPositionChanged,
            onVisibleBlocksChanged = onVisibleBlocksChanged,
            onRequestChapter = onRequestChapter,
            onWordTapped = onWordTapped,
            onPhraseRangeSelected = onPhraseRangeSelected,
            onToggleCurtain = onToggleCurtain,
            onTranslateCurtainOffline = onTranslateCurtainOffline,
            onOpenParagraphRepair = onOpenParagraphRepair,
            onOpenParagraphHighlight = onOpenParagraphHighlight,
            onToggleSubtitles = onToggleSubtitles,
            onExitPeekMode = onExitPeekMode,
            onFootnoteTapped = onFootnoteTapped,
            onToggleChrome = onToggleChrome,
            onHideChrome = onHideChrome,
            onDismissTranslation = onDismissTranslation,
            onOpenCompanion = onOpenCompanion,
            onOpenNextBookInSeries = onOpenNextBookInSeries,
            modifier = modifier
        )
        return
    }

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    var viewportTopY by remember { mutableFloatStateOf(0f) }
    var viewportHeightPx by remember { mutableFloatStateOf(1f) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .onGloballyPositioned { coords ->
                viewportTopY = coords.positionInRoot().y
                viewportHeightPx = coords.size.height.toFloat().coerceAtLeast(1f)
            }
    ) {
        val hMarginPx = with(density) { settings.horizontalMarginDp.dp.roundToPx() }
        val topHeaderPx = with(density) { 42.dp.roundToPx() }
        val bottomFooterPx = with(density) { 42.dp.roundToPx() }
        val peekStripPx = if (bilingualPeekMode) with(density) { 46.dp.roundToPx() } else 0
        val peekRailPx = if (bilingualPeekMode) with(density) { 14.dp.roundToPx() } else 0
        val safeBottomBufferPx = with(density) { 20.dp.roundToPx() }
        val pageWidthPx = (constraints.maxWidth - hMarginPx * 2 - peekRailPx).coerceAtLeast(100)
        val pageHeightPx = (constraints.maxHeight - topHeaderPx - bottomFooterPx - peekStripPx - safeBottomBufferPx)
            .coerceAtLeast(160)

        val activeCharMapForPaging = remember(settings.highlightCharacterNames, characterHighlightMap) {
            if (settings.highlightCharacterNames) characterHighlightMap else emptyMap()
        }

        val pages = remember(
            chapter,
            pageWidthPx,
            pageHeightPx,
            bilingualPeekMode,
            settings.font,
            settings.fontSizeSp,
            settings.lineHeightMultiplier,
            settings.justifyText,
            palette.isDark,
            activeCharMapForPaging
        ) {
            TextPaginator.paginateChapter(
                chapter = chapter,
                textMeasurer = textMeasurer,
                settings = settings,
                palette = palette,
                pageWidthPx = pageWidthPx,
                pageHeightPx = pageHeightPx,
                density = density.density,
                characterHighlightMap = activeCharMapForPaging
            )
        }

        var currentPageIdx by remember(safeChapterIdx, pages.size) {
            val initial = if (targetCharOffset < 0) {
                (pages.size - 1).coerceAtLeast(0)
            } else {
                pages.indexOfLast { it.chapterCharStart <= targetCharOffset }.coerceAtLeast(0)
            }
            mutableIntStateOf(initial.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))
        }
        var pageDirection by remember { mutableIntStateOf(1) }

        val currentPage = pages.getOrNull(currentPageIdx) ?: pages.first()

        fun goNextPage() {
            if (isChromeVisible) onHideChrome()
            onDismissTranslation()
            pageDirection = 1
            if (currentPageIdx + 1 < pages.size) {
                currentPageIdx++
            } else if (safeChapterIdx + 1 < document.chapters.size) {
                onRequestChapter(safeChapterIdx + 1, false)
            }
        }

        fun goPrevPage() {
            if (isChromeVisible) onHideChrome()
            onDismissTranslation()
            pageDirection = -1
            if (currentPageIdx > 0) {
                currentPageIdx--
            } else if (safeChapterIdx > 0) {
                onRequestChapter(safeChapterIdx - 1, true)
            }
        }

        // Handle hardware volume key paging signals
        var lastHandledCommand by remember { mutableIntStateOf(pageTurnCommand) }
        LaunchedEffect(pageTurnCommand) {
            if (pageTurnCommand != lastHandledCommand) {
                val diff = pageTurnCommand - lastHandledCommand
                lastHandledCommand = pageTurnCommand
                if (diff > 0) goNextPage() else if (diff < 0) goPrevPage()
            }
        }

        LaunchedEffect(safeChapterIdx, currentPageIdx, pages.size, currentPage) {
            onPositionChanged(
                safeChapterIdx,
                currentPageIdx,
                pages.size,
                currentPage.chapterCharStart
            )
            val visibleBlocks = currentPage.items
                .filterIsInstance<PageItem.TextBlock>()
                .map { it.blockIndex }
                .filter { it >= 0 }
                .distinct()
            onVisibleBlocksChanged(visibleBlocks)
        }

        // Auto-turn page cleanly whenever Immersion Audio karaoke crosses a page boundary!
        LaunchedEffect(audioHighlight, pages) {
            if (audioHighlight != null) {
                val (aBlk, aStart, _) = audioHighlight
                val targetIdx = pages.indexOfFirst { pg ->
                    pg.items.any { item ->
                        item is PageItem.TextBlock &&
                            item.blockIndex == aBlk &&
                            aStart in item.blockCharOffset..(item.blockCharOffset + item.rawText.length)
                    }
                }
                if (targetIdx >= 0 && targetIdx != currentPageIdx) {
                    pageDirection = if (targetIdx > currentPageIdx) 1 else -1
                    currentPageIdx = targetIdx
                }
            }
        }

        var dragAccumulator by remember { mutableFloatStateOf(0f) }
        val swipeThresholdPx = with(density) { 52.dp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(safeChapterIdx, currentPageIdx, pages.size) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragAccumulator = 0f },
                        onHorizontalDrag = { _, dragAmount -> dragAccumulator += dragAmount },
                        onDragEnd = {
                            if (dragAccumulator < -swipeThresholdPx) {
                                goNextPage()
                            } else if (dragAccumulator > swipeThresholdPx) {
                                goPrevPage()
                            }
                            dragAccumulator = 0f
                        },
                        onDragCancel = { dragAccumulator = 0f }
                    )
                }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Subtle top chapter running header (tap toggles chrome)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clickable { onToggleChrome() }
                        .padding(horizontal = settings.horizontalMarginDp.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = chapter.title,
                        fontSize = 11.5.sp,
                        color = palette.secondaryText.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (oneTapTranslateActive) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (document.language.equals("ru", ignoreCase = true)) "1-tap Dict" else "1-tap EN->RU",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.accent.copy(alpha = 0.85f)
                        )
                    }
                }

                // Non-overlapping docked Peek & Edit control strip (sits cleanly below header, never covers chapter heading)
                AnimatedVisibility(
                    visible = bilingualPeekMode,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    BilingualPeekDockedStrip(
                        showAllSubtitles = bilingualShowAllSubtitles,
                        palette = palette,
                        onToggleSubtitles = onToggleSubtitles,
                        onExitPeekMode = onExitPeekMode,
                        modifier = Modifier.padding(
                            start = settings.horizontalMarginDp.dp,
                            end = settings.horizontalMarginDp.dp,
                            bottom = 6.dp
                        )
                    )
                }

                // Page body content
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .pointerInput(oneTapTranslateActive, activeSelection, isChromeVisible) {
                            detectTapGestures { offset ->
                                if (isChromeVisible) {
                                    onHideChrome()
                                    return@detectTapGestures
                                }
                                if (activeSelection != null) {
                                    onDismissTranslation()
                                    return@detectTapGestures
                                }
                                val width = size.width.toFloat().coerceAtLeast(1f)
                                val edgeRatio = if (oneTapTranslateActive) 0.11f else 0.28f
                                when {
                                    offset.x < width * edgeRatio -> goPrevPage()
                                    offset.x > width * (1f - edgeRatio) -> goNextPage()
                                    else -> onToggleChrome()
                                }
                            }
                        }
                        .padding(horizontal = settings.horizontalMarginDp.dp)
                ) {
                    AnimatedContent(
                        targetState = Triple(safeChapterIdx, currentPageIdx, currentPage),
                        transitionSpec = {
                            val dir = if (pageDirection >= 0) 1 else -1
                            (slideInHorizontally(
                                animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
                                initialOffsetX = { fullWidth -> dir * (fullWidth / 5) }
                            ) + fadeIn(tween(115)))
                                .togetherWith(
                                    slideOutHorizontally(
                                        animationSpec = tween(durationMillis = 135, easing = FastOutSlowInEasing),
                                        targetOffsetX = { fullWidth -> -dir * (fullWidth / 6) }
                                    ) + fadeOut(tween(100))
                                )
                        },
                        label = "reader_page_turn"
                    ) { (animChIdx, animPageIdx, animPage) ->
                        val isFinalPageOfBook = animChIdx == document.chapters.lastIndex && animPageIdx == pages.lastIndex
                        val pageScrollModifier = if (bilingualPeekMode || settings.showChapterIntroCard || settings.showChapterDebriefCard || isFinalPageOfBook) {
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        } else {
                            Modifier.fillMaxSize()
                        }
                        Column(modifier = pageScrollModifier) {
                            if (animPageIdx == 0 && settings.showChapterIntroCard && currentChapterDigest != null) {
                                ChapterIntroPulseCard(
                                    digest = currentChapterDigest,
                                    characterHighlightMap = characterHighlightMap,
                                    palette = palette,
                                    onOpenCompanion = onOpenCompanion
                                )
                                Spacer(Modifier.height(10.dp))
                            }

                            animPage.items.forEach { item ->
                                RenderPageItem(
                                    item = item,
                                    palette = palette,
                                    isChromeVisible = isChromeVisible,
                                    oneTapTranslateActive = oneTapTranslateActive,
                                    activeSelection = activeSelection,
                                    wordMemoryMap = wordMemoryMap,
                                    wordTierMode = if (settings.highlightLearningWords) settings.wordTierMode else WordTierHighlightMode.OFF,
                                    characterHighlightMap = characterHighlightMap,
                                    showCharacterHighlights = settings.highlightCharacterNames,
                                    audioHighlight = audioHighlight,
                                    bilingualPeekMode = bilingualPeekMode,
                                    bilingualShowAllSubtitles = bilingualShowAllSubtitles,
                                    openCurtainBlocks = openCurtainBlocks,
                                    editedBlockIndices = editedBlockIndices,
                                    curtainOfflineTranslations = curtainOfflineTranslations,
                                    translatingCurtainBlock = translatingCurtainBlock,
                                    chapterHighlights = chapterHighlights,
                                    highlightLearningWords = settings.highlightLearningWords && document.language.equals("en", true),
                                    viewportTopY = viewportTopY,
                                    viewportHeightPx = viewportHeightPx,
                                    onWordTapped = { id, raw, off, yFrac, src ->
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onWordTapped(id, raw, off, yFrac, src)
                                    },
                                    onPhraseRangeSelected = onPhraseRangeSelected,
                                    onToggleCurtain = onToggleCurtain,
                                    onTranslateCurtainOffline = onTranslateCurtainOffline,
                                    onOpenParagraphRepair = onOpenParagraphRepair,
                                    onOpenParagraphHighlight = onOpenParagraphHighlight,
                                    onFootnoteTapped = onFootnoteTapped,
                                    onHideChrome = onHideChrome,
                                    onDismissTranslation = onDismissTranslation,
                                    onPlainAreaTap = {
                                        if (isChromeVisible) onHideChrome()
                                        else if (activeSelection != null) onDismissTranslation()
                                        else onToggleChrome()
                                    }
                                )
                            }

                            if (animPageIdx == pages.lastIndex && settings.showChapterDebriefCard && currentChapterDigest != null) {
                                Spacer(Modifier.height(14.dp))
                                ChapterDebriefEndCard(
                                    digest = currentChapterDigest,
                                    palette = palette,
                                    onOpenCompanion = onOpenCompanion
                                )
                            }

                            // End-of-book quick rating + next-in-series prompt on final page
                            val isFinalPage = animChIdx == document.chapters.lastIndex && animPageIdx == pages.lastIndex
                            if (isFinalPage) {
                                Spacer(Modifier.height(18.dp))
                                EndOfBookRatingBanner(
                                    rating = bookRating,
                                    palette = palette,
                                    onRate = onRateBook
                                )
                                if (nextBookInSeries != null) {
                                    Spacer(Modifier.height(14.dp))
                                    NextInSeriesBanner(
                                        nextBook = nextBookInSeries,
                                        palette = palette,
                                        onOpen = { onOpenNextBookInSeries(nextBookInSeries.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Subtle bottom progress footer (tap toggles chrome)
                val charsBefore = document.chapters.take(safeChapterIdx).sumOf { it.estimatedCharCount }
                val bookPct = (((charsBefore + currentPage.chapterCharStart).toFloat() /
                    document.totalEstimatedChars.coerceAtLeast(1)) * 100f).roundToInt().coerceIn(0, 100)

                val pagesRemainingInChapter = (pages.size - 1 - currentPageIdx).coerceAtLeast(0)
                val chapterRemainingChars = (chapter.estimatedCharCount - currentPage.chapterCharStart).coerceAtLeast(0)
                val minsLeftInChapter = (chapterRemainingChars / 1350f).roundToInt().coerceAtLeast(1)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clickable { onToggleChrome() }
                        .padding(horizontal = settings.horizontalMarginDp.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (activeSelection == null && audioHighlight == null) {
                        Text(
                            text = if (pagesRemainingInChapter > 0) {
                                "p. ${currentPageIdx + 1} / ${pages.size} · ~${minsLeftInChapter}m in ch."
                            } else {
                                "p. ${currentPageIdx + 1} / ${pages.size}"
                            },
                            fontSize = 11.5.sp,
                            color = palette.secondaryText.copy(alpha = 0.8f)
                        )
                        Text(
                            text = "$bookPct%",
                            fontSize = 11.5.sp,
                            color = palette.secondaryText.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            // Narrow invisible edge zones for reliable 1-thumb paging even over wide paragraphs
            val edgeWidth = if (bilingualPeekMode) 14.dp else 20.dp
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight(0.76f)
                    .width(edgeWidth)
                    .clickable { goPrevPage() }
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight(0.76f)
                    .width(edgeWidth)
                    .clickable { goNextPage() }
            )
        }
    }
}

@Composable
private fun ScrollChapterReaderView(
    document: BookDocument,
    chapterIndex: Int,
    targetCharOffset: Int,
    settings: ReaderSettings,
    palette: ReaderPalette,
    isChromeVisible: Boolean,
    oneTapTranslateActive: Boolean,
    activeSelection: TappedWordSelection?,
    wordMemoryMap: Map<String, WordMemoryEntry>,
    characterHighlightMap: Map<String, CharacterHighlightStyle> = emptyMap(),
    currentChapterDigest: ChapterDigestEntity? = null,
    audioHighlight: Triple<Int, Int, Int>? = null,
    bilingualPeekMode: Boolean = false,
    bilingualShowAllSubtitles: Boolean = false,
    openCurtainBlocks: Set<Int> = emptySet(),
    editedBlockIndices: Set<Int> = emptySet(),
    curtainOfflineTranslations: Map<Int, String> = emptyMap(),
    translatingCurtainBlock: Int? = null,
    chapterHighlights: Map<Int, QuoteHighlightEntity> = emptyMap(),
    nextBookInSeries: BookEntity?,
    bookRating: Int = 0,
    onRateBook: (Int) -> Unit = {},
    onPositionChanged: (Int, Int, Int, Int) -> Unit,
    onVisibleBlocksChanged: (List<Int>) -> Unit = {},
    onRequestChapter: (Int, Boolean) -> Unit,
    onWordTapped: (String, String, Int, Float, String?) -> Unit,
    onPhraseRangeSelected: (String, String, Int, Int, Float) -> Unit,
    onToggleCurtain: (Int) -> Unit = {},
    onTranslateCurtainOffline: (Int, String) -> Unit = { _, _ -> },
    onOpenParagraphRepair: (Int, String, String?) -> Unit = { _, _, _ -> },
    onOpenParagraphHighlight: (Int, String, Int) -> Unit = { _, _, _ -> },
    onToggleSubtitles: () -> Unit = {},
    onExitPeekMode: () -> Unit = {},
    onFootnoteTapped: (String) -> Unit,
    onToggleChrome: () -> Unit,
    onHideChrome: () -> Unit,
    onDismissTranslation: () -> Unit,
    onOpenCompanion: () -> Unit = {},
    onOpenNextBookInSeries: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val chapter = document.chapters.getOrNull(chapterIndex) ?: return
    val fontFamily = settings.font.toFontFamily()
    val bodyStyle = androidx.compose.ui.text.TextStyle(
        fontFamily = fontFamily,
        fontSize = settings.fontSizeSp.sp,
        lineHeight = (settings.fontSizeSp * settings.lineHeightMultiplier).sp,
        color = palette.text
    )
    val headingStyle = androidx.compose.ui.text.TextStyle(
        fontFamily = fontFamily,
        fontSize = (settings.fontSizeSp * 1.32f).sp,
        lineHeight = (settings.fontSizeSp * 1.32f * 1.3f).sp,
        fontWeight = FontWeight.SemiBold,
        color = palette.text
    )

    val scrollItems = remember(chapter, settings, palette.isDark) {
        var cursor = 0
        chapter.blocks.mapIndexed { idx, block ->
            val start = cursor
            when (block) {
                is DocBlock.Heading -> {
                    cursor += block.text.length + 2
                    PageItem.TextBlock(
                        id = "sc_${chapter.index}_$idx",
                        annotated = AnnotatedString(block.text),
                        rawText = block.text,
                        textStyle = headingStyle,
                        chapterCharStart = start,
                        isHeading = true,
                        topPaddingPx = 28,
                        bottomPaddingPx = 18,
                        blockIndex = idx
                    )
                }
                is DocBlock.Paragraph -> {
                    cursor += block.text.length + 1
                    PageItem.TextBlock(
                        id = "sc_${chapter.index}_$idx",
                        annotated = TextPaginator.buildStyledText(
                            block.text,
                            block.spans,
                            palette.accent,
                            indentFirstLine = !block.isFirstAfterHeading
                        ),
                        rawText = block.text,
                        textStyle = bodyStyle,
                        chapterCharStart = start,
                        bottomPaddingPx = 18,
                        footnoteRefs = block.spans.filter { it.style == com.bookphone.app.data.parser.InlineStyle.FOOTNOTE_REF },
                        blockIndex = idx,
                        sourceText = block.sourceText
                    )
                }
                is DocBlock.Quote -> {
                    val full = if (!block.attribution.isNullOrBlank()) "${block.text}\n- ${block.attribution}" else block.text
                    cursor += full.length + 2
                    PageItem.TextBlock(
                        id = "sc_${chapter.index}_$idx",
                        annotated = AnnotatedString(full),
                        rawText = full,
                        textStyle = bodyStyle.copy(
                            color = palette.secondaryText,
                            fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                        ),
                        chapterCharStart = start,
                        isQuote = true,
                        topPaddingPx = 14,
                        bottomPaddingPx = 14,
                        blockIndex = idx
                    )
                }
                is DocBlock.Poem -> {
                    val joined = block.lines.joinToString("\n")
                    cursor += joined.length + 2
                    PageItem.TextBlock(
                        id = "sc_${chapter.index}_$idx",
                        annotated = AnnotatedString(joined),
                        rawText = joined,
                        textStyle = bodyStyle.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                        chapterCharStart = start,
                        isQuote = true,
                        topPaddingPx = 14,
                        bottomPaddingPx = 14,
                        blockIndex = idx
                    )
                }
                is DocBlock.Image -> {
                    cursor += 200
                    PageItem.ImageBlock("sc_img_${chapter.index}_$idx", block.bytes, block.caption, start)
                }
                is DocBlock.Divider -> {
                    cursor += 20
                    PageItem.DividerBlock("sc_div_${chapter.index}_$idx", start)
                }
            }
        }
    }

    var scrollViewportTopY by remember { mutableFloatStateOf(0f) }
    var scrollViewportHeightPx by remember { mutableFloatStateOf(1f) }
    val scrollHaptics = LocalHapticFeedback.current

    val initialScrollIdx = remember(chapterIndex, scrollItems.size) {
        if (targetCharOffset < 0) {
            (scrollItems.size - 1).coerceAtLeast(0)
        } else {
            scrollItems.indexOfLast {
                val cs = when (it) {
                    is PageItem.TextBlock -> it.chapterCharStart
                    is PageItem.ImageBlock -> it.chapterCharStart
                    is PageItem.DividerBlock -> it.chapterCharStart
                }
                cs <= targetCharOffset
            }.coerceAtLeast(0)
        }
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialScrollIdx)

    // Auto-hide top/bottom chrome smoothly as soon as the user starts scrolling!
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress && isChromeVisible) {
            onHideChrome()
        }
    }

    // Track real scroll position & visible blocks in chapter
    LaunchedEffect(chapterIndex, listState.firstVisibleItemIndex, scrollItems.size) {
        val firstIdx = listState.firstVisibleItemIndex.coerceIn(0, (scrollItems.size - 1).coerceAtLeast(0))
        val firstItem = scrollItems.getOrNull(firstIdx)
        val charStart = when (firstItem) {
            is PageItem.TextBlock -> firstItem.chapterCharStart
            is PageItem.ImageBlock -> firstItem.chapterCharStart
            is PageItem.DividerBlock -> firstItem.chapterCharStart
            null -> 0
        }
        onPositionChanged(chapterIndex, firstIdx, scrollItems.size.coerceAtLeast(1), charStart)
        val visibleBlocks = listState.layoutInfo.visibleItemsInfo
            .mapNotNull { info -> (scrollItems.getOrNull(info.index) as? PageItem.TextBlock)?.blockIndex }
            .filter { it >= 0 }
            .distinct()
            .ifEmpty { chapter.blocks.indices.drop(firstIdx).take(8).toList() }
        onVisibleBlocksChanged(visibleBlocks)
    }

    val charsBefore = remember(document, chapterIndex) {
        document.chapters.take(chapterIndex).sumOf { it.estimatedCharCount }
    }
    val currentScrollChar = when (val item = scrollItems.getOrNull(listState.firstVisibleItemIndex)) {
        is PageItem.TextBlock -> item.chapterCharStart
        is PageItem.ImageBlock -> item.chapterCharStart
        is PageItem.DividerBlock -> item.chapterCharStart
        null -> 0
    }
    val bookPct = (((charsBefore + currentScrollChar).toFloat() /
        document.totalEstimatedChars.coerceAtLeast(1)) * 100f).roundToInt().coerceIn(0, 100)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        // Dedicated non-overlapping top running header (1-tap toggles chrome cleanly!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clickable { onToggleChrome() }
                .padding(horizontal = settings.horizontalMarginDp.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = chapter.title,
                fontSize = 11.5.sp,
                color = palette.secondaryText.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (oneTapTranslateActive) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (document.language.equals("ru", ignoreCase = true)) "1-tap Dict" else "1-tap EN->RU",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.accent.copy(alpha = 0.85f)
                )
            }
        }

        AnimatedVisibility(
            visible = bilingualPeekMode,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            BilingualPeekDockedStrip(
                showAllSubtitles = bilingualShowAllSubtitles,
                palette = palette,
                onToggleSubtitles = onToggleSubtitles,
                onExitPeekMode = onExitPeekMode,
                modifier = Modifier.padding(
                    start = settings.horizontalMarginDp.dp,
                    end = settings.horizontalMarginDp.dp,
                    top = 2.dp,
                    bottom = 6.dp
                )
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .pointerInput(isChromeVisible, activeSelection) {
                    detectTapGestures {
                        when {
                            isChromeVisible -> onHideChrome()
                            activeSelection != null -> onDismissTranslation()
                            else -> onToggleChrome()
                        }
                    }
                }
                .onGloballyPositioned { coords ->
                    scrollViewportTopY = coords.positionInRoot().y
                    scrollViewportHeightPx = coords.size.height.toFloat().coerceAtLeast(1f)
                },
            contentPadding = PaddingValues(
                start = settings.horizontalMarginDp.dp,
                end = settings.horizontalMarginDp.dp,
                top = 8.dp,
                bottom = 84.dp
            )
        ) {
            if (settings.showChapterIntroCard && currentChapterDigest != null) {
                item(key = "chapter_intro_pulse_${chapterIndex}") {
                    ChapterIntroPulseCard(
                        digest = currentChapterDigest,
                        characterHighlightMap = characterHighlightMap,
                        palette = palette,
                        onOpenCompanion = onOpenCompanion
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }

            items(scrollItems, key = {
                when (it) {
                    is PageItem.TextBlock -> it.id
                    is PageItem.ImageBlock -> it.id
                    is PageItem.DividerBlock -> it.id
                }
            }) { item ->
                RenderPageItem(
                    item = item,
                    palette = palette,
                    isChromeVisible = isChromeVisible,
                    oneTapTranslateActive = oneTapTranslateActive,
                    activeSelection = activeSelection,
                    wordMemoryMap = wordMemoryMap,
                    wordTierMode = if (settings.highlightLearningWords) settings.wordTierMode else WordTierHighlightMode.OFF,
                    characterHighlightMap = characterHighlightMap,
                    showCharacterHighlights = settings.highlightCharacterNames,
                    audioHighlight = audioHighlight,
                    bilingualPeekMode = bilingualPeekMode,
                    bilingualShowAllSubtitles = bilingualShowAllSubtitles,
                    openCurtainBlocks = openCurtainBlocks,
                    editedBlockIndices = editedBlockIndices,
                    curtainOfflineTranslations = curtainOfflineTranslations,
                    translatingCurtainBlock = translatingCurtainBlock,
                    chapterHighlights = chapterHighlights,
                    highlightLearningWords = settings.highlightLearningWords && document.language.equals("en", true),
                    viewportTopY = scrollViewportTopY,
                    viewportHeightPx = scrollViewportHeightPx,
                    onWordTapped = { id, raw, off, yFrac, src ->
                        scrollHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onWordTapped(id, raw, off, yFrac, src)
                    },
                    onPhraseRangeSelected = onPhraseRangeSelected,
                    onToggleCurtain = onToggleCurtain,
                    onTranslateCurtainOffline = onTranslateCurtainOffline,
                    onOpenParagraphRepair = onOpenParagraphRepair,
                    onOpenParagraphHighlight = onOpenParagraphHighlight,
                    onFootnoteTapped = onFootnoteTapped,
                    onHideChrome = onHideChrome,
                    onDismissTranslation = onDismissTranslation,
                    onPlainAreaTap = {
                        if (isChromeVisible) onHideChrome()
                        else if (activeSelection != null) onDismissTranslation()
                        else onToggleChrome()
                    }
                )
            }

            if (settings.showChapterDebriefCard && currentChapterDigest != null) {
                item(key = "chapter_debrief_${chapterIndex}") {
                    Spacer(Modifier.height(16.dp))
                    ChapterDebriefEndCard(
                        digest = currentChapterDigest,
                        palette = palette,
                        onOpenCompanion = onOpenCompanion
                    )
                }
            }

            item {
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (chapterIndex > 0) {
                        OutlinedButton(
                            onClick = { onRequestChapter(chapterIndex - 1, false) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Prev chapter")
                        }
                    }
                    if (chapterIndex + 1 < document.chapters.size) {
                        Button(
                            onClick = { onRequestChapter(chapterIndex + 1, false) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Next chapter")
                        }
                    }
                }
                if (chapterIndex == document.chapters.lastIndex) {
                    Spacer(Modifier.height(16.dp))
                    EndOfBookRatingBanner(
                        rating = bookRating,
                        palette = palette,
                        onRate = onRateBook
                    )
                    if (nextBookInSeries != null) {
                        Spacer(Modifier.height(14.dp))
                        NextInSeriesBanner(
                            nextBook = nextBookInSeries,
                            palette = palette,
                            onOpen = { onOpenNextBookInSeries(nextBookInSeries.id) }
                        )
                    }
                }
            }
        }

        // Dedicated non-overlapping bottom progress footer (clean breathing room + 1-tap menu toggle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clickable { onToggleChrome() }
                .padding(horizontal = settings.horizontalMarginDp.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (activeSelection == null && audioHighlight == null) {
                Text(
                    text = "Ch. ${chapterIndex + 1} / ${document.chapters.size}",
                    fontSize = 11.5.sp,
                    color = palette.secondaryText.copy(alpha = 0.78f)
                )
                Text(
                    text = "$bookPct%",
                    fontSize = 11.5.sp,
                    color = palette.secondaryText.copy(alpha = 0.78f)
                )
            }
        }
    }
}

internal data class TierUnderlineSpan(
    val start: Int,
    val end: Int,
    val tier: WordLookupTier,
    val isSavedLearning: Boolean
)

@Composable
private fun RenderPageItem(
    item: PageItem,
    palette: ReaderPalette,
    isChromeVisible: Boolean = false,
    oneTapTranslateActive: Boolean,
    activeSelection: TappedWordSelection?,
    wordMemoryMap: Map<String, WordMemoryEntry>,
    wordTierMode: WordTierHighlightMode = WordTierHighlightMode.UNDERLINE,
    characterHighlightMap: Map<String, CharacterHighlightStyle> = emptyMap(),
    showCharacterHighlights: Boolean = true,
    audioHighlight: Triple<Int, Int, Int>? = null,
    bilingualPeekMode: Boolean = false,
    bilingualShowAllSubtitles: Boolean = false,
    openCurtainBlocks: Set<Int> = emptySet(),
    editedBlockIndices: Set<Int> = emptySet(),
    curtainOfflineTranslations: Map<Int, String> = emptyMap(),
    translatingCurtainBlock: Int? = null,
    chapterHighlights: Map<Int, QuoteHighlightEntity> = emptyMap(),
    highlightLearningWords: Boolean,
    viewportTopY: Float,
    viewportHeightPx: Float,
    onWordTapped: (String, String, Int, Float, String?) -> Unit,
    onPhraseRangeSelected: (String, String, Int, Int, Float) -> Unit,
    onToggleCurtain: (Int) -> Unit = {},
    onTranslateCurtainOffline: (Int, String) -> Unit = { _, _ -> },
    onOpenParagraphRepair: (Int, String, String?) -> Unit = { _, _, _ -> },
    onOpenParagraphHighlight: (Int, String, Int) -> Unit = { _, _, _ -> },
    onFootnoteTapped: (String) -> Unit,
    onHideChrome: () -> Unit = {},
    onDismissTranslation: () -> Unit = {},
    onPlainAreaTap: () -> Unit
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val currentChromeVisible by rememberUpdatedState(isChromeVisible)
    val currentActiveSelection by rememberUpdatedState(activeSelection)
    when (item) {
        is PageItem.TextBlock -> {
            val topDp = with(density) { item.topPaddingPx.toDp() }
            val bottomDp = with(density) { item.bottomPaddingPx.toDp() }

            val renderData = remember(
                item.annotated,
                item.rawText,
                item.isHeading,
                item.blockIndex,
                item.blockCharOffset,
                item.id,
                activeSelection,
                audioHighlight,
                wordMemoryMap,
                wordTierMode,
                characterHighlightMap,
                showCharacterHighlights,
                highlightLearningWords,
                palette.highlightWord,
                palette.accent,
                palette.isDark
            ) {
                buildStyledParagraphRenderData(
                    baseAnnotated = item.annotated,
                    rawText = item.rawText,
                    isHeading = item.isHeading,
                    blockIndex = item.blockIndex,
                    blockCharOffset = item.blockCharOffset,
                    itemId = item.id,
                    activeSelection = activeSelection,
                    audioHighlight = audioHighlight,
                    wordMemoryMap = wordMemoryMap,
                    wordTierMode = wordTierMode,
                    highlightLearningWords = highlightLearningWords,
                    characterHighlightMap = characterHighlightMap,
                    showCharacterHighlights = showCharacterHighlights,
                    highlightWordColor = palette.highlightWord,
                    accentColor = palette.accent,
                    isDark = palette.isDark
                )
            }
            val displayAnnotated = renderData.displayAnnotated
            val tierSpans = renderData.tierSpans
            val characterDotSpans = renderData.characterDotSpans
            val currentDispToRaw by rememberUpdatedState(renderData.dispToRaw)

            val dotPlaceholder = remember(item.textStyle.fontSize) {
                val sp = if (item.textStyle.fontSize.isSp) item.textStyle.fontSize.value else 19f
                characterDotPlaceholder(sp)
            }
            // Width-only inline spacer reserves exact horizontal room for each leading dot;
            // the visible circles are drawn in drawBehind with TextAlign.Justify compensation.
            val inlineContentMap = remember(characterDotSpans.isNotEmpty(), dotPlaceholder) {
                if (characterDotSpans.isEmpty()) {
                    emptyMap()
                } else {
                    mapOf(CHAR_DOT_INLINE_ID to InlineTextContent(dotPlaceholder) { })
                }
            }

            var layoutResult by remember(item.id) { mutableStateOf<TextLayoutResult?>(null) }
            var blockTopY by remember(item.id) { mutableFloatStateOf(0f) }

            val canPeekParagraph = bilingualPeekMode && !item.isHeading && item.blockIndex >= 0
            val isCurtainOpen = canPeekParagraph && (item.blockIndex in openCurtainBlocks)
            val isEdited = item.blockIndex >= 0 && (item.blockIndex in editedBlockIndices)
            val blockHighlight = if (!item.isHeading && item.blockIndex >= 0) chapterHighlights[item.blockIndex] else null
            val hlMarker = blockHighlight?.let { HighlightMarkerColor.fromKey(it.colorKey) }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topDp, bottom = bottomDp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .then(
                            if (hlMarker != null) {
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(hlMarker.fillColor(palette.isDark))
                                    .padding(end = 6.dp, top = 3.dp, bottom = 3.dp)
                            } else {
                                Modifier
                            }
                        )
                ) {
                    if (hlMarker != null) {
                        Box(
                            modifier = Modifier
                                .width(12.dp)
                                .fillMaxHeight()
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenParagraphHighlight(item.blockIndex, item.rawText, item.chapterCharStart)
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.5.dp)
                                    .fillMaxHeight()
                                    .background(hlMarker.ribbonColor, RoundedCornerShape(2.dp))
                            )
                        }
                    } else if (canPeekParagraph) {
                        val railColor = when {
                            isCurtainOpen -> palette.accent
                            isEdited -> Color(0xFF2E8B57)
                            !item.sourceText.isNullOrBlank() -> palette.accent.copy(alpha = 0.50f)
                            else -> palette.secondaryText.copy(alpha = 0.25f)
                        }
                        Box(
                            modifier = Modifier
                                .width(14.dp)
                                .fillMaxHeight()
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleCurtain(item.blockIndex)
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(if (isCurtainOpen) 3.dp else 2.dp)
                                    .fillMaxHeight()
                                    .padding(vertical = 3.dp)
                                    .background(railColor, RoundedCornerShape(2.dp))
                            )
                        }
                    } else if (item.isQuote) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(24.dp)
                                .background(palette.accent.copy(alpha = 0.45f), RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.width(12.dp))
                    }

                    BasicText(
                        text = displayAnnotated,
                        style = item.textStyle,
                        inlineContent = inlineContentMap,
                        onTextLayout = { layoutResult = it },
                        modifier = Modifier
                            .weight(1f)
                            .drawBehind {
                                val lr = layoutResult ?: return@drawBehind
                                val layoutText = lr.layoutInput.text.text
                                val textLen = layoutText.length
                                if (textLen <= 0 || (tierSpans.isEmpty() && characterDotSpans.isEmpty()) || textLen != displayAnnotated.length) {
                                    return@drawBehind
                                }
                                val isJustified = item.textStyle.textAlign == TextAlign.Justify
                                val drawSoftWash = wordTierMode == WordTierHighlightMode.UNDERLINE_TINT
                                val padH = 1.6.dp.toPx()
                                val padV = 1.5.dp.toPx()
                                val cornerPx = 4.dp.toPx()

                                if (characterDotSpans.isNotEmpty()) {
                                    val fontSizePx = if (item.textStyle.fontSize.isSp) {
                                        item.textStyle.fontSize.toPx()
                                    } else {
                                        19.sp.toPx()
                                    }
                                    for (dot in characterDotSpans) {
                                        val idx = dot.dispIndex.coerceIn(0, textLen - 1)
                                        val lineIdx = lr.getLineForOffset(idx)
                                        val box = lr.getBoundingBox(idx)
                                        val (dotLeft, dotRight) = computeJustifiedSpanHorizontal(
                                            lr = lr,
                                            text = layoutText,
                                            lineIdx = lineIdx,
                                            startChar = idx,
                                            endCharInclusive = idx,
                                            rawLeft = box.left,
                                            rawRight = box.right,
                                            isJustified = isJustified,
                                            layoutWidth = size.width
                                        )
                                        val boxW = (dotRight - dotLeft).coerceAtLeast(fontSizePx * 0.36f)
                                        val radius = (fontSizePx * 0.145f).coerceAtMost(boxW * 0.34f)
                                        val baseline = lr.getLineBaseline(lineIdx)
                                        val centerY = (baseline - fontSizePx * 0.31f)
                                            .coerceIn(box.top + radius, (box.bottom - radius).coerceAtLeast(box.top + radius))
                                        drawCircle(
                                            color = dot.color.copy(alpha = 0.96f),
                                            radius = radius,
                                            center = Offset(
                                                x = dotLeft + boxW * 0.35f,
                                                y = centerY
                                            )
                                        )
                                    }
                                }

                                for (span in tierSpans) {
                                    val s = span.start.coerceIn(0, textLen - 1)
                                    val e = (span.end - 1).coerceIn(s, textLen - 1)
                                    val lineStart = lr.getLineForOffset(s)
                                    val lineEnd = lr.getLineForOffset(e)
                                    if (lineStart != lineEnd) continue
                                    val boxS = lr.getBoundingBox(s)
                                    val boxE = lr.getBoundingBox(e)
                                    val (spanLeft, spanRight) = computeJustifiedSpanHorizontal(
                                        lr = lr,
                                        text = layoutText,
                                        lineIdx = lineStart,
                                        startChar = s,
                                        endCharInclusive = e,
                                        rawLeft = boxS.left,
                                        rawRight = boxE.right,
                                        isJustified = isJustified,
                                        layoutWidth = size.width
                                    )
                                    val color = span.tier.accentColor(palette.isDark)

                                    // Delicate rounded soft background wash for ALL tracked words (never merges across lines or neighbors!)
                                    if (drawSoftWash) {
                                        val pillTop = (boxS.top + padV).coerceAtMost(boxS.bottom - 2.dp.toPx())
                                        val pillBottom = (boxS.bottom - padV * 0.7f).coerceAtLeast(pillTop + 2.dp.toPx())
                                        val pillLeft = (spanLeft - padH).coerceAtLeast(0f)
                                        val pillRight = (spanRight + padH).coerceAtMost(size.width)
                                        if (pillRight > pillLeft) {
                                            drawRoundRect(
                                                color = span.tier.softTintColor(palette.isDark),
                                                topLeft = Offset(pillLeft, pillTop),
                                                size = Size(pillRight - pillLeft, pillBottom - pillTop),
                                                cornerRadius = CornerRadius(cornerPx, cornerPx)
                                            )
                                        }
                                    }

                                    val strokePx = when (span.tier) {
                                        WordLookupTier.COMMON -> 1.15.dp.toPx()
                                        WordLookupTier.UNCOMMON -> 1.45.dp.toPx()
                                        WordLookupTier.RARE -> 1.65.dp.toPx()
                                        WordLookupTier.EPIC -> 1.85.dp.toPx()
                                        WordLookupTier.LEGENDARY -> 2.05.dp.toPx()
                                        WordLookupTier.MYTHIC -> 2.2.dp.toPx()
                                    }
                                    val alpha = if (span.tier == WordLookupTier.COMMON && !span.isSavedLearning) 0.56f else 0.88f
                                    val y = (boxS.bottom - 1.5.dp.toPx()).coerceAtLeast(boxS.top)
                                    drawLine(
                                        color = color.copy(alpha = alpha),
                                        start = Offset(spanLeft, y),
                                        end = Offset(spanRight, y),
                                        strokeWidth = strokePx,
                                        cap = StrokeCap.Round
                                    )
                                    if (span.tier == WordLookupTier.MYTHIC) {
                                        drawLine(
                                            color = color.copy(alpha = 0.55f),
                                            start = Offset(spanLeft, y + 2.5.dp.toPx()),
                                            end = Offset(spanRight, y + 2.5.dp.toPx()),
                                            strokeWidth = 1.dp.toPx(),
                                            cap = StrokeCap.Round
                                        )
                                    }
                                }
                            }
                            .onGloballyPositioned { coords ->
                                blockTopY = coords.positionInRoot().y
                            }
                            .pointerInput(item.id, oneTapTranslateActive, canPeekParagraph, item.blockIndex, viewportTopY, viewportHeightPx) {
                                detectTapGestures(
                                    onTap = { offset ->
                                        if (currentChromeVisible) {
                                            onHideChrome()
                                            return@detectTapGestures
                                        }
                                        if (currentActiveSelection != null) {
                                            onDismissTranslation()
                                            return@detectTapGestures
                                        }
                                        val lr = layoutResult ?: return@detectTapGestures
                                        val isJustified = item.textStyle.textAlign == TextAlign.Justify
                                        val dispIdx = resolveOffsetForTap(
                                            lr = lr,
                                            text = lr.layoutInput.text.text,
                                            tapOffset = offset,
                                            isJustified = isJustified
                                        )
                                        val d2r = currentDispToRaw
                                        val charIdx = d2r[dispIdx.coerceIn(0, d2r.lastIndex)]
                                        val yFrac = ((blockTopY + offset.y - viewportTopY) / viewportHeightPx.coerceAtLeast(1f))
                                            .coerceIn(0f, 1f)
                                        val noteRef = item.footnoteRefs.firstOrNull { charIdx in it.start..it.end }
                                        if (noteRef?.refId != null) {
                                            onFootnoteTapped(noteRef.refId)
                                            return@detectTapGestures
                                        }
                                        if (oneTapTranslateActive) {
                                            onWordTapped(item.id, item.rawText, charIdx, yFrac, item.sourceText)
                                        } else {
                                            onPlainAreaTap()
                                        }
                                    },
                                    onLongPress = when {
                                        canPeekParagraph -> {
                                            {
                                                if (!currentChromeVisible && currentActiveSelection == null) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onToggleCurtain(item.blockIndex)
                                                }
                                            }
                                        }
                                        !oneTapTranslateActive && !item.isHeading && item.blockIndex >= 0 -> {
                                            {
                                                if (!currentChromeVisible && currentActiveSelection == null) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    onOpenParagraphHighlight(item.blockIndex, item.rawText, item.chapterCharStart)
                                                }
                                            }
                                        }
                                        else -> null
                                    }
                                )
                            }
                            .pointerInput(item.id, isChromeVisible, oneTapTranslateActive, canPeekParagraph, viewportTopY, viewportHeightPx) {
                                if (!oneTapTranslateActive || canPeekParagraph || isChromeVisible) return@pointerInput
                                var dragStartOffset = 0
                                var lastEndOffset = 0
                                var dragYFrac = 0.4f
                                var dragActive = false
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { pos ->
                                        if (currentChromeVisible || currentActiveSelection != null) {
                                            dragActive = false
                                            return@detectDragGesturesAfterLongPress
                                        }
                                        val lr = layoutResult ?: return@detectDragGesturesAfterLongPress
                                        val isJustified = item.textStyle.textAlign == TextAlign.Justify
                                        val d2r = currentDispToRaw
                                        dragActive = true
                                        val dispStart = resolveOffsetForTap(lr, lr.layoutInput.text.text, pos, isJustified)
                                        dragStartOffset = d2r[dispStart.coerceIn(0, d2r.lastIndex)]
                                        lastEndOffset = dragStartOffset
                                        dragYFrac = ((blockTopY + pos.y - viewportTopY) / viewportHeightPx.coerceAtLeast(1f))
                                            .coerceIn(0f, 1f)
                                        onWordTapped(item.id, item.rawText, dragStartOffset, dragYFrac, item.sourceText)
                                    },
                                    onDrag = { change, _ ->
                                        if (!dragActive) return@detectDragGesturesAfterLongPress
                                        val lr = layoutResult ?: return@detectDragGesturesAfterLongPress
                                        val isJustified = item.textStyle.textAlign == TextAlign.Justify
                                        val d2r = currentDispToRaw
                                        val dispCur = resolveOffsetForTap(lr, lr.layoutInput.text.text, change.position, isJustified)
                                        val cur = d2r[dispCur.coerceIn(0, d2r.lastIndex)]
                                        if (cur != lastEndOffset) {
                                            lastEndOffset = cur
                                            onPhraseRangeSelected(item.id, item.rawText, dragStartOffset, cur, dragYFrac)
                                        }
                                    },
                                    onDragEnd = { dragActive = false },
                                    onDragCancel = { dragActive = false }
                                )
                            }
                    )
                }

                // Margin Note badge directly under highlighted paragraph (tap to edit note or open Quote Card)
                if (blockHighlight != null && hlMarker != null && blockHighlight.noteText.isNotBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 5.dp, start = 12.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable {
                                onOpenParagraphHighlight(item.blockIndex, item.rawText, item.chapterCharStart)
                            },
                        shape = RoundedCornerShape(9.dp),
                        color = palette.cardBg.copy(alpha = 0.85f),
                        border = BorderStroke(0.75.dp, hlMarker.ribbonColor.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .size(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(hlMarker.ribbonColor)
                            )
                            Text(
                                text = blockHighlight.noteText,
                                fontSize = 12.5.sp,
                                fontStyle = FontStyle.Italic,
                                lineHeight = 17.5.sp,
                                color = palette.secondaryText,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Press-to-Peek "Original Curtain" drawer directly beneath the paragraph
                AnimatedVisibility(
                    visible = isCurtainOpen,
                    enter = expandVertically(
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                    ) + fadeIn(tween(150)),
                    exit = shrinkVertically(tween(140)) + fadeOut(tween(110))
                ) {
                    OriginalCurtainCard(
                        sourceText = item.sourceText,
                        offlineTranslation = curtainOfflineTranslations[item.blockIndex],
                        isTranslatingOffline = translatingCurtainBlock == item.blockIndex,
                        isEdited = isEdited,
                        palette = palette,
                        onTranslateOffline = { onTranslateCurtainOffline(item.blockIndex, item.rawText) },
                        onOpenRepair = { onOpenParagraphRepair(item.blockIndex, item.rawText, item.sourceText) },
                        onClose = { onToggleCurtain(item.blockIndex) },
                        modifier = Modifier.padding(top = 8.dp, start = if (canPeekParagraph) 14.dp else 0.dp)
                    )
                }

                // Parallel Interlinear Subtitle mode (only when enabled in Peek mode & curtain not expanded)
                if (canPeekParagraph && bilingualShowAllSubtitles && !isCurtainOpen && !item.sourceText.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, start = 14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onToggleCurtain(item.blockIndex) }
                            .padding(vertical = 3.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = item.sourceText,
                            fontFamily = LiterataFontFamily,
                            fontStyle = FontStyle.Italic,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = palette.secondaryText.copy(alpha = 0.86f),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        is PageItem.ImageBlock -> {
            val bitmap = remember(item.id) {
                try {
                    BitmapFactory.decodeByteArray(item.bytes, 0, item.bytes.size)?.asImageBitmap()
                } catch (_: Throwable) {
                    null
                }
            }
            if (bitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = item.caption,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
            }
        }

        is PageItem.DividerBlock -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                HorizontalDivider(
                    modifier = Modifier.width(64.dp),
                    color = palette.secondaryText.copy(alpha = 0.35f)
                )
            }
        }
    }
}

@Composable
private fun BilingualPeekDockedStrip(
    showAllSubtitles: Boolean,
    palette: ReaderPalette,
    onToggleSubtitles: () -> Unit,
    onExitPeekMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.cardBg,
        border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.36f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "Peek · Hold para or tap rail",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (showAllSubtitles) palette.accent.copy(alpha = 0.18f) else palette.background.copy(alpha = 0.7f),
                border = BorderStroke(
                    0.75.dp,
                    if (showAllSubtitles) palette.accent else palette.cardBorder
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleSubtitles)
            ) {
                Text(
                    text = if (showAllSubtitles) "Subtitles ON" else "Subtitles",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (showAllSubtitles) palette.accent else palette.secondaryText,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onExitPeekMode),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Exit Peek Mode",
                    tint = palette.secondaryText,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun OriginalCurtainCard(
    sourceText: String?,
    offlineTranslation: String?,
    isTranslatingOffline: Boolean,
    isEdited: Boolean,
    palette: ReaderPalette,
    onTranslateOffline: () -> Unit,
    onOpenRepair: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = palette.cardBg,
        border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.34f)),
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(3.5.dp)
                    .fillMaxHeight()
                    .background(palette.accent)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (!sourceText.isNullOrBlank()) "ORIGINAL" else "PARAGRAPH PEEK",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = palette.accent
                        )
                        if (isEdited) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFF2E8B57).copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "EDITED",
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF2E8B57),
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = palette.accent.copy(alpha = 0.14f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenRepair)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Refine or Edit",
                                    tint = palette.accent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Refine / Edit",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accent
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onClose),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close curtain",
                                tint = palette.secondaryText,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }

                when {
                    !sourceText.isNullOrBlank() -> {
                        Text(
                            text = sourceText,
                            fontFamily = LiterataFontFamily,
                            fontStyle = FontStyle.Italic,
                            fontSize = 14.sp,
                            lineHeight = 20.5.sp,
                            color = palette.text.copy(alpha = 0.92f)
                        )
                    }
                    !offlineTranslation.isNullOrBlank() -> {
                        Text(
                            text = offlineTranslation,
                            fontFamily = LiterataFontFamily,
                            fontStyle = FontStyle.Italic,
                            fontSize = 14.sp,
                            lineHeight = 20.5.sp,
                            color = palette.text.copy(alpha = 0.90f)
                        )
                    }
                    else -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.background.copy(alpha = 0.7f),
                            border = BorderStroke(0.75.dp, palette.cardBorder),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isTranslatingOffline, onClick = onTranslateOffline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isTranslatingOffline) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(13.dp),
                                        strokeWidth = 1.8.dp,
                                        color = palette.accent
                                    )
                                    Text(
                                        text = "Translating paragraph...",
                                        fontSize = 12.sp,
                                        color = palette.secondaryText
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Translate,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Translate paragraph (Offline EN->RU)",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.text
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EndOfBookRatingBanner(
    rating: Int,
    palette: ReaderPalette,
    onRate: (Int) -> Unit
) {
    val gold = if (palette.isDark) Color(0xFFE6B655) else Color(0xFFC48212)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.cardBg,
        border = BorderStroke(1.dp, if (rating > 0) gold.copy(alpha = 0.45f) else palette.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (rating > 0) "RATED $rating / 5" else "FINISHED THIS BOOK?",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (rating > 0) gold else palette.accent
                )
                Text(
                    text = "Trains AI picks",
                    fontSize = 11.sp,
                    color = palette.secondaryText
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (star in 1..5) {
                    val filled = star <= rating
                    Icon(
                        imageVector = if (filled) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                        contentDescription = "Rate $star stars",
                        tint = if (filled) gold else palette.secondaryText.copy(alpha = 0.45f),
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onRate(if (star == rating) 0 else star) }
                            .padding(2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NextInSeriesBanner(
    nextBook: BookEntity,
    palette: ReaderPalette,
    onOpen: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.cardBg,
        border = androidx.compose.foundation.BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            val idxStr = nextBook.seriesIndex?.let {
                if (it % 1f == 0f) " · #${it.toInt()}" else " · #$it"
            }.orEmpty()
            Text(
                text = "NEXT IN SERIES$idxStr",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.accent
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = nextBook.title,
                fontFamily = LiterataFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = palette.text
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onOpen,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Open Next Book")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChapterIntroPulseCard(
    digest: ChapterDigestEntity,
    characterHighlightMap: Map<String, CharacterHighlightStyle>,
    palette: ReaderPalette,
    onOpenCompanion: () -> Unit
) {
    val present = remember(digest.presentCharactersJson) {
        CharacterSemanticPalette.parseStringListJson(digest.presentCharactersJson)
    }
    val setting = listOf(digest.settingLocation, digest.settingTime)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
    if (digest.povCharacter.isBlank() && setting.isBlank() && digest.sceneHook.isBlank() && present.isEmpty()) {
        return
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpenCompanion),
        shape = RoundedCornerShape(14.dp),
        color = palette.cardBg.copy(alpha = 0.85f),
        border = BorderStroke(0.75.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "CHAPTER PULSE",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent
                )
                if (digest.povCharacter.isNotBlank()) {
                    val povColor = characterHighlightMap[digest.povCharacter.lowercase()]?.color ?: palette.accent
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = povColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "POV: ${digest.povCharacter}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = povColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                        )
                    }
                }
            }
            if (setting.isNotBlank()) {
                Text(
                    text = setting,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.secondaryText
                )
            }
            if (digest.sceneHook.isNotBlank()) {
                Text(
                    text = digest.sceneHook,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = palette.text
                )
            }
            if (present.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    present.take(6).forEach { name ->
                        val c = characterHighlightMap[name.lowercase()]?.color ?: palette.secondaryText
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(c.copy(alpha = 0.12f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(c))
                            Text(text = name, fontSize = 10.5.sp, color = palette.text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterDebriefEndCard(
    digest: ChapterDigestEntity,
    palette: ReaderPalette,
    onOpenCompanion: () -> Unit
) {
    val bullets = remember(digest.debriefBulletsJson) {
        CharacterSemanticPalette.parseStringListJson(digest.debriefBulletsJson)
    }
    val summary = digest.summaryRu.ifBlank { digest.summaryEn }
    if (bullets.isEmpty() && summary.isBlank()) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = palette.cardBg.copy(alpha = 0.88f),
        border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.32f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "CHAPTER DEBRIEF",
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent
                )
                Text(
                    text = "Open Companion ->",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.accent,
                    modifier = Modifier.clickable(onClick = onOpenCompanion)
                )
            }
            if (bullets.isNotEmpty()) {
                bullets.take(3).forEach { b ->
                    Text(
                        text = "• $b",
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = palette.text
                    )
                }
            } else if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = palette.text
                )
            }
        }
    }
}

/**
 * Pure justification math helper (unit-testable without Android StaticLayout).
 * Compensates for Android StaticLayout's getBoundingBox() ignoring JUSTIFICATION_MODE_INTER_WORD
 * extra inter-word spacing on non-final justified lines. Self-calibrates to 0 shift whenever
 * the platform layout already includes justification (slack <= 0.5 px).
 */
internal fun computeJustifiedHorizontalShift(
    rawLeft: Float,
    rawRight: Float,
    unjustifiedLineRight: Float,
    layoutWidth: Float,
    totalSpacesOnLine: Int,
    spacesBeforeStart: Int,
    spacesBeforeEnd: Int
): Pair<Float, Float> {
    if (totalSpacesOnLine <= 0) return rawLeft to rawRight
    val slack = (layoutWidth - unjustifiedLineRight).coerceAtLeast(0f)
    if (slack < 0.5f) return rawLeft to rawRight
    val extraPerSpace = slack / totalSpacesOnLine.toFloat()
    return (rawLeft + spacesBeforeStart * extraPerSpace) to (rawRight + spacesBeforeEnd * extraPerSpace)
}

private fun computeJustifiedSpanHorizontal(
    lr: TextLayoutResult,
    text: String,
    lineIdx: Int,
    startChar: Int,
    endCharInclusive: Int,
    rawLeft: Float,
    rawRight: Float,
    isJustified: Boolean,
    layoutWidth: Float
): Pair<Float, Float> {
    if (!isJustified || lineIdx < 0 || lineIdx >= lr.lineCount - 1) return rawLeft to rawRight
    val rawLineEnd = lr.getLineEnd(lineIdx, visibleEnd = false)
    if (rawLineEnd <= 0 || rawLineEnd > text.length || text[rawLineEnd - 1] == '\n') {
        return rawLeft to rawRight
    }
    val lineStart = lr.getLineStart(lineIdx)
    val visEnd = lr.getLineEnd(lineIdx, visibleEnd = true)
    var lastVisChar = (visEnd - 1).coerceIn(lineStart, text.lastIndex)
    while (lastVisChar > lineStart && text[lastVisChar] == ' ') lastVisChar--
    if (lastVisChar <= lineStart) return rawLeft to rawRight

    var totalSpaces = 0
    var spacesBeforeStart = 0
    var spacesBeforeEnd = 0
    for (i in lineStart..lastVisChar) {
        if (text[i] == ' ') {
            totalSpaces++
            if (i < startChar) spacesBeforeStart++
            if (i < endCharInclusive) spacesBeforeEnd++
        }
    }
    if (totalSpaces <= 0) return rawLeft to rawRight

    val unjustifiedLineRight = lr.getBoundingBox(lastVisChar).right
    return computeJustifiedHorizontalShift(
        rawLeft = rawLeft,
        rawRight = rawRight,
        unjustifiedLineRight = unjustifiedLineRight,
        layoutWidth = layoutWidth,
        totalSpacesOnLine = totalSpaces,
        spacesBeforeStart = spacesBeforeStart,
        spacesBeforeEnd = spacesBeforeEnd
    )
}

private fun resolveOffsetForTap(
    lr: TextLayoutResult,
    text: String,
    tapOffset: Offset,
    isJustified: Boolean
): Int {
    if (!isJustified || text.isEmpty() || lr.lineCount <= 1) {
        return lr.getOffsetForPosition(tapOffset)
    }
    val lineIdx = lr.getLineForVerticalPosition(tapOffset.y).coerceIn(0, lr.lineCount - 1)
    if (lineIdx >= lr.lineCount - 1) return lr.getOffsetForPosition(tapOffset)
    val rawLineEnd = lr.getLineEnd(lineIdx, visibleEnd = false)
    if (rawLineEnd <= 0 || rawLineEnd > text.length || text[rawLineEnd - 1] == '\n') {
        return lr.getOffsetForPosition(tapOffset)
    }
    val lineStart = lr.getLineStart(lineIdx)
    val visEnd = lr.getLineEnd(lineIdx, visibleEnd = true)
    var lastVisChar = (visEnd - 1).coerceIn(lineStart, text.lastIndex)
    while (lastVisChar > lineStart && text[lastVisChar] == ' ') lastVisChar--
    if (lastVisChar <= lineStart) return lr.getOffsetForPosition(tapOffset)

    var totalSpaces = 0
    for (i in lineStart..lastVisChar) {
        if (text[i] == ' ') totalSpaces++
    }
    if (totalSpaces <= 0) return lr.getOffsetForPosition(tapOffset)

    val layoutWidth = lr.size.width.toFloat()
    val slack = (layoutWidth - lr.getBoundingBox(lastVisChar).right).coerceAtLeast(0f)
    if (slack < 0.5f) return lr.getOffsetForPosition(tapOffset)

    val extraPerSpace = slack / totalSpaces.toFloat()
    var spacesSoFar = 0
    var bestIdx = lineStart
    var bestDist = Float.MAX_VALUE
    for (i in lineStart..lastVisChar) {
        val box = lr.getBoundingBox(i)
        val shift = spacesSoFar * extraPerSpace
        val left = box.left + shift
        val right = box.right + shift + if (text[i] == ' ') extraPerSpace else 0f
        if (tapOffset.x in left..right) return i
        val mid = (left + right) * 0.5f
        val d = kotlin.math.abs(tapOffset.x - mid)
        if (d < bestDist) {
            bestDist = d
            bestIdx = i
        }
        if (text[i] == ' ') spacesSoFar++
    }
    return bestIdx
}

internal const val CHAR_DOT_INLINE_ID = "char_dot"
// Open-punctuation '(' (UAX #14 class OP) prevents a line break between dot and name,
// allows breaking after a preceding space, never stretches under TextAlign.Justify,
// and never interferes with Hyphens.Auto on the character name itself.
internal const val CHAR_DOT_ALT_TEXT = "("

internal data class CharacterDotSpan(
    val dispIndex: Int,
    val color: Color,
    val colorSlot: Int
)

internal fun normalizeCharacterTokenKey(rawToken: String): String {
    val lower = rawToken.lowercase(Locale.ROOT)
    return when {
        lower.endsWith("'s") && lower.length >= 5 -> lower.dropLast(2)
        lower.endsWith("\u2019s") && lower.length >= 5 -> lower.dropLast(2)
        else -> lower
    }
}

internal fun characterDotPlaceholder(fontSizeSp: Float): Placeholder = Placeholder(
    width = (fontSizeSp * 0.48f).sp,
    height = (fontSizeSp * 0.86f).sp,
    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
)

internal data class CharacterTokenMatch(
    val start: Int,
    val end: Int,
    val style: CharacterHighlightStyle,
    val insertLeadingDot: Boolean
)

internal fun findCharacterTokenMatches(
    rawText: String,
    tokens: List<WordToken>,
    characterHighlightMap: Map<String, CharacterHighlightStyle>
): List<CharacterTokenMatch> {
    if (characterHighlightMap.isEmpty() || tokens.isEmpty()) return emptyList()
    val matches = mutableListOf<CharacterTokenMatch>()
    for (tok in tokens) {
        if (tok.text.length < 3 || !tok.text[0].isUpperCase()) continue
        val key = normalizeCharacterTokenKey(tok.text)
        val style = characterHighlightMap[key] ?: continue
        val prev = matches.lastOrNull()
        val isContinuationOfSameCharacter = prev != null &&
            prev.style.canonicalName == style.canonicalName &&
            tok.start > prev.end &&
            (tok.start - prev.end) <= 2 &&
            rawText.substring(prev.end, tok.start).all { it == ' ' || it == '-' || it == '\u00A0' }
        matches.add(
            CharacterTokenMatch(
                start = tok.start,
                end = tok.end,
                style = style,
                insertLeadingDot = !isContinuationOfSameCharacter
            )
        )
    }
    return matches
}

internal data class PaginatorDotLayout(
    val annotated: AnnotatedString,
    val placeholders: List<AnnotatedString.Range<Placeholder>>,
    val dispToRaw: IntArray
)

internal fun applyCharacterDotPlaceholdersForMeasure(
    baseAnnotated: AnnotatedString,
    rawText: String,
    characterHighlightMap: Map<String, CharacterHighlightStyle>,
    fontSizeSp: Float
): PaginatorDotLayout {
    val rawLen = rawText.length
    if (characterHighlightMap.isEmpty() || rawLen == 0) {
        return PaginatorDotLayout(baseAnnotated, emptyList(), IntArray(rawLen + 1) { it })
    }
    val tokens = TextSelectionHelper.tokenize(rawText)
    val dotStarts = findCharacterTokenMatches(rawText, tokens, characterHighlightMap)
        .filter { it.insertLeadingDot }
        .map { it.start }
    if (dotStarts.isEmpty()) {
        return PaginatorDotLayout(baseAnnotated, emptyList(), IntArray(rawLen + 1) { it })
    }

    val placeholder = characterDotPlaceholder(fontSizeSp)
    val rawToDispStart = IntArray(rawLen + 1)
    val rawToDispEnd = IntArray(rawLen + 1)
    val dispLen = rawLen + dotStarts.size
    val dispToRaw = IntArray(dispLen + 1)
    val placeholders = ArrayList<AnnotatedString.Range<Placeholder>>(dotStarts.size)

    var dotPtr = 0
    var dispCursor = 0
    val annotated = buildAnnotatedString {
        for (rawIdx in 0..rawLen) {
            while (dotPtr < dotStarts.size && dotStarts[dotPtr] == rawIdx) {
                dispToRaw[dispCursor] = rawIdx
                append(CHAR_DOT_ALT_TEXT)
                placeholders.add(AnnotatedString.Range(placeholder, dispCursor, dispCursor + 1))
                dispCursor++
                dotPtr++
            }
            rawToDispStart[rawIdx] = dispCursor
            if (rawIdx < rawLen) {
                dispToRaw[dispCursor] = rawIdx
                append(rawText[rawIdx])
                dispCursor++
                rawToDispEnd[rawIdx + 1] = dispCursor
            }
        }
        dispToRaw[dispCursor] = rawLen

        for (ps in baseAnnotated.paragraphStyles) {
            val pStart = if (ps.start == 0) 0 else rawToDispStart[ps.start.coerceIn(0, rawLen)]
            val pEnd = if (ps.end >= rawLen) dispCursor else rawToDispEnd[ps.end.coerceIn(0, rawLen)]
            if (pEnd > pStart) addStyle(ps.item, pStart, pEnd)
        }
        for (sp in baseAnnotated.spanStyles) {
            val sStart = rawToDispStart[sp.start.coerceIn(0, rawLen)]
            val sEnd = rawToDispEnd[sp.end.coerceIn(0, rawLen)]
            if (sEnd > sStart) addStyle(sp.item, sStart, sEnd)
        }
    }
    return PaginatorDotLayout(annotated, placeholders, dispToRaw)
}

internal data class StyledParagraphRenderData(
    val displayAnnotated: AnnotatedString,
    val tierSpans: List<TierUnderlineSpan>,
    val characterDotSpans: List<CharacterDotSpan>,
    val dispToRaw: IntArray
)

internal fun buildStyledParagraphRenderData(
    baseAnnotated: AnnotatedString,
    rawText: String,
    isHeading: Boolean,
    blockIndex: Int,
    blockCharOffset: Int,
    itemId: String,
    activeSelection: TappedWordSelection?,
    audioHighlight: Triple<Int, Int, Int>?,
    wordMemoryMap: Map<String, WordMemoryEntry>,
    wordTierMode: WordTierHighlightMode,
    highlightLearningWords: Boolean,
    characterHighlightMap: Map<String, CharacterHighlightStyle>,
    showCharacterHighlights: Boolean,
    highlightWordColor: Color,
    accentColor: Color,
    isDark: Boolean
): StyledParagraphRenderData {
    val rawLen = rawText.length
    val needWordMem = highlightLearningWords &&
        wordTierMode != WordTierHighlightMode.OFF &&
        !isHeading &&
        wordMemoryMap.isNotEmpty()
    val hasKnownChars = !isHeading && characterHighlightMap.isNotEmpty()
    val needCharVisuals = showCharacterHighlights && hasKnownChars
    val activeSel = activeSelection?.takeIf { it.blockId == itemId }
    val audioRange = audioHighlight?.takeIf { blockIndex >= 0 && it.first == blockIndex }

    if (!needWordMem && !needCharVisuals && activeSel == null && audioRange == null) {
        return StyledParagraphRenderData(
            displayAnnotated = baseAnnotated,
            tierSpans = emptyList(),
            characterDotSpans = emptyList(),
            dispToRaw = IntArray(rawLen + 1) { it }
        )
    }

    val rawUnderlines = mutableListOf<TierUnderlineSpan>()
    val charMatches = if (hasKnownChars || needWordMem) {
        val tokens = TextSelectionHelper.tokenize(rawText)
        val matchedChars = if (hasKnownChars) {
            findCharacterTokenMatches(rawText, tokens, characterHighlightMap)
        } else {
            emptyList()
        }
        val charTokenStarts = if (matchedChars.isNotEmpty()) {
            matchedChars.map { it.start }.toHashSet()
        } else {
            emptySet()
        }

        if (needWordMem) {
            for (tok in tokens) {
                if (tok.text.length < 3) continue
                // Never draw vocabulary RPG underlines or washes on recognized character names.
                if (tok.start in charTokenStarts) continue
                val s = tok.start.coerceIn(0, rawLen)
                val e = tok.end.coerceIn(s, rawLen)
                if (e <= s) continue

                var bestEntry: WordMemoryEntry? = null
                for (cand in EnglishLemmatizer.candidates(tok.text)) {
                    val entry = wordMemoryMap[cand]
                    if (entry != null) {
                        bestEntry = entry
                        break
                    }
                }
                if (bestEntry != null && bestEntry.level != WordMemoryLevel.MASTERED) {
                    val isLearning = bestEntry.level == WordMemoryLevel.LEARNING
                    if (isLearning || tok.text.lowercase(Locale.ROOT) !in EnglishAiCoach.PASSIVE_UNDERLINE_STOPWORDS) {
                        rawUnderlines.add(TierUnderlineSpan(s, e, bestEntry.tier, isLearning))
                    }
                }
            }
        }
        if (needCharVisuals) matchedChars else emptyList()
    } else {
        emptyList()
    }

    val dotMatches = charMatches.filter { it.insertLeadingDot }
    if (dotMatches.isEmpty()) {
        val identityDispToRaw = IntArray(rawLen + 1) { it }
        val display = buildAnnotatedString {
            append(baseAnnotated)
            for (m in charMatches) {
                val s = m.start.coerceIn(0, rawLen)
                val e = m.end.coerceIn(s, rawLen)
                if (e > s) {
                    addStyle(SpanStyle(color = m.style.color, fontWeight = FontWeight.Medium), s, e)
                }
            }
            if (audioRange != null) {
                val relStart = (audioRange.second - blockCharOffset).coerceIn(0, rawLen)
                val relEnd = (audioRange.third - blockCharOffset).coerceIn(relStart, rawLen)
                if (relEnd > relStart) {
                    addStyle(
                        SpanStyle(
                            background = accentColor.copy(alpha = if (isDark) 0.36f else 0.28f),
                            fontWeight = FontWeight.Medium
                        ),
                        relStart,
                        relEnd
                    )
                }
            }
            if (activeSel != null) {
                val s = activeSel.highlightStart.coerceIn(0, rawLen)
                val e = activeSel.highlightEnd.coerceIn(s, rawLen)
                if (e > s) {
                    addStyle(SpanStyle(background = highlightWordColor), s, e)
                }
            }
        }
        return StyledParagraphRenderData(
            displayAnnotated = display,
            tierSpans = rawUnderlines,
            characterDotSpans = emptyList(),
            dispToRaw = identityDispToRaw
        )
    }

    val rawToDispStart = IntArray(rawLen + 1)
    val rawToDispEnd = IntArray(rawLen + 1)
    val dispLen = rawLen + dotMatches.size
    val dispToRaw = IntArray(dispLen + 1)
    val dotSpans = ArrayList<CharacterDotSpan>(dotMatches.size)

    var dotPtr = 0
    var dispCursor = 0
    val display = buildAnnotatedString {
        for (rawIdx in 0..rawLen) {
            while (dotPtr < dotMatches.size && dotMatches[dotPtr].start == rawIdx) {
                val m = dotMatches[dotPtr]
                dispToRaw[dispCursor] = rawIdx
                dotSpans.add(CharacterDotSpan(dispCursor, m.style.color, m.style.colorSlot))
                appendInlineContent(
                    id = CHAR_DOT_INLINE_ID,
                    alternateText = CHAR_DOT_ALT_TEXT
                )
                dispCursor++
                dotPtr++
            }
            rawToDispStart[rawIdx] = dispCursor
            if (rawIdx < rawLen) {
                dispToRaw[dispCursor] = rawIdx
                append(rawText[rawIdx])
                dispCursor++
                rawToDispEnd[rawIdx + 1] = dispCursor
            }
        }
        dispToRaw[dispCursor] = rawLen

        // Preserve paragraph styles (such as first-line TextIndent) across the whole paragraph including leading dots
        for (ps in baseAnnotated.paragraphStyles) {
            val pStart = if (ps.start == 0) 0 else rawToDispStart[ps.start.coerceIn(0, rawLen)]
            val pEnd = if (ps.end >= rawLen) dispCursor else rawToDispEnd[ps.end.coerceIn(0, rawLen)]
            if (pEnd > pStart) addStyle(ps.item, pStart, pEnd)
        }
        // Remap inline formatting spans (bold, italic, code, footnotes)
        for (sp in baseAnnotated.spanStyles) {
            val sStart = rawToDispStart[sp.start.coerceIn(0, rawLen)]
            val sEnd = rawToDispEnd[sp.end.coerceIn(0, rawLen)]
            if (sEnd > sStart) addStyle(sp.item, sStart, sEnd)
        }
        // Apply crisp semantic ink color to recognized character names (zero box, zero underline)
        for (m in charMatches) {
            val s = rawToDispStart[m.start.coerceIn(0, rawLen)]
            val e = rawToDispEnd[m.end.coerceIn(0, rawLen)]
            if (e > s) {
                addStyle(SpanStyle(color = m.style.color, fontWeight = FontWeight.Medium), s, e)
            }
        }
        if (audioRange != null) {
            val relStart = (audioRange.second - blockCharOffset).coerceIn(0, rawLen)
            val relEnd = (audioRange.third - blockCharOffset).coerceIn(relStart, rawLen)
            if (relEnd > relStart) {
                val s = rawToDispStart[relStart]
                val e = rawToDispEnd[relEnd]
                if (e > s) {
                    addStyle(
                        SpanStyle(
                            background = accentColor.copy(alpha = if (isDark) 0.36f else 0.28f),
                            fontWeight = FontWeight.Medium
                        ),
                        s,
                        e
                    )
                }
            }
        }
        if (activeSel != null) {
            val sRaw = activeSel.highlightStart.coerceIn(0, rawLen)
            val eRaw = activeSel.highlightEnd.coerceIn(sRaw, rawLen)
            if (eRaw > sRaw) {
                val s = rawToDispStart[sRaw]
                val e = rawToDispEnd[eRaw]
                if (e > s) {
                    addStyle(SpanStyle(background = highlightWordColor), s, e)
                }
            }
        }
    }

    val remappedUnderlines = rawUnderlines.mapNotNull { u ->
        val s = rawToDispStart[u.start.coerceIn(0, rawLen)]
        val e = rawToDispEnd[u.end.coerceIn(0, rawLen)]
        if (e > s) TierUnderlineSpan(s, e, u.tier, u.isSavedLearning) else null
    }

    return StyledParagraphRenderData(
        displayAnnotated = display,
        tierSpans = remappedUnderlines,
        characterDotSpans = dotSpans,
        dispToRaw = dispToRaw
    )
}
