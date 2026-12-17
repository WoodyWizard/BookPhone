package com.bookphone.app.ui.notes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.notes.HighlightMarkerColor
import com.bookphone.app.data.notes.QuoteExporter
import com.bookphone.app.ui.theme.EmptyPlaceholder
import com.bookphone.app.ui.theme.LiterataFontFamily
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun QuotesScreen(
    viewModel: QuotesViewModel,
    onJumpToBookPosition: (bookId: Long, chapterIndex: Int, charOffset: Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val allHighlights by viewModel.allHighlights.collectAsStateWithLifecycle()
    val highlights by viewModel.filteredHighlights.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val colorFilter by viewModel.colorFilter.collectAsStateWithLifecycle()
    val onlyWithNotes by viewModel.onlyWithNotes.collectAsStateWithLifecycle()

    var editingItem by remember { mutableStateOf<QuoteHighlightEntity?>(null) }
    var cardStudioItem by remember { mutableStateOf<QuoteHighlightEntity?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }

    val exportMdLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val md = QuoteExporter.buildObsidianMarkdown(
                    highlights = highlights,
                    documentTitle = "BookPhone Reading Highlights"
                )
                QuoteExporter.writeTextToUri(context, uri, md)
                    .onSuccess {
                        statusMessage = "Exported ${highlights.size} quote(s) to Obsidian/Notion Markdown (.md)"
                        statusError = false
                    }
                    .onFailure {
                        statusMessage = it.message ?: "Markdown export failed"
                        statusError = true
                    }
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
                    .onSuccess {
                        statusMessage = "Exported ${highlights.size} quote card(s) to Anki (.tsv)"
                        statusError = false
                    }
                    .onFailure {
                        statusMessage = it.message ?: "Anki export failed"
                        statusError = true
                    }
            }
        }
    }

    val uniqueBookCount = remember(allHighlights) { allHighlights.map { it.bookId }.distinct().size }
    val notesCount = remember(allHighlights) { allHighlights.count { it.noteText.isNotBlank() } }
    val isDark = MaterialTheme.colorScheme.background.red < 0.3f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Editorial Header + Export .md / Anki pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Quotes & Notes",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1
                )
                Text(
                    text = "${allHighlights.size} quotes · $notesCount notes · $uniqueBookCount books",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (highlights.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                exportMdLauncher.launch(QuoteExporter.suggestedFileName("bookphone_quotes", null, "md"))
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = "Export Markdown",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = ".md",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                exportAnkiLauncher.launch(QuoteExporter.suggestedFileName("bookphone_anki_quotes", null, "tsv"))
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.School,
                                contentDescription = "Export Anki",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Anki",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Compact Search Bar across all quotes, margin notes, books & tags
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .height(42.dp),
            shape = RoundedCornerShape(13.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search quotes, margin notes, books, tags...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = viewModel::updateSearchQuery,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { viewModel.updateSearchQuery("") },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // 4 Soft Marker Filter Strip + With Notes toggle
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            item(key = "all") {
                val sel = colorFilter == null && !onlyWithNotes
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .clickable {
                            viewModel.selectColorFilter(null)
                            if (onlyWithNotes) viewModel.toggleOnlyWithNotes()
                        },
                    shape = RoundedCornerShape(18.dp),
                    color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = if (sel) null else BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = "All (${allHighlights.size})",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
            }

            items(HighlightMarkerColor.entries, key = { it.key }) { marker ->
                val sel = colorFilter == marker
                val cnt = allHighlights.count { it.colorKey.equals(marker.key, ignoreCase = true) }
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { viewModel.selectColorFilter(marker) },
                    shape = RoundedCornerShape(18.dp),
                    color = if (sel) marker.fillColor(isDark) else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        if (sel) 1.3.dp else 0.75.dp,
                        if (sel) marker.ribbonColor else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(marker.swatchColor)
                        )
                        Text(
                            text = if (cnt > 0) "${marker.shortLabel} $cnt" else marker.shortLabel,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            item(key = "with_notes") {
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { viewModel.toggleOnlyWithNotes() },
                    shape = RoundedCornerShape(18.dp),
                    color = if (onlyWithNotes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = if (onlyWithNotes) null else BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = "Notes ($notesCount)",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (onlyWithNotes) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (onlyWithNotes) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(10.dp),
                color = if (statusError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = statusMessage!!,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (statusError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { statusMessage = null }, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        if (allHighlights.isEmpty()) {
            EmptyPlaceholder(
                title = "Your Quote & Note Library",
                subtitle = "Highlight memorable passages in any book using 4 soft markers (tap any word -> Quote, or open Notes -> Highlight), add margin notes, export to Obsidian/Notion or Anki, and create shareable Quote Cards."
            )
        } else if (highlights.isEmpty()) {
            EmptyPlaceholder(
                title = "No matching quotes",
                subtitle = "Try clearing your search text or marker color filter above."
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(highlights, key = { "qfeed_${it.id}" }) { item ->
                    QuoteFeedCard(
                        item = item,
                        isDark = isDark,
                        onOpenInBook = { onJumpToBookPosition(item.bookId, item.chapterIndex, item.charOffset) },
                        onOpenQuoteCard = { cardStudioItem = item },
                        onEdit = { editingItem = item },
                        onDelete = { viewModel.deleteHighlight(item.id) }
                    )
                }
            }
        }
    }

    editingItem?.let { item ->
        QuoteHighlightEditorSheet(
            draft = QuoteHighlightDraft(
                existingId = item.id,
                bookId = item.bookId,
                bookTitle = item.bookTitle,
                bookAuthor = item.bookAuthor,
                chapterIndex = item.chapterIndex,
                chapterTitle = item.chapterTitle,
                blockIndex = item.blockIndex,
                charOffset = item.charOffset,
                initialQuoteText = item.quoteText,
                initialNoteText = item.noteText,
                initialColor = HighlightMarkerColor.fromKey(item.colorKey),
                initialTags = item.tags
            ),
            palette = null,
            onSave = { qText, nText, color, tags ->
                viewModel.updateHighlight(item, qText, nText, color, tags)
                editingItem = null
            },
            onDelete = {
                viewModel.deleteHighlight(item.id)
                editingItem = null
            },
            onOpenCardStudio = { updated ->
                editingItem = null
                cardStudioItem = updated
            },
            onDismiss = { editingItem = null }
        )
    }

    cardStudioItem?.let { target ->
        QuoteCardStudioSheet(
            quote = target,
            palette = null,
            onDismiss = { cardStudioItem = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuoteFeedCard(
    item: QuoteHighlightEntity,
    isDark: Boolean,
    onOpenInBook: () -> Unit,
    onOpenQuoteCard: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val marker = HighlightMarkerColor.fromKey(item.colorKey)
    val dateLabel = remember(item.updatedAt) {
        SimpleDateFormat("MMM d", Locale.US).format(Date(item.updatedAt))
    }
    val tags = remember(item.tags) { QuoteExporter.parseTags(item.tags) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, marker.ribbonColor.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(4.5.dp)
                    .fillMaxHeight()
                    .background(marker.ribbonColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Book title + chapter + marker pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.bookTitle,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = LiterataFontFamily,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildList {
                                if (item.bookAuthor.isNotBlank()) add(item.bookAuthor)
                                add(item.chapterTitle.ifBlank { "Ch. ${item.chapterIndex + 1}" })
                                add(dateLabel)
                            }.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = marker.fillColor(isDark)
                    ) {
                        Text(
                            text = marker.shortLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = marker.ribbonColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                // Highlighted passage in warm editorial serif
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenInBook),
                    shape = RoundedCornerShape(10.dp),
                    color = marker.fillColor(isDark)
                ) {
                    Text(
                        text = "\u201C${item.quoteText.trim()}\u201D",
                        fontFamily = LiterataFontFamily,
                        fontSize = 14.5.sp,
                        lineHeight = 21.5.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp)
                    )
                }

                // Margin note callout (if present)
                if (item.noteText.isNotBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                            Text(
                                text = "MARGIN NOTE",
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.7.sp,
                                color = marker.ribbonColor
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = item.noteText.trim(),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontStyle = FontStyle.Italic,
                                    lineHeight = 18.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (tags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tags.forEach { tag ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Text(
                                    text = "#$tag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                // Compact Action Strip: Open in Book | Quote Card PNG | Edit | Delete
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenInBook),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Jump",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(onClick = onOpenQuoteCard),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Image,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Quote Card",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                    Row {
                        IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit highlight",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete highlight",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
