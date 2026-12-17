package com.bookphone.app.ui.notes

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.notes.HighlightMarkerColor
import com.bookphone.app.data.notes.QuoteCardGenerator
import com.bookphone.app.data.notes.QuoteCardTheme
import com.bookphone.app.data.notes.QuoteExporter
import com.bookphone.app.ui.reader.ReaderThemedBottomSheet
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.ReaderPalette
import kotlinx.coroutines.launch

data class QuoteHighlightDraft(
    val existingId: Long = 0L,
    val bookId: Long,
    val bookTitle: String,
    val bookAuthor: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val blockIndex: Int,
    val charOffset: Int,
    val sentenceOption: String = "",
    val paragraphOption: String = "",
    val initialQuoteText: String,
    val initialNoteText: String = "",
    val initialColor: HighlightMarkerColor = HighlightMarkerColor.AMBER,
    val initialTags: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuoteHighlightEditorSheet(
    draft: QuoteHighlightDraft,
    palette: ReaderPalette? = null,
    onSave: (quoteText: String, noteText: String, color: HighlightMarkerColor, tags: String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onOpenCardStudio: (QuoteHighlightEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val content: @Composable () -> Unit = {
        QuoteHighlightEditorBody(
            draft = draft,
            palette = palette,
            onSave = onSave,
            onDelete = onDelete,
            onOpenCardStudio = onOpenCardStudio
        )
    }
    if (palette != null) {
        ReaderThemedBottomSheet(
            palette = palette,
            onDismissRequest = onDismiss,
            skipPartiallyExpanded = true
        ) {
            content()
        }
    } else {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            content()
        }
    }
}

@Composable
private fun QuoteHighlightEditorBody(
    draft: QuoteHighlightDraft,
    palette: ReaderPalette?,
    onSave: (quoteText: String, noteText: String, color: HighlightMarkerColor, tags: String) -> Unit,
    onDelete: (() -> Unit)?,
    onOpenCardStudio: (QuoteHighlightEntity) -> Unit
) {
    var quoteText by remember(draft) { mutableStateOf(draft.initialQuoteText) }
    var noteText by remember(draft) { mutableStateOf(draft.initialNoteText) }
    var selectedColor by remember(draft) { mutableStateOf(draft.initialColor) }
    var tagsText by remember(draft) { mutableStateOf(draft.initialTags) }
    val hasTwoScopes = draft.sentenceOption.isNotBlank() &&
        draft.paragraphOption.isNotBlank() &&
        draft.sentenceOption.trim() != draft.paragraphOption.trim()
    var usingWholeParagraph by remember(draft) {
        mutableStateOf(draft.initialQuoteText.trim() == draft.paragraphOption.trim())
    }

    val isDark = palette?.isDark ?: (MaterialTheme.colorScheme.background.red < 0.3f)
    val primaryInk = palette?.text ?: MaterialTheme.colorScheme.onSurface
    val secondaryInk = palette?.secondaryText ?: MaterialTheme.colorScheme.onSurfaceVariant
    val cardBorder = palette?.cardBorder ?: MaterialTheme.colorScheme.outlineVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.FormatQuote,
                    contentDescription = null,
                    tint = selectedColor.ribbonColor,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = if (draft.existingId > 0L) "Edit Highlight & Note" else "Highlight & Margin Note",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryInk
                    )
                    Text(
                        text = "${draft.bookTitle} · ${draft.chapterTitle.ifBlank { "Ch. ${draft.chapterIndex + 1}" }}",
                        fontSize = 11.5.sp,
                        color = secondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (onDelete != null && draft.existingId > 0L) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete highlight",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // 4 Soft Editorial Highlighter Markers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HighlightMarkerColor.entries.forEach { marker ->
                val selected = selectedColor == marker
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { selectedColor = marker },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) marker.fillColor(isDark) else Color.Transparent,
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 0.75.dp,
                        color = if (selected) marker.ribbonColor else cardBorder
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(marker.swatchColor)
                                .border(
                                    width = if (selected) 2.dp else 0.dp,
                                    color = if (selected) Color.White else Color.Transparent,
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = marker.label,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Text(
                            text = marker.shortLabel,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) primaryInk else secondaryInk,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Optional scope toggle: Sentence vs Whole Paragraph
        if (hasTwoScopes) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !usingWholeParagraph,
                    onClick = {
                        usingWholeParagraph = false
                        quoteText = draft.sentenceOption.trim()
                    },
                    label = { Text("Sentence", fontSize = 12.sp) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                )
                FilterChip(
                    selected = usingWholeParagraph,
                    onClick = {
                        usingWholeParagraph = true
                        quoteText = draft.paragraphOption.trim()
                    },
                    label = { Text("Whole Paragraph", fontSize = 12.sp) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                )
            }
        }

        // Highlighted quote preview box with colored marker ribbon
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = selectedColor.fillColor(isDark),
            border = BorderStroke(0.75.dp, selectedColor.ribbonColor.copy(alpha = 0.5f))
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
                        .background(selectedColor.ribbonColor)
                )
                Text(
                    text = quoteText.trim(),
                    fontFamily = LiterataFontFamily,
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                    color = primaryInk,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }

        // Personal margin note / commentary field
        OutlinedTextField(
            value = noteText,
            onValueChange = { noteText = it },
            label = { Text("Margin Note (optional)") },
            placeholder = { Text("Add your thoughts, translation nuance, or commentary...") },
            minLines = 2,
            maxLines = 5,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        // Optional comma-separated tags for Obsidian/Anki
        OutlinedTextField(
            value = tagsText,
            onValueChange = { tagsText = it },
            label = { Text("Tags (optional)") },
            placeholder = { Text("insight, vocabulary, metaphor") },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val cleanQ = quoteText.trim()
                    if (cleanQ.isNotEmpty()) {
                        val previewEntity = QuoteHighlightEntity(
                            id = draft.existingId,
                            bookId = draft.bookId,
                            bookTitle = draft.bookTitle,
                            bookAuthor = draft.bookAuthor,
                            chapterIndex = draft.chapterIndex,
                            chapterTitle = draft.chapterTitle,
                            blockIndex = draft.blockIndex,
                            charOffset = draft.charOffset,
                            quoteText = cleanQ,
                            noteText = noteText.trim(),
                            colorKey = selectedColor.key,
                            tags = tagsText.trim()
                        )
                        onSave(cleanQ, noteText.trim(), selectedColor, tagsText.trim())
                        onOpenCardStudio(previewEntity)
                    }
                },
                enabled = quoteText.isNotBlank(),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 11.dp)
            ) {
                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Quote Card", maxLines = 1)
            }

            Button(
                onClick = {
                    val cleanQ = quoteText.trim()
                    if (cleanQ.isNotEmpty()) {
                        onSave(cleanQ, noteText.trim(), selectedColor, tagsText.trim())
                    }
                },
                enabled = quoteText.isNotBlank(),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 11.dp)
            ) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save", maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuoteCardStudioSheet(
    quote: QuoteHighlightEntity,
    palette: ReaderPalette? = null,
    onDismiss: () -> Unit
) {
    val content: @Composable () -> Unit = {
        QuoteCardStudioBody(quote = quote, palette = palette)
    }
    if (palette != null) {
        ReaderThemedBottomSheet(
            palette = palette,
            onDismissRequest = onDismiss,
            skipPartiallyExpanded = true
        ) {
            content()
        }
    } else {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            content()
        }
    }
}

@Composable
private fun QuoteCardStudioBody(
    quote: QuoteHighlightEntity,
    palette: ReaderPalette?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val defaultTheme = remember(quote.colorKey) {
        QuoteCardTheme.recommendedFor(HighlightMarkerColor.fromKey(quote.colorKey))
    }
    var selectedTheme by remember(quote.id) { mutableStateOf(defaultTheme) }
    var includeNote by remember(quote.id) { mutableStateOf(quote.noteText.isNotBlank()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }

    // Render WYSIWYG preview bitmap using the exact Canvas engine
    val previewBitmap = remember(quote, selectedTheme, includeNote) {
        QuoteCardGenerator.renderBitmap(
            quote = quote,
            theme = selectedTheme,
            includeNote = includeNote,
            width = 540,
            height = 675
        )
    }
    DisposableEffect(previewBitmap) {
        onDispose { previewBitmap.recycle() }
    }

    val savePngLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                QuoteCardGenerator.saveCardPngToUri(context, uri, quote, selectedTheme, includeNote)
                    .onSuccess {
                        statusMsg = "Saved 1080x1350 editorial PNG card"
                        statusError = false
                    }
                    .onFailure { err ->
                        statusMsg = err.message ?: "Could not save PNG"
                        statusError = true
                    }
            }
        }
    }

    val primaryInk = palette?.text ?: MaterialTheme.colorScheme.onSurface
    val secondaryInk = palette?.secondaryText ?: MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = palette?.accent ?: MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = "Quote Card Studio",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = primaryInk
                )
                Text(
                    text = "1080 x 1350 editorial PNG · Ready to share or save",
                    fontSize = 11.5.sp,
                    color = secondaryInk
                )
            }
        }

        // Live WYSIWYG Editorial Card Preview
        Image(
            bitmap = previewBitmap.asImageBitmap(),
            contentDescription = "Quote card preview",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth(0.76f)
                .aspectRatio(0.8f)
                .shadow(10.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
        )

        // 4 Editorial Card Theme chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            QuoteCardTheme.entries.forEach { t ->
                val sel = selectedTheme == t
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { selectedTheme = t },
                    shape = RoundedCornerShape(10.dp),
                    color = Color(t.bgTop),
                    border = BorderStroke(
                        width = if (sel) 2.dp else 0.75.dp,
                        color = if (sel) Color(t.accentColor) else Color(t.frameColor)
                    )
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = t.label.substringBefore(' '),
                            fontSize = 11.5.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            color = Color(t.quoteTextColor),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (quote.noteText.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Include margin note on card",
                    fontSize = 13.5.sp,
                    color = primaryInk
                )
                Switch(
                    checked = includeNote,
                    onCheckedChange = { includeNote = it }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val name = QuoteExporter.suggestedFileName("quote_card", quote.bookTitle, "png")
                    savePngLauncher.launch(name)
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 11.dp)
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save PNG", maxLines = 1)
            }
            Button(
                onClick = {
                    scope.launch {
                        QuoteCardGenerator.shareCardPng(context, quote, selectedTheme, includeNote)
                            .onSuccess {
                                statusMsg = "Opened share sheet"
                                statusError = false
                            }
                            .onFailure { err ->
                                statusMsg = err.message ?: "Unable to share image"
                                statusError = true
                            }
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 11.dp)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Share Image", maxLines = 1)
            }
        }

        if (!statusMsg.isNullOrBlank()) {
            Text(
                text = statusMsg!!,
                fontSize = 12.sp,
                color = if (statusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
            )
        }
    }
}
