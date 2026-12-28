package com.bookphone.app.ui.reader

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.data.companion.CharacterSemanticPalette
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.translate.SimplifyLevel
import com.bookphone.app.ui.notes.QuoteCardStudioSheet
import com.bookphone.app.ui.notes.QuoteHighlightEditorSheet
import com.bookphone.app.ui.theme.ReaderPalette
import com.bookphone.app.ui.theme.toPalette
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun ReaderScreen(
    bookId: Long,
    initialChapter: Int = -1,
    initialCharOffset: Int = -1,
    viewModel: ReaderViewModel,
    volumePageSignal: Int,
    onBack: () -> Unit,
    onOpenAnotherBook: (Long) -> Unit,
    onOpenSettings: () -> Unit
) {
    LaunchedEffect(bookId, initialChapter, initialCharOffset) {
        viewModel.loadBook(bookId, initialChapter, initialCharOffset)
    }

    // Track active reading rhythm gently every 15 seconds while the reader is open
    LaunchedEffect(bookId) {
        while (true) {
            delay(15_000L)
            viewModel.preferences.recordReadingSeconds(15)
        }
    }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val mlKitState by viewModel.mlKitModelState.collectAsStateWithLifecycle()
    val wordMemoryMap by viewModel.wordMemoryMap.collectAsStateWithLifecycle()
    val audioState by viewModel.audioState.collectAsStateWithLifecycle()
    val kokoroState by viewModel.kokoroState.collectAsStateWithLifecycle()
    val russianPiperState by viewModel.russianPiperState.collectAsStateWithLifecycle()
    val bookAnalysisJobs by viewModel.bookAnalysisJobs.collectAsStateWithLifecycle()
    val palette = settings.readerTheme.toPalette()
    val activeAnalysisJob = uiState.book?.id?.let { bookAnalysisJobs[it] }
    val characterHighlightMap = remember(uiState.loreEntities, uiState.currentChapterIndex, palette.isDark) {
        CharacterSemanticPalette.buildCharacterHighlightMap(
            entities = uiState.loreEntities,
            maxChapter = uiState.currentChapterIndex,
            isDark = palette.isDark
        )
    }
    val currentChapterDigest = remember(uiState.chapterDigests, uiState.currentChapterIndex) {
        uiState.chapterDigests.firstOrNull { it.chapterIndex == uiState.currentChapterIndex }
    }
    val view = LocalView.current

    val hasTranslationOverlay = uiState.translationResult != null ||
        uiState.activeTextSelection != null ||
        uiState.activePdfSelection != null
    val hasDismissibleOverlay = hasTranslationOverlay || uiState.showChrome

    // Phone Back gesture/button closes Reader Chrome or active Translation Popup cleanly before exiting the book
    BackHandler(enabled = uiState.showChrome) {
        viewModel.hideChrome()
    }
    BackHandler(enabled = hasTranslationOverlay) {
        viewModel.clearTranslation()
    }

    // Request Android 13+ notification permission gently once so lock-screen media controls appear
    var askedNotifPermission by remember { mutableStateOf(false) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Playback starts regardless of user choice; foreground service stays alive either way
    }
    val startOrToggleAudioWithPermission: () -> Unit = {
        if (!audioState.isActive &&
            !askedNotifPermission &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(view.context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            askedNotifPermission = true
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.startOrToggleImmersionAudio()
    }

    // Stop active immersion narration cleanly when leaving the reader (preserve across screen rotation!)
    val hostActivity = view.context as? Activity
    DisposableEffect(bookId) {
        onDispose {
            if (hostActivity?.isChangingConfigurations != true) {
                viewModel.stopAudioIfLeaving()
            }
        }
    }

    // Auto-advance chapter when Immersion Audio crosses chapter boundary!
    LaunchedEffect(audioState.isActive, audioState.chapterIndex) {
        if (audioState.isActive && audioState.chapterIndex != uiState.currentChapterIndex) {
            viewModel.jumpToChapter(audioState.chapterIndex, 0)
        }
    }

    // Keep system status/nav bar icons legible against both Paper and Night/OLED reading themes
    DisposableEffect(view, palette.isDark) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = !palette.isDark
        controller?.isAppearanceLightNavigationBars = !palette.isDark
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }

    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showAudioSettingsSheet by remember { mutableStateOf(false) }
    var chapterRequestCounter by remember { mutableIntStateOf(0) }

    // Apply persistent single-paragraph edits AND optional "Brain-Tired" B1/B2 overlay without mutating original file
    val displayedDocument = remember(
        uiState.document,
        uiState.paragraphEdits,
        uiState.pageSimplifierActive,
        uiState.simplifiedBlocks
    ) {
        val base = uiState.document ?: return@remember null
        val hasEdits = uiState.paragraphEdits.isNotEmpty()
        val hasSimp = uiState.pageSimplifierActive && uiState.simplifiedBlocks.isNotEmpty()
        if (!hasEdits && !hasSimp) return@remember base
        base.copy(
            chapters = base.chapters.map { ch ->
                val chHasEdits = hasEdits && uiState.paragraphEdits.keys.any { it.first == ch.index }
                val chHasSimp = hasSimp && uiState.simplifiedBlocks.keys.any { it.first == ch.index }
                if (!chHasEdits && !chHasSimp) {
                    ch
                } else {
                    ch.copy(
                        blocks = ch.blocks.mapIndexed { blkIdx, blk ->
                            val edit = uiState.paragraphEdits[ch.index to blkIdx]
                            val simplified = if (hasSimp) uiState.simplifiedBlocks[ch.index to blkIdx] else null
                            when {
                                edit != null -> when (blk) {
                                    is DocBlock.Paragraph -> blk.copy(
                                        text = edit.editedText,
                                        spans = emptyList(),
                                        sourceText = blk.sourceText ?: edit.sourceText
                                    )
                                    is DocBlock.Quote -> blk.copy(text = edit.editedText)
                                    else -> blk
                                }
                                simplified != null -> when (blk) {
                                    is DocBlock.Paragraph -> blk.copy(
                                        text = simplified,
                                        spans = emptyList(),
                                        sourceText = blk.sourceText ?: blk.text
                                    )
                                    is DocBlock.Quote -> blk.copy(text = simplified)
                                    else -> blk
                                }
                                else -> blk
                            }
                        }
                    )
                }
            }
        )
    }

    val editedBlockIndices = remember(uiState.paragraphEdits, uiState.currentChapterIndex) {
        uiState.paragraphEdits.keys
            .filter { it.first == uiState.currentChapterIndex }
            .map { it.second }
            .toSet()
    }

    val audioHighlight = remember(audioState, uiState.currentChapterIndex) {
        if (audioState.isActive && audioState.chapterIndex == uiState.currentChapterIndex && audioState.blockIndex >= 0) {
            Triple(audioState.blockIndex, audioState.wordStartInBlock, audioState.wordEndInBlock)
        } else {
            null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        when {
            uiState.isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = palette.accent)
                        Spacer(Modifier.height(12.dp))
                        Text("Opening book...", color = palette.secondaryText, fontSize = 14.sp)
                    }
                }
            }

            uiState.error != null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(uiState.error.orEmpty(), color = palette.text)
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = onBack) {
                            Text("Go Back")
                        }
                    }
                }
            }

            uiState.pdfFile != null && !uiState.pdfReflowMode -> {
                PdfReaderView(
                    pdfFile = uiState.pdfFile!!,
                    pageIndex = uiState.currentPdfPage,
                    totalPages = uiState.pdfPageCount,
                    palette = palette,
                    isChromeVisible = uiState.showChrome,
                    oneTapTranslateActive = uiState.oneTapTranslateActive,
                    activeSelection = uiState.activePdfSelection,
                    onPageChanged = viewModel::updatePdfPage,
                    onWordTapped = viewModel::onPdfWordTapped,
                    onDismissTranslation = viewModel::clearTranslation,
                    onToggleChrome = viewModel::toggleChrome,
                    onHideChrome = viewModel::hideChrome
                )
            }

            displayedDocument != null -> {
                val chapterHighlights = remember(uiState.bookHighlights, uiState.currentChapterIndex) {
                    uiState.bookHighlights
                        .filter { it.chapterIndex == uiState.currentChapterIndex && it.blockIndex >= 0 }
                        .associateBy { it.blockIndex }
                }
                TextReaderView(
                    document = displayedDocument,
                    chapterIndex = uiState.currentChapterIndex,
                    targetCharOffset = uiState.targetCharOffset,
                    settings = settings,
                    palette = palette,
                    isChromeVisible = uiState.showChrome,
                    oneTapTranslateActive = uiState.oneTapTranslateActive,
                    activeSelection = uiState.activeTextSelection,
                    wordMemoryMap = wordMemoryMap,
                    characterHighlightMap = characterHighlightMap,
                    currentChapterDigest = currentChapterDigest,
                    audioHighlight = audioHighlight,
                    bilingualPeekMode = settings.bilingualPeekMode,
                    bilingualShowAllSubtitles = settings.bilingualShowAllSubtitles,
                    openCurtainBlocks = uiState.openCurtainBlocks,
                    editedBlockIndices = editedBlockIndices,
                    curtainOfflineTranslations = uiState.curtainOfflineTranslations,
                    translatingCurtainBlock = uiState.translatingCurtainBlock,
                    chapterHighlights = chapterHighlights,
                    nextBookInSeries = uiState.nextBookInSeries,
                    bookRating = uiState.book?.userRating ?: 0,
                    onRateBook = viewModel::rateCurrentBook,
                    pageTurnCommand = if (settings.volumeKeyPaging) volumePageSignal else 0,
                    onPositionChanged = viewModel::updateTextPosition,
                    onVisibleBlocksChanged = viewModel::updateVisibleBlocks,
                    onRequestChapter = { newIdx, startFromEnd ->
                        chapterRequestCounter++
                        viewModel.jumpToChapter(newIdx, if (startFromEnd) -1 else 0)
                    },
                    onWordTapped = viewModel::onTextWordTapped,
                    onPhraseRangeSelected = viewModel::onTextPhraseRangeSelected,
                    onToggleCurtain = viewModel::toggleParagraphCurtain,
                    onTranslateCurtainOffline = viewModel::translateCurtainParagraphOffline,
                    onOpenParagraphRepair = viewModel::openParagraphRepairSheet,
                    onOpenParagraphHighlight = { blkIdx, txt, off ->
                        viewModel.openHighlightEditorForBlock(blkIdx, txt, off)
                    },
                    onToggleSubtitles = viewModel::toggleBilingualShowAllSubtitles,
                    onExitPeekMode = viewModel::toggleBilingualPeekMode,
                    onFootnoteTapped = viewModel::openFootnote,
                    onToggleChrome = viewModel::toggleChrome,
                    onHideChrome = viewModel::hideChrome,
                    onDismissTranslation = viewModel::clearTranslation,
                    onOpenCompanion = { viewModel.openCompanionSheet() },
                    onOpenNextBookInSeries = onOpenAnotherBook
                )
            }
        }

        // First-tap dismiss barrier: whenever a translation popup or reader chrome panel is open,
        // tapping anywhere outside it ONLY dismisses the overlay and never translates a word or turns a page.
        val currentHasTranslation by rememberUpdatedState(hasTranslationOverlay)
        val currentShowChrome by rememberUpdatedState(uiState.showChrome)
        if (hasDismissibleOverlay) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                when {
                                    currentHasTranslation -> viewModel.clearTranslation()
                                    currentShowChrome -> viewModel.hideChrome()
                                }
                            }
                        )
                    }
            )
        }

        // Subtle dismissible "Welcome back · Away X days · Catch up?" zero-spoiler pill
        AnimatedVisibility(
            visible = uiState.awayDaysPrompt != null && !uiState.showChrome && uiState.translationResult == null,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 46.dp, start = 16.dp, end = 16.dp)
        ) {
            val days = uiState.awayDaysPrompt ?: 3
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = palette.cardBg.copy(alpha = 0.96f),
                shadowElevation = 6.dp,
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.accent.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier
                        .clickable { viewModel.openCompanionSheet(initialAutoRecap = true) }
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Explore, contentDescription = null, tint = palette.accent, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Away $days days · Spoiler-free catch-up?",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.text
                    )
                    IconButton(onClick = viewModel::dismissAwayBanner, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = palette.secondaryText, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }

        // Subtle status pill when "Brain-Tired" Clear B1/B2 page overlay is active or loading
        AnimatedVisibility(
            visible = (uiState.pageSimplifierActive || uiState.isSimplifyingPage || !uiState.pageSimplifierError.isNullOrBlank()) && !uiState.showChrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 42.dp, start = 16.dp, end = 16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = palette.cardBg.copy(alpha = 0.95f),
                shadowElevation = 4.dp,
                border = androidx.compose.foundation.BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (uiState.isSimplifyingPage) {
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp, color = palette.accent)
                        Text("Simplifying page to ${uiState.simplifyLevel.label}...", fontSize = 11.5.sp, color = palette.text)
                    } else if (!uiState.pageSimplifierError.isNullOrBlank()) {
                        Text(
                            text = uiState.pageSimplifierError!!,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { viewModel.dismissPageSimplifierError() }
                        )
                    } else {
                        Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = palette.accent, modifier = Modifier.size(14.dp))
                        Text(
                            text = "${uiState.simplifyLevel.label} mode",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            modifier = Modifier.clickable {
                                val next = if (uiState.simplifyLevel == SimplifyLevel.B1) SimplifyLevel.B2 else SimplifyLevel.B1
                                viewModel.setSimplifyLevel(next)
                            }
                        )
                        Text(
                            text = "· Original",
                            fontSize = 11.5.sp,
                            color = palette.secondaryText,
                            modifier = Modifier.clickable { viewModel.togglePageSimplifier() }
                        )
                    }
                }
            }
        }

        // Top reader chrome overlay
        AnimatedVisibility(
            visible = uiState.showChrome,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures { } },
                color = palette.cardBg.copy(alpha = 0.97f),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = palette.text
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = uiState.book?.title.orEmpty(),
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = uiState.book?.authorNormalized.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // 1-tap EN->RU toggle pill
                    FilterChip(
                        selected = uiState.oneTapTranslateActive,
                        onClick = viewModel::toggleOneTapTranslate,
                        label = { Text("1-tap", fontSize = 11.5.sp) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Translate,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.accent.copy(alpha = 0.18f),
                            selectedLabelColor = palette.accent,
                            selectedLeadingIconColor = palette.accent
                        )
                    )

                    if (uiState.pdfFile != null) {
                        IconButton(onClick = viewModel::togglePdfReflowMode) {
                            Icon(
                                imageVector = Icons.Rounded.TextFields,
                                contentDescription = "PDF Reflow Mode",
                                tint = if (uiState.pdfReflowMode) palette.accent else palette.text
                            )
                        }
                    }

                    if (uiState.document != null) {
                        IconButton(onClick = startOrToggleAudioWithPermission) {
                            Icon(
                                imageVector = Icons.Rounded.Headphones,
                                contentDescription = "Immersion Audio",
                                tint = if (audioState.isActive) palette.accent else palette.text
                            )
                        }
                    }

                    IconButton(onClick = { viewModel.preferences.toggleReaderDarkMode() }) {
                        Icon(
                            imageVector = if (palette.isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = if (palette.isDark) "Light Theme" else "Dark Theme",
                            tint = palette.text
                        )
                    }

                    IconButton(onClick = { showAppearanceSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.FormatSize,
                            contentDescription = "Appearance",
                            tint = palette.text
                        )
                    }
                }
            }
        }

        // Bottom reader chrome overlay (chapter title + tick-marked scrubber + labeled actions)
        AnimatedVisibility(
            visible = uiState.showChrome && uiState.translationResult == null,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            val doc = uiState.document
            val fraction = remember(
                doc,
                uiState.currentChapterIndex,
                uiState.targetCharOffset,
                uiState.pdfFile,
                uiState.pdfReflowMode,
                uiState.currentPdfPage,
                uiState.pdfPageCount
            ) {
                if (uiState.pdfFile != null && !uiState.pdfReflowMode) {
                    if (uiState.pdfPageCount <= 1) 1f else uiState.currentPdfPage.toFloat() / (uiState.pdfPageCount - 1)
                } else {
                    if (doc == null) 0f
                    else {
                        val before = doc.chapters.take(uiState.currentChapterIndex).sumOf { it.estimatedCharCount }
                        ((before + uiState.targetCharOffset.coerceAtLeast(0)).toFloat() / doc.totalEstimatedChars).coerceIn(0f, 1f)
                    }
                }
            }

            // Compute normalized chapter boundary ticks for the book scrubber
            val chapterTicks = remember(doc) {
                if (doc == null || doc.chapters.size <= 1 || doc.totalEstimatedChars <= 0) {
                    emptyList()
                } else {
                    val out = mutableListOf<Float>()
                    var acc = 0
                    for (i in 0 until doc.chapters.lastIndex) {
                        acc += doc.chapters[i].estimatedCharCount
                        out += (acc.toFloat() / doc.totalEstimatedChars.toFloat()).coerceIn(0f, 1f)
                    }
                    out
                }
            }

            val currentChapterTitle = doc?.chapters?.getOrNull(uiState.currentChapterIndex)?.title
                ?: if (uiState.pdfFile != null) "Page ${uiState.currentPdfPage + 1} of ${uiState.pdfPageCount}" else ""

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) { detectTapGestures { } },
                color = palette.cardBg.copy(alpha = 0.97f),
                shadowElevation = 8.dp
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = currentChapterTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${(fraction * 100f).roundToInt()}%",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent
                        )
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = viewModel::hideChrome,
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Hide panel",
                                tint = palette.secondaryText,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (chapterTicks.isNotEmpty() && chapterTicks.size <= 45) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp)
                                    .height(10.dp)
                                    .align(Alignment.BottomCenter)
                            ) {
                                chapterTicks.forEach { tick ->
                                    val x = tick * size.width
                                    drawLine(
                                        color = palette.secondaryText.copy(alpha = 0.4f),
                                        start = Offset(x, 0f),
                                        end = Offset(x, size.height * 0.6f),
                                        strokeWidth = 2f
                                    )
                                }
                            }
                        }
                        Slider(
                            value = fraction,
                            onValueChange = { viewModel.jumpToBookFraction(it) },
                            colors = SliderDefaults.colors(
                                thumbColor = palette.accent,
                                activeTrackColor = palette.accent,
                                inactiveTrackColor = palette.cardBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        if (uiState.document != null) {
                            ReaderChromeAction(
                                icon = Icons.AutoMirrored.Rounded.List,
                                label = "Contents",
                                palette = palette,
                                onClick = { showTocSheet = true }
                            )
                            ReaderChromeAction(
                                icon = Icons.Rounded.Explore,
                                label = "Companion",
                                palette = palette,
                                onClick = { viewModel.openCompanionSheet() }
                            )
                            ReaderChromeAction(
                                icon = Icons.AutoMirrored.Rounded.CompareArrows,
                                label = "Peek",
                                palette = palette,
                                highlighted = settings.bilingualPeekMode,
                                onClick = {
                                    viewModel.toggleBilingualPeekMode()
                                    viewModel.hideChrome()
                                }
                            )
                            if (uiState.document!!.language.equals("en", ignoreCase = true)) {
                                ReaderChromeAction(
                                    icon = Icons.Rounded.AutoFixHigh,
                                    label = if (uiState.pageSimplifierActive) "Original" else "Clear B1",
                                    palette = palette,
                                    highlighted = uiState.pageSimplifierActive,
                                    onClick = {
                                        viewModel.hideChrome()
                                        viewModel.togglePageSimplifier()
                                    }
                                )
                            } else {
                                ReaderChromeAction(
                                    icon = Icons.Rounded.Headphones,
                                    label = "Listen",
                                    palette = palette,
                                    highlighted = audioState.isActive,
                                    onClick = { viewModel.startOrToggleImmersionAudio() }
                                )
                            }
                        }
                        ReaderChromeAction(
                            icon = Icons.Rounded.BookmarkBorder,
                            label = if (uiState.bookHighlights.isNotEmpty()) "Notes (${uiState.bookHighlights.size})" else "Notes",
                            palette = palette,
                            highlighted = uiState.bookHighlights.isNotEmpty(),
                            onClick = { showBookmarksSheet = true }
                        )
                    }
                }
            }
        }

        // Floating Immersion Audio Mini-Bar (hidden cleanly while translation popup or chrome is open)
        AnimatedVisibility(
            visible = audioState.isActive && !uiState.showChrome && uiState.translationResult == null,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
        ) {
            ImmersionAudioMiniBar(
                audioState = audioState,
                palette = palette,
                onTogglePlayPause = viewModel.immersionAudio::togglePlayPause,
                onPrevSentence = viewModel.immersionAudio::prevSentence,
                onNextSentence = viewModel.immersionAudio::nextSentence,
                onCycleSpeed = viewModel.immersionAudio::cycleSpeed,
                onOpenVoiceSheet = { showAudioSettingsSheet = true },
                onClose = viewModel.immersionAudio::stop
            )
        }

        // Smart floating translation popup: anchors at TOP when tapping lower ~40% of page, BOTTOM otherwise!
        val anchorTop = uiState.popupAnchorTop
        AnimatedVisibility(
            visible = uiState.translationResult != null,
            enter = fadeIn() + slideInVertically { if (anchorTop) -it / 2 else it / 2 },
            exit = fadeOut() + slideOutVertically { if (anchorTop) -it / 2 else it / 2 },
            modifier = Modifier
                .align(if (anchorTop) Alignment.TopCenter else Alignment.BottomCenter)
                .padding(top = if (anchorTop) 12.dp else 0.dp, bottom = if (anchorTop) 0.dp else 14.dp)
        ) {
            uiState.translationResult?.let { res ->
                val canLeft = uiState.activeTextSelection?.canExpandLeft
                    ?: uiState.activePdfSelection?.canExpandLeft ?: false
                val canRight = uiState.activeTextSelection?.canExpandRight
                    ?: uiState.activePdfSelection?.canExpandRight ?: false

                TranslationPopupCard(
                    result = res,
                    palette = palette,
                    isSavedToVocab = uiState.isCurrentTranslationSaved,
                    lookupCount = uiState.currentWordLookupCount,
                    contextualMeaning = uiState.contextualMeaning,
                    previousContextNotes = uiState.previousContextNotes,
                    isContextualLoading = uiState.isContextualMeaningLoading,
                    contextualError = uiState.contextualMeaningError,
                    matchedLore = uiState.matchedLoreForTap,
                    originalParagraphText = uiState.activeBlockSourceText,
                    canExpandLeft = canLeft,
                    canExpandRight = canRight,
                    mlKitModelState = mlKitState,
                    onExpandLeft = viewModel::expandSelectionLeft,
                    onExpandRight = viewModel::expandSelectionRight,
                    onSelectPhrasal = viewModel::selectPhrasalSuggestion,
                    onTranslateSentence = viewModel::translateCurrentSentence,
                    onExplainInContext = { viewModel.explainCurrentWordInContext(forceRefresh = false) },
                    onRefreshInContext = { viewModel.explainCurrentWordInContext(forceRefresh = true) },
                    onAnalyzeGrammar = { viewModel.openGrammarAnalysis(forceRefresh = false) },
                    onHighlightQuote = viewModel::openHighlightEditorFromCurrentSelection,
                    onJumpToLoreMention = { ch, off ->
                        viewModel.clearTranslation()
                        viewModel.jumpToChapter(ch, off)
                    },
                    onSaveCard = viewModel::saveCurrentTranslationToVocab,
                    onUnmarkWord = viewModel::unmarkCurrentWord,
                    onSpeak = { viewModel.ttsSpeaker.speakAuto(it) },
                    onDownloadModel = viewModel::downloadOfflineModelAndRetry,
                    onDismiss = viewModel::clearTranslation
                )
            }
        }
    }

    if (showAppearanceSheet) {
        ReaderAppearanceSheet(
            settings = settings,
            palette = palette,
            onUpdate = viewModel.preferences::update,
            onDismiss = { showAppearanceSheet = false }
        )
    }

    if (showTocSheet && uiState.document != null) {
        ReaderTocSheet(
            chapters = uiState.document!!.chapters,
            currentChapterIndex = uiState.currentChapterIndex,
            palette = palette,
            onSelectChapter = { idx -> viewModel.jumpToChapter(idx, 0) },
            onDismiss = { showTocSheet = false }
        )
    }

    if (showBookmarksSheet) {
        ReaderBookmarksSheet(
            bookTitle = uiState.book?.title.orEmpty(),
            bookmarks = uiState.bookmarks,
            highlights = uiState.bookHighlights,
            palette = palette,
            onAddBookmark = {
                val chTitle = uiState.document?.chapters?.getOrNull(uiState.currentChapterIndex)?.title
                    ?: "Page ${uiState.currentPdfPage + 1}"
                viewModel.addBookmarkAtCurrentPosition(chTitle)
            },
            onHighlightCurrentParagraph = viewModel::openHighlightEditorForVisibleParagraph,
            onJumpBookmark = { bm ->
                if (uiState.pdfFile != null && !uiState.pdfReflowMode) {
                    viewModel.updatePdfPage(bm.pageIndex)
                } else {
                    viewModel.jumpToChapter(bm.chapterIndex, bm.charOffset)
                }
            },
            onDeleteBookmark = viewModel::deleteBookmark,
            onJumpHighlight = { hl -> viewModel.jumpToChapter(hl.chapterIndex, hl.charOffset) },
            onEditHighlight = viewModel::editExistingHighlight,
            onOpenQuoteCard = viewModel::openQuoteCardStudio,
            onDeleteHighlight = viewModel::deleteHighlight,
            onDismiss = { showBookmarksSheet = false }
        )
    }

    uiState.activeHighlightDraft?.let { draft ->
        QuoteHighlightEditorSheet(
            draft = draft,
            palette = palette,
            onSave = viewModel::saveActiveHighlight,
            onDelete = if (draft.existingId > 0L) {
                { viewModel.deleteHighlight(draft.existingId) }
            } else {
                null
            },
            onOpenCardStudio = viewModel::openQuoteCardStudio,
            onDismiss = viewModel::dismissHighlightEditor
        )
    }

    uiState.activeQuoteCardTarget?.let { target ->
        QuoteCardStudioSheet(
            quote = target,
            palette = palette,
            onDismiss = viewModel::dismissQuoteCardStudio
        )
    }

    if (uiState.showGrammarSheet && uiState.grammarSentence.isNotBlank()) {
        GrammarAnalysisSheet(
            sentence = uiState.grammarSentence,
            breakdown = uiState.grammarBreakdown,
            isLoading = uiState.isGrammarLoading,
            errorMessage = uiState.grammarError,
            onSpeakSentence = { viewModel.ttsSpeaker.speakEnglish(it) },
            onRefresh = { viewModel.openGrammarAnalysis(forceRefresh = true) },
            onOpenSettings = onOpenSettings,
            palette = palette,
            onDismiss = viewModel::dismissGrammarSheet
        )
    }

    if (uiState.showCompanionSheet && uiState.document != null) {
        ZeroSpoilerCompanionSheet(
            bookTitle = uiState.book?.title.orEmpty(),
            hasSeries = !uiState.book?.seriesName.isNullOrBlank(),
            currentChapterIndex = uiState.currentChapterIndex,
            totalChapters = uiState.document!!.chapters.size,
            palette = palette,
            recapScope = uiState.recapScope,
            recapLanguage = uiState.recapLanguage,
            recapText = uiState.recapText,
            isRecapLoading = uiState.isRecapLoading,
            recapError = uiState.recapError,
            digestProgress = uiState.digestProgress,
            analysisJob = activeAnalysisJob,
            chapterDigests = uiState.chapterDigests,
            loreEntities = uiState.loreEntities,
            mysteries = uiState.mysteries,
            theories = uiState.theories,
            isSubmittingTheory = uiState.isSubmittingTheory,
            chatMessages = uiState.chatMessages,
            isSendingChat = uiState.isSendingChat,
            chatError = uiState.chatError,
            highlightCharacterNames = settings.highlightCharacterNames,
            onToggleHighlightCharacters = { enabled ->
                viewModel.preferences.update { it.copy(highlightCharacterNames = enabled) }
            },
            onStartFullBookAnalysis = { viewModel.startFullBookAnalysis(forceRebuild = false) },
            onCancelFullBookAnalysis = viewModel::cancelFullBookAnalysis,
            onSelectRecapScope = viewModel::selectRecapScope,
            onSelectRecapLanguage = viewModel::selectRecapLanguage,
            onGenerateRecap = viewModel::generateRecap,
            onSyncDigests = viewModel::syncCompanionDigests,
            onSubmitTheory = viewModel::submitTheory,
            onDeleteTheory = viewModel::deleteTheory,
            onSendChat = viewModel::sendCompanionChat,
            onClearChat = viewModel::clearCompanionChat,
            onJumpToPosition = { ch, off -> viewModel.jumpToChapter(ch, off) },
            onDismiss = viewModel::dismissCompanionSheet
        )
    }

    if (showAudioSettingsSheet) {
        ImmersionVoiceSettingsSheet(
            audioState = audioState,
            kokoroState = kokoroState,
            russianPiperState = russianPiperState,
            palette = palette,
            onSelectEngine = viewModel.immersionAudio::setEngineMode,
            onSelectVoice = viewModel.immersionAudio::setKokoroVoice,
            onSelectRussianVoice = viewModel.immersionAudio::setRussianPiperVoice,
            onChangeSpeed = viewModel.immersionAudio::setBaseSpeed,
            onToggleVocabPacing = viewModel.immersionAudio::setVocabAwarePacing,
            onToggleMultiVoice = viewModel.immersionAudio::setMultiVoiceCasting,
            onCycleCharacterVoice = viewModel.immersionAudio::cycleCharacterVoice,
            onResetCharacterCast = viewModel.immersionAudio::resetCharacterVoices,
            onDownloadKokoro = viewModel.kokoroModelManager::startDownload,
            onCancelKokoroDownload = viewModel.kokoroModelManager::cancelDownload,
            onDeleteKokoro = viewModel.kokoroModelManager::deleteModel,
            onDownloadRussianVoice = viewModel.russianPiperModelManager::startDownload,
            onCancelRussianDownload = viewModel.russianPiperModelManager::cancelDownload,
            onDeleteRussianVoice = { voice ->
                viewModel.immersionAudio.releaseRussianPiperVoice(voice)
                viewModel.russianPiperModelManager.deleteVoice(voice)
            },
            onDismiss = { showAudioSettingsSheet = false }
        )
    }

    uiState.activeRepairTarget?.let { target ->
        ParagraphRepairSheet(
            target = target,
            palette = palette,
            isAiRepairing = uiState.isRepairingParagraph,
            errorMessage = uiState.paragraphRepairError,
            onRepairWithAi = viewModel::repairActiveParagraphWithAi,
            onSaveManual = viewModel::saveManualParagraphEdit,
            onRestoreOriginal = viewModel::restoreActiveParagraphOriginal,
            onDismiss = viewModel::dismissParagraphRepairSheet
        )
    }

    uiState.activeFootnoteText?.let { noteText ->
        FootnoteBottomSheet(
            text = noteText,
            palette = palette,
            onDismiss = viewModel::dismissFootnote
        )
    }
}

@Composable
private fun ReaderChromeAction(
    icon: ImageVector,
    label: String,
    palette: ReaderPalette,
    highlighted: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (highlighted) palette.accent else palette.text,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            color = if (highlighted) palette.accent else palette.secondaryText,
            maxLines = 1
        )
    }
}
