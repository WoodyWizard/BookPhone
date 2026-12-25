package com.bookphone.app.ui.reader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.bookphone.app.data.db.BookmarkEntity
import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.notes.HighlightMarkerColor
import com.bookphone.app.data.notes.QuoteExporter
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.prefs.ReaderFontOption
import com.bookphone.app.data.prefs.ReaderSettings
import com.bookphone.app.data.prefs.ReaderThemeMode
import com.bookphone.app.data.prefs.WordTierHighlightMode
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.ReaderPalette
import com.bookphone.app.ui.theme.ReaderScopedTheme
import com.bookphone.app.ui.theme.toPalette
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderThemedBottomSheet(
    palette: ReaderPalette?,
    onDismissRequest: () -> Unit,
    skipPartiallyExpanded: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartiallyExpanded)
    if (palette != null) {
        ReaderScopedTheme(palette = palette) {
            ModalBottomSheet(
                onDismissRequest = onDismissRequest,
                sheetState = sheetState,
                containerColor = palette.cardBg,
                contentColor = palette.text,
                dragHandle = {
                    BottomSheetDefaults.DragHandle(color = palette.secondaryText.copy(alpha = 0.45f))
                }
            ) {
                val view = LocalView.current
                SideEffect {
                    val window = (view.parent as? DialogWindowProvider)?.window
                    if (window != null) {
                        val controller = WindowCompat.getInsetsController(window, view)
                        controller.isAppearanceLightStatusBars = !palette.isDark
                        controller.isAppearanceLightNavigationBars = !palette.isDark
                    }
                }
                content()
            }
        }
    } else {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = sheetState,
            content = content
        )
    }
}

@Composable
fun ReaderAppearanceSheet(
    settings: ReaderSettings,
    palette: ReaderPalette,
    onUpdate: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onDismiss: () -> Unit
) {
    ReaderThemedBottomSheet(
        palette = palette,
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Reader Appearance",
                style = MaterialTheme.typography.titleLarge
            )

            // 4 book paper / night theme swatches
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ReaderThemeMode.entries.forEach { mode ->
                    val pal = mode.toPalette()
                    val selected = settings.readerTheme == mode
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onUpdate { it.copy(readerTheme = mode) } },
                        shape = RoundedCornerShape(14.dp),
                        color = pal.background,
                        border = BorderStroke(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary else pal.cardBorder
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 11.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Aa",
                                fontFamily = LiterataFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 18.sp,
                                color = pal.text
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = pal.label,
                                fontSize = 11.sp,
                                color = pal.secondaryText
                            )
                        }
                    }
                }
            }

            // Font family selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReaderFontOption.entries.forEach { fontOpt ->
                    FilterChip(
                        selected = settings.font == fontOpt,
                        onClick = { onUpdate { it.copy(font = fontOpt) } },
                        label = { Text(fontOpt.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            // Typography sliders
            SettingSliderRow(
                label = "Font size",
                valueLabel = "${settings.fontSizeSp.roundToInt()} pt",
                value = settings.fontSizeSp,
                range = 14f..28f,
                onValueChange = { v -> onUpdate { it.copy(fontSizeSp = v) } }
            )
            SettingSliderRow(
                label = "Line spacing",
                valueLabel = String.format("%.2f", settings.lineHeightMultiplier),
                value = settings.lineHeightMultiplier,
                range = 1.25f..1.95f,
                onValueChange = { v -> onUpdate { it.copy(lineHeightMultiplier = v) } }
            )
            SettingSliderRow(
                label = "Page margins",
                valueLabel = "${settings.horizontalMarginDp} dp",
                value = settings.horizontalMarginDp.toFloat(),
                range = 12f..40f,
                onValueChange = { v -> onUpdate { it.copy(horizontalMarginDp = v.roundToInt()) } }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            // Toggles
            SettingSwitchRow(
                label = "Justify text",
                checked = settings.justifyText,
                onCheckedChange = { c -> onUpdate { it.copy(justifyText = c) } }
            )
            SettingSwitchRow(
                label = "Continuous vertical scroll",
                checked = settings.scrollMode,
                onCheckedChange = { c -> onUpdate { it.copy(scrollMode = c) } }
            )
            SettingSwitchRow(
                label = "Volume keys turn pages",
                checked = settings.volumeKeyPaging,
                onCheckedChange = { c -> onUpdate { it.copy(volumeKeyPaging = c) } }
            )
            SettingSwitchRow(
                label = "Underline learning words",
                checked = settings.highlightLearningWords,
                onCheckedChange = { c -> onUpdate { it.copy(highlightLearningWords = c) } }
            )
            if (settings.highlightLearningWords) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Lookup Tiers",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    WordTierHighlightMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.wordTierMode == mode,
                            onClick = { onUpdate { it.copy(wordTierMode = mode) } },
                            label = { Text(mode.label, fontSize = 11.sp, maxLines = 1, softWrap = false) },
                            shape = RoundedCornerShape(9.dp)
                        )
                    }
                }
            }
            SettingSwitchRow(
                label = "Auto-save looked-up words",
                checked = settings.autoSaveTranslatedWords,
                onCheckedChange = { c -> onUpdate { it.copy(autoSaveTranslatedWords = c) } }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            SettingSwitchRow(
                label = "Color character names in text",
                checked = settings.highlightCharacterNames,
                onCheckedChange = { c -> onUpdate { it.copy(highlightCharacterNames = c) } }
            )
            SettingSwitchRow(
                label = "Chapter intro card (POV & scene)",
                checked = settings.showChapterIntroCard,
                onCheckedChange = { c -> onUpdate { it.copy(showChapterIntroCard = c) } }
            )
            SettingSwitchRow(
                label = "End-of-chapter debrief card",
                checked = settings.showChapterDebriefCard,
                onCheckedChange = { c -> onUpdate { it.copy(showChapterDebriefCard = c) } }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            SettingSwitchRow(
                label = "Bilingual Peek & Paragraph Edit mode",
                checked = settings.bilingualPeekMode,
                onCheckedChange = { c -> onUpdate { it.copy(bilingualPeekMode = c) } }
            )
            if (settings.bilingualPeekMode) {
                SettingSwitchRow(
                    label = "Show all original subtitles",
                    checked = settings.bilingualShowAllSubtitles,
                    onCheckedChange = { c -> onUpdate { it.copy(bilingualShowAllSubtitles = c) } }
                )
            }
        }
    }
}

@Composable
private fun SettingSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range
        )
    }
}

@Composable
private fun SettingSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun ReaderTocSheet(
    chapters: List<BookChapter>,
    currentChapterIndex: Int,
    palette: ReaderPalette,
    onSelectChapter: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    ReaderThemedBottomSheet(palette = palette, onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Table of Contents (${chapters.size})",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
            ) {
                items(chapters, key = { it.index }) { ch ->
                    val active = ch.index == currentChapterIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectChapter(ch.index)
                                onDismiss()
                            }
                            .background(
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else Color.Transparent
                            )
                            .padding(horizontal = 20.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (active) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = ch.title,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }
            }
        }
    }
}

@Composable
fun ReaderBookmarksSheet(
    bookTitle: String = "",
    bookmarks: List<BookmarkEntity>,
    highlights: List<QuoteHighlightEntity> = emptyList(),
    palette: ReaderPalette,
    onAddBookmark: () -> Unit,
    onHighlightCurrentParagraph: () -> Unit = {},
    onJumpBookmark: (BookmarkEntity) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onJumpHighlight: (QuoteHighlightEntity) -> Unit = {},
    onEditHighlight: (QuoteHighlightEntity) -> Unit = {},
    onOpenQuoteCard: (QuoteHighlightEntity) -> Unit = {},
    onDeleteHighlight: (Long) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableIntStateOf(0) } // 0 = Quotes & Notes, 1 = Bookmarks
    var exportStatus by remember { mutableStateOf<String?>(null) }

    val exportMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val md = QuoteExporter.buildObsidianMarkdown(
                    highlights = highlights,
                    documentTitle = bookTitle.ifBlank { "BookPhone Highlights" }
                )
                QuoteExporter.writeTextToUri(context, uri, md)
                    .onSuccess { exportStatus = "Saved Obsidian/Notion Markdown (${highlights.size} quotes)" }
                    .onFailure { exportStatus = it.message ?: "Export failed" }
            }
        }
    }

    val exportAnkiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/tab-separated-values")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val tsv = QuoteExporter.buildAnkiTsv(highlights)
                QuoteExporter.writeTextToUri(context, uri, tsv)
                    .onSuccess { exportStatus = "Saved Anki deck (${highlights.size} cards)" }
                    .onFailure { exportStatus = it.message ?: "Export failed" }
            }
        }
    }

    ReaderThemedBottomSheet(
        palette = palette,
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Notes & Bookmarks", style = MaterialTheme.typography.titleLarge)
                if (activeTab == 0) {
                    TextButton(
                        onClick = {
                            onDismiss()
                            onHighlightCurrentParagraph()
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Highlight")
                    }
                } else {
                    TextButton(onClick = onAddBookmark) {
                        Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    0 to "Quotes (${highlights.size})",
                    1 to "Bookmarks (${bookmarks.size})"
                ).forEach { (idx, label) ->
                    val sel = activeTab == idx
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { activeTab = idx },
                        shape = RoundedCornerShape(10.dp),
                        color = if (sel) palette.accent else palette.background.copy(alpha = 0.7f),
                        border = if (sel) null else BorderStroke(0.75.dp, palette.cardBorder)
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.5.sp,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (sel) Color.White else palette.text
                            )
                        }
                    }
                }
            }

            if (activeTab == 0) {
                if (highlights.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                exportMdLauncher.launch(QuoteExporter.suggestedFileName("highlights", bookTitle, "md"))
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 8.dp)
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Export .md", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                exportAnkiLauncher.launch(QuoteExporter.suggestedFileName("anki_quotes", bookTitle, "tsv"))
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 8.dp)
                        ) {
                            Icon(Icons.Rounded.School, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Anki (.tsv)", fontSize = 12.sp)
                        }
                    }
                }
                if (!exportStatus.isNullOrBlank()) {
                    Text(
                        text = exportStatus!!,
                        fontSize = 12.sp,
                        color = palette.accent
                    )
                }

                if (highlights.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "No colored quotes in this book yet. Tap any word -> Quote, or highlight the current paragraph below.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                onDismiss()
                                onHighlightCurrentParagraph()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Rounded.FormatQuote, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Highlight Current Paragraph")
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 400.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(highlights, key = { "hl_${it.id}" }) { hl ->
                            val marker = HighlightMarkerColor.fromKey(hl.colorKey)
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        onJumpHighlight(hl)
                                        onDismiss()
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = marker.fillColor(palette.isDark),
                                border = BorderStroke(0.75.dp, marker.ribbonColor.copy(alpha = 0.45f))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(4.dp)
                                            .fillMaxHeight()
                                            .background(marker.ribbonColor)
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 11.dp, vertical = 9.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = hl.quoteText,
                                            fontFamily = LiterataFontFamily,
                                            fontSize = 13.5.sp,
                                            lineHeight = 19.sp,
                                            color = palette.text,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (hl.noteText.isNotBlank()) {
                                            Text(
                                                text = "Note: ${hl.noteText}",
                                                fontSize = 12.sp,
                                                fontStyle = FontStyle.Italic,
                                                color = palette.secondaryText,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = hl.chapterTitle.ifBlank { "Ch. ${hl.chapterIndex + 1}" },
                                                fontSize = 11.sp,
                                                color = palette.secondaryText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Row {
                                                IconButton(
                                                    onClick = {
                                                        onDismiss()
                                                        onOpenQuoteCard(hl)
                                                    },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Image, contentDescription = "Quote Card", tint = palette.accent, modifier = Modifier.size(16.dp))
                                                }
                                                IconButton(
                                                    onClick = {
                                                        onDismiss()
                                                        onEditHighlight(hl)
                                                    },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Edit, contentDescription = "Edit Note", tint = palette.secondaryText, modifier = Modifier.size(16.dp))
                                                }
                                                IconButton(
                                                    onClick = { onDeleteHighlight(hl.id) },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete quote", tint = palette.secondaryText, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (bookmarks.isEmpty()) {
                    Text(
                        text = "No bookmarks yet. Tap Add to save your current reading spot.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 18.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                        items(bookmarks, key = { it.id }) { bm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onJumpBookmark(bm)
                                        onDismiss()
                                    }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bm.excerpt.ifBlank { "Chapter ${bm.chapterIndex + 1}, p. ${bm.pageIndex + 1}" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Chapter ${bm.chapterIndex + 1} · p. ${bm.pageIndex + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete bookmark",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FootnoteBottomSheet(
    text: String,
    palette: ReaderPalette,
    onDismiss: () -> Unit
) {
    ReaderThemedBottomSheet(palette = palette, onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            Text(
                text = "Footnote",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge.copy(fontFamily = LiterataFontFamily)
            )
        }
    }
}
