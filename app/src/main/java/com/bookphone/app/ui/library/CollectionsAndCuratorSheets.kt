package com.bookphone.app.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.companion.CharacterSemanticPalette
import com.bookphone.app.data.db.BookCollectionEntity
import com.bookphone.app.data.db.BookCollectionItemEntity
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.ExternalBookRatingEntity
import com.bookphone.app.data.db.LibraryTasteProfileEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.smartlib.CuratedRoadmapDraft
import com.bookphone.app.data.smartlib.CuratorTemplate
import com.bookphone.app.data.smartlib.LocalTasteDna
import com.bookphone.app.data.smartlib.MetadataEnricher
import com.bookphone.app.ui.theme.BookCoverArt
import com.bookphone.app.ui.theme.EmptyPlaceholder
import com.bookphone.app.ui.theme.LiterataFontFamily
import kotlin.math.roundToInt

fun collectionAccentColor(key: String): Color = when (key.lowercase()) {
    "sage" -> Color(0xFF3E7B56)
    "cobalt" -> Color(0xFF34689E)
    "plum" -> Color(0xFF764D9C)
    "amber" -> Color(0xFFB37618)
    "slate" -> Color(0xFF566573)
    else -> Color(0xFFB85D3B) // terracotta default
}

private val COLLECTION_ACCENT_KEYS = listOf("terracotta", "sage", "cobalt", "plum", "amber", "slate")

@Composable
fun CollectionsTabContent(
    collections: List<BookCollectionEntity>,
    itemsByCollection: Map<Long, List<BookCollectionItemEntity>>,
    booksById: Map<Long, BookEntity>,
    tasteDna: LocalTasteDna,
    tasteProfile: LibraryTasteProfileEntity?,
    onOpenAiCurator: () -> Unit,
    onCreateManualCollection: () -> Unit,
    onOpenTasteDna: () -> Unit,
    onOpenRatedBooksHub: (openMyRatings: Boolean) -> Unit,
    onOpenCollection: (BookCollectionEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Compact Taste DNA Summary Card
        item(key = "taste_dna_banner") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenTasteDna),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tasteProfile?.archetype?.ifBlank { "Your Library Taste DNA" }
                                ?: "Your Library Taste DNA",
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = LiterataFontFamily),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val genresPreview = tasteDna.topGenres.take(3).joinToString(" · ") { it.first }
                        Text(
                            text = buildString {
                                append("${tasteDna.finishedCount} finished")
                                if (tasteDna.totalRatedCount > 0) append(" · ★ ${tasteDna.totalRatedCount} rated")
                                append(" · ${tasteDna.quotesCount} quotes · EN ${tasteDna.cefrLabel}")
                                if (genresPreview.isNotBlank()) append(" · $genresPreview")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Primary dual CTA: AI Library Curator + Manual Collection
        item(key = "curator_and_manual_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onOpenAiCurator,
                    modifier = Modifier.weight(1.15f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("AI Curator", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = onCreateManualCollection,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("New List", maxLines = 1, softWrap = false)
                }
            }
        }

        // Compact "Rate Online & My Ratings" quick card so users can rate any book outside their phone to train AI
        item(key = "rate_books_online_strip") {
            val gold = starGoldColor(androidx.compose.foundation.isSystemInDarkTheme())
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onOpenRatedBooksHub(false) },
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, gold.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = gold,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (tasteDna.totalRatedCount > 0) {
                                "Book Ratings (${tasteDna.totalRatedCount}) · Rate Online"
                            } else {
                                "Rate Books Online to Train AI"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (tasteDna.totalRatedCount > 0) {
                                "${tasteDna.ratedLibraryCount} in library · ${tasteDna.ratedExternalCount} online · Avg ★${String.format("%.1f", tasteDna.averageRating)}"
                            } else {
                                "Search OpenLibrary & FantLab or log books you already read"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = gold.copy(alpha = 0.14f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Rounded.Language, contentDescription = null, tint = gold, modifier = Modifier.size(13.dp))
                            Text("Rate", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = gold)
                        }
                    }
                }
            }
        }

        if (collections.isEmpty()) {
            item(key = "collections_empty") {
                EmptyPlaceholder(
                    title = "No collections yet",
                    subtitle = "Create manual shelves & reading vectors, or let the AI Curator build a step-by-step roadmap from your library."
                )
            }
        } else {
            items(collections, key = { "col_${it.id}" }) { col ->
                val items = itemsByCollection[col.id].orEmpty()
                val ownedBooks = items.mapNotNull { it.bookId?.let { id -> booksById[id] } }
                val finishedOwned = ownedBooks.count { it.readingStatus == ReadingStatus.FINISHED }
                val missingCount = items.count { it.bookId == null }
                val accent = collectionAccentColor(col.accentColorKey)
                val progress = if (ownedBooks.isEmpty()) 0f else finishedOwned.toFloat() / ownedBooks.size.toFloat()

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onOpenCollection(col) },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(accent)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = col.title,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = LiterataFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append("${ownedBooks.size} in library")
                                        if (missingCount > 0) append(" · +$missingCount suggested")
                                        if (ownedBooks.isNotEmpty()) append(" · $finishedOwned/${ownedBooks.size} read")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = accent.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = if (col.isAiGenerated) "AI Roadmap" else if (col.isOrderedRoadmap) "Vector" else "Shelf",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        if (col.description.isNotBlank()) {
                            Text(
                                text = col.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (ownedBooks.isNotEmpty()) {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = accent
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryCuratorSheet(
    totalBooksCount: Int,
    totalRatedCount: Int = 0,
    externalRatingsByKey: Map<String, ExternalBookRatingEntity> = emptyMap(),
    draft: CuratedRoadmapDraft?,
    isLoading: Boolean,
    errorMessage: String?,
    onGenerate: (template: CuratorTemplate?, customQuestion: String, langFilter: String?, includeMissing: Boolean) -> Unit,
    onSaveDraft: (CuratedRoadmapDraft) -> Unit,
    onOpenBookDetail: (Long) -> Unit,
    onRateMissingBook: (title: String, author: String, existingRating: Int, existingNote: String) -> Unit = { _, _, _, _ -> },
    onOpenRatedBooksHub: () -> Unit = {},
    onDismiss: () -> Unit
) {
    var selectedTemplate by remember { mutableStateOf<CuratorTemplate?>(CuratorTemplate.PHILOSOPHY_LADDER) }
    var customQuestion by remember { mutableStateOf("") }
    var selectedLang by remember { mutableStateOf<String?>(null) }
    var includeMissing by remember { mutableStateOf(true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("AI Library Curator", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = buildString {
                            append("Analyzes your $totalBooksCount-book library")
                            if (totalRatedCount > 0) append(" + $totalRatedCount ratings")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val gold = starGoldColor(androidx.compose.foundation.isSystemInDarkTheme())
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .clickable(onClick = onOpenRatedBooksHub),
                    shape = RoundedCornerShape(9.dp),
                    color = gold.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = gold, modifier = Modifier.size(13.dp))
                        Text(
                            text = if (totalRatedCount > 0) "$totalRatedCount rated" else "Rate",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = gold
                        )
                    }
                }
            }

            // 7 one-tap templates
            Text("Quick Templates", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(CuratorTemplate.entries) { tpl ->
                    FilterChip(
                        selected = selectedTemplate == tpl && customQuestion.isBlank(),
                        onClick = {
                            selectedTemplate = tpl
                            customQuestion = ""
                        },
                        label = { Text(tpl.title, fontSize = 12.sp) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }
            if (selectedTemplate != null && customQuestion.isBlank()) {
                Text(
                    text = selectedTemplate!!.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Free-form library question
            OutlinedTextField(
                value = customQuestion,
                onValueChange = { customQuestion = it },
                label = { Text("Or ask anything about your library (RU / EN)") },
                placeholder = { Text("e.g. Хочу изучить стоицизм: с чего начать и по сложности?") },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            // Language scope + Missing classics toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(null to "Any Lang", "en" to "EN", "ru" to "RU").forEach { (code, label) ->
                    FilterChip(
                        selected = selectedLang == code,
                        onClick = { selectedLang = code },
                        label = { Text(label, fontSize = 12.sp) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Suggest 1-2 missing classics", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Mostly your own books, plus optional gaps to consider adding",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = includeMissing, onCheckedChange = { includeMissing = it })
            }

            Button(
                onClick = {
                    onGenerate(
                        if (customQuestion.isBlank()) selectedTemplate else null,
                        customQuestion,
                        selectedLang,
                        includeMissing
                    )
                },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 13.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Curating reading vector...")
                } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Build Reading Roadmap")
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // Curated Roadmap Result Preview + 1-tap Save as Collection
            if (draft != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                val accent = collectionAccentColor(draft.accentColorKey)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = draft.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFamily = LiterataFontFamily,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        if (draft.description.isNotBlank()) {
                            Text(
                                text = draft.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                draft.steps.forEachIndexed { idx, step ->
                    val owned = step.book
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(enabled = owned != null) { owned?.let { onOpenBookDetail(it.id) } },
                        shape = RoundedCornerShape(14.dp),
                        color = if (owned != null) {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        border = BorderStroke(
                            width = 0.75.dp,
                            color = if (owned != null) {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                            } else {
                                accent.copy(alpha = 0.45f)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(if (owned != null) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (owned != null) "${idx + 1}" else "+",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (owned != null) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = owned?.title ?: step.missingTitle,
                                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = LiterataFontFamily),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (owned != null) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            text = if (owned != null) step.stepTag.ifBlank { "Step ${idx + 1}" } else "Not in library",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (owned != null) accent else MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = owned?.authorNormalized ?: step.missingAuthor,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (step.rationale.isNotBlank()) {
                                    Text(
                                        text = step.rationale,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (owned == null && step.missingTitle.isNotBlank()) {
                                    val extKey = MetadataEnricher.canonicalExternalKey(step.missingTitle, step.missingAuthor)
                                    val extRated = externalRatingsByKey[extKey]
                                    val gold = starGoldColor(androidx.compose.foundation.isSystemInDarkTheme())
                                    Spacer(Modifier.height(2.dp))
                                    Surface(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                onRateMissingBook(
                                                    step.missingTitle,
                                                    step.missingAuthor,
                                                    extRated?.rating ?: 0,
                                                    extRated?.reviewNote.orEmpty()
                                                )
                                            },
                                        shape = RoundedCornerShape(8.dp),
                                        color = gold.copy(alpha = 0.14f)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.Star, contentDescription = null, tint = gold, modifier = Modifier.size(12.dp))
                                            Text(
                                                text = if (extRated != null) "Rated ${extRated.rating}/5 · Edit" else "Already read? Rate",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = gold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = { onSaveDraft(draft) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 13.dp)
                ) {
                    Icon(Icons.Rounded.CollectionsBookmark, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save as Collection")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionDetailSheet(
    collection: BookCollectionEntity,
    items: List<BookCollectionItemEntity>,
    booksById: Map<Long, BookEntity>,
    allBooks: List<BookEntity>,
    externalRatingsByKey: Map<String, ExternalBookRatingEntity> = emptyMap(),
    onOpenBook: (Long) -> Unit,
    onAddBookToCollection: (bookId: Long, rationale: String, stepTag: String) -> Unit,
    onRemoveItem: (itemId: Long) -> Unit,
    onMoveItem: (itemId: Long, moveUp: Boolean) -> Unit,
    onUpdateItemNote: (itemId: Long, rationale: String, stepTag: String) -> Unit,
    onRateMissingBook: (title: String, author: String, existingRating: Int, existingNote: String) -> Unit = { _, _, _, _ -> },
    onDeleteCollection: () -> Unit,
    onDismiss: () -> Unit
) {
    var showAddBookPicker by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<BookCollectionItemEntity?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val accent = collectionAccentColor(collection.accentColorKey)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(5.dp)
                        .height(36.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(accent)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = collection.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = LiterataFontFamily)
                    )
                    if (collection.description.isNotBlank()) {
                        Text(
                            text = collection.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = { showAddBookPicker = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add book", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete collection")
                }
            }

            if (items.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("This collection is empty.", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = { showAddBookPicker = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Add Books from Library")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(items, key = { _, it -> it.id }) { idx, item ->
                        val book = item.bookId?.let { booksById[it] }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = book != null) { book?.let { onOpenBook(it.id) } },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                0.75.dp,
                                if (book != null) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                else accent.copy(alpha = 0.45f)
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (book != null) {
                                    BookCoverArt(
                                        title = book.title,
                                        author = book.authorNormalized,
                                        coverPath = book.coverPath,
                                        colorSeed = book.coverColorSeed,
                                        modifier = Modifier.size(width = 44.dp, height = 64.dp),
                                        cornerRadius = 7.dp
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 44.dp, height = 64.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(accent.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.MenuBook,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (collection.isOrderedRoadmap) {
                                            Text(
                                                text = "#${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = accent
                                            )
                                        }
                                        if (item.stepTag.isNotBlank()) {
                                            Surface(
                                                shape = RoundedCornerShape(5.dp),
                                                color = accent.copy(alpha = 0.14f)
                                            ) {
                                                Text(
                                                    text = item.stepTag,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = accent,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        if (book?.readingStatus == ReadingStatus.FINISHED) {
                                            Icon(
                                                Icons.Rounded.Check,
                                                contentDescription = "Finished",
                                                tint = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        if (book != null && book.userRating > 0) {
                                            RatingBadgePill(rating = book.userRating)
                                        }
                                    }
                                    Text(
                                        text = book?.title ?: item.missingTitle.ifBlank { "Missing recommendation" },
                                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = LiterataFontFamily),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = book?.authorNormalized ?: item.missingAuthor,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (item.rationale.isNotBlank()) {
                                        Text(
                                            text = item.rationale,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (book == null && item.missingTitle.isNotBlank()) {
                                        val extKey = MetadataEnricher.canonicalExternalKey(item.missingTitle, item.missingAuthor)
                                        val extRated = externalRatingsByKey[extKey]
                                        val gold = starGoldColor(androidx.compose.foundation.isSystemInDarkTheme())
                                        Surface(
                                            modifier = Modifier
                                                .padding(top = 3.dp)
                                                .clip(RoundedCornerShape(7.dp))
                                                .clickable {
                                                    onRateMissingBook(
                                                        item.missingTitle,
                                                        item.missingAuthor,
                                                        extRated?.rating ?: 0,
                                                        extRated?.reviewNote.orEmpty()
                                                    )
                                                },
                                            shape = RoundedCornerShape(7.dp),
                                            color = gold.copy(alpha = 0.14f)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                                            ) {
                                                Icon(Icons.Rounded.Star, contentDescription = null, tint = gold, modifier = Modifier.size(11.dp))
                                                Text(
                                                    text = if (extRated != null) "Rated ${extRated.rating}/5" else "Rate",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = gold
                                                )
                                            }
                                        }
                                    }
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    if (collection.isOrderedRoadmap && idx > 0) {
                                        IconButton(onClick = { onMoveItem(item.id, true) }, modifier = Modifier.size(26.dp)) {
                                            Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    if (collection.isOrderedRoadmap && idx < items.lastIndex) {
                                        IconButton(onClick = { onMoveItem(item.id, false) }, modifier = Modifier.size(26.dp)) {
                                            Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    IconButton(onClick = { editingItem = item }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "Edit note", modifier = Modifier.size(14.dp))
                                    }
                                    IconButton(onClick = { onRemoveItem(item.id) }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddBookPicker) {
        val existingIds = remember(items) { items.mapNotNull { it.bookId }.toSet() }
        var filter by remember { mutableStateOf("") }
        val filtered = remember(allBooks, filter, existingIds) {
            val q = filter.trim().lowercase()
            allBooks.filter { b ->
                b.id !in existingIds &&
                    (q.isEmpty() || b.title.lowercase().contains(q) || b.authorNormalized.lowercase().contains(q))
            }.take(40)
        }
        AlertDialog(
            onDismissRequest = { showAddBookPicker = false },
            title = { Text("Add Books to \"${collection.title}\"") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = filter,
                        onValueChange = { filter = it },
                        placeholder = { Text("Filter library...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(filtered, key = { it.id }) { b ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onAddBookToCollection(b.id, "", "")
                                        showAddBookPicker = false
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(b.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(b.authorNormalized, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddBookPicker = false }) { Text("Close") }
            }
        )
    }

    editingItem?.let { item ->
        var noteText by remember(item.id) { mutableStateOf(item.rationale) }
        var tagText by remember(item.id) { mutableStateOf(item.stepTag) }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            title = { Text("Edit Step Note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = tagText,
                        onValueChange = { tagText = it },
                        label = { Text("Step tag (Entry, Core, Deep...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("Note / Rationale") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateItemNote(item.id, noteText.trim(), tagText.trim())
                        editingItem = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingItem = null }) { Text("Cancel") }
            }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete collection?") },
            text = { Text("Delete \"${collection.title}\"? Your books themselves stay untouched.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDeleteCollection()
                        onDismiss()
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun CreateCollectionDialog(
    onCreate: (title: String, description: String, accentKey: String, isOrdered: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var accentKey by remember { mutableStateOf("terracotta") }
    var isOrdered by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Reading Collection") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Name") },
                    placeholder = { Text("e.g. Stoicism Roadmap, Cozy Autumn...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    COLLECTION_ACCENT_KEYS.forEach { key ->
                        val c = collectionAccentColor(key)
                        val sel = key == accentKey
                        Box(
                            modifier = Modifier
                                .size(if (sel) 28.dp else 24.dp)
                                .clip(CircleShape)
                                .background(c)
                                .clickable { accentKey = key },
                            contentAlignment = Alignment.Center
                        ) {
                            if (sel) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Ordered reading roadmap", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isOrdered, onCheckedChange = { isOrdered = it })
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (title.isNotBlank()) {
                        onCreate(title.trim(), description.trim(), accentKey, isOrdered)
                        onDismiss()
                    }
                },
                enabled = title.isNotBlank()
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TasteDnaSheet(
    dna: LocalTasteDna,
    aiProfile: LibraryTasteProfileEntity?,
    isGeneratingAi: Boolean,
    aiError: String?,
    onGenerateAiPortrait: () -> Unit,
    onCurateFromDna: () -> Unit,
    onOpenRatedBooksHub: () -> Unit = {},
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                Column {
                    Text("Library Taste DNA", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "${dna.totalBooks} books · ${dna.finishedCount} finished · ${dna.quotesCount} quotes",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Metrics strip
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    DnaMetric("${dna.finishedCount}", "Finished")
                    DnaMetric("${dna.totalRatedCount}", "Rated")
                    DnaMetric(dna.cefrLabel, "EN Level")
                    DnaMetric("${dna.vocabCardsCount}", "Cards")
                }
            }

            if (dna.topRatedBooks.isNotEmpty()) {
                val gold = starGoldColor(androidx.compose.foundation.isSystemInDarkTheme())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Top Rated Favorites", style = MaterialTheme.typography.labelLarge)
                    TextButton(
                        onClick = {
                            onDismiss()
                            onOpenRatedBooksHub()
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                    ) {
                        Text("Manage (${dna.totalRatedCount})", style = MaterialTheme.typography.labelMedium)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    dna.topRatedBooks.forEach { (title, _, stars) ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = gold.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "★$stars $title",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            } else {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onOpenRatedBooksHub()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Rate Library or Online Books to Train DNA")
                }
            }

            if (dna.topGenres.isNotEmpty()) {
                Text("Top Genres", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    dna.topGenres.forEach { (genre, _) ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Text(
                                text = genre,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (dna.topAuthors.isNotEmpty()) {
                Text("Core Authors", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    dna.topAuthors.forEach { (author, _) ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = author,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (aiProfile != null && aiProfile.archetype.isNotBlank()) {
                val themes = remember(aiProfile.favoriteThemesJson) {
                    CharacterSemanticPalette.parseStringListJson(aiProfile.favoriteThemesJson)
                }
                val blindSpots = remember(aiProfile.blindSpotsJson) {
                    CharacterSemanticPalette.parseStringListJson(aiProfile.blindSpotsJson)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Text(
                                text = aiProfile.archetype,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = LiterataFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                        if (aiProfile.summaryRu.isNotBlank()) {
                            Text(aiProfile.summaryRu, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (themes.isNotEmpty()) {
                            Text(
                                text = "Themes: ${themes.joinToString(" · ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (blindSpots.isNotEmpty()) {
                            Text(
                                text = "Worth exploring: ${blindSpots.joinToString("; ")}",
                                style = MaterialTheme.typography.bodySmall,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (!aiError.isNullOrBlank()) {
                Text(aiError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onGenerateAiPortrait,
                    enabled = !isGeneratingAi,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (isGeneratingAi) {
                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(5.dp))
                    Text(if (aiProfile != null) "Refresh AI" else "AI Portrait", maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = {
                        onDismiss()
                        onCurateFromDna()
                    },
                    modifier = Modifier.weight(1.1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Curate for Me", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun DnaMetric(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = LiterataFontFamily,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.primary
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddBookToCollectionSheet(
    book: BookEntity,
    collections: List<BookCollectionEntity>,
    memberCollectionIds: Set<Long>,
    onToggleMembership: (collectionId: Long, isMember: Boolean) -> Unit,
    onCreateNewCollection: (title: String, description: String, accentKey: String, isOrdered: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Add to Collection", style = MaterialTheme.typography.titleLarge)
                }
                TextButton(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New")
                }
            }
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (collections.isEmpty()) {
                OutlinedButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Create your first collection")
                }
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(collections, key = { it.id }) { col ->
                        val checked = col.id in memberCollectionIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onToggleMembership(col.id, checked) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggleMembership(col.id, checked) }
                            )
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(collectionAccentColor(col.accentColorKey))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(col.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (col.description.isNotBlank()) {
                                    Text(
                                        col.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateCollectionDialog(
            onCreate = onCreateNewCollection,
            onDismiss = { showCreateDialog = false }
        )
    }
}
