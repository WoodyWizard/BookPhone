package com.bookphone.app.ui.library

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.ExternalBookRatingEntity
import com.bookphone.app.data.smartlib.MetadataEnricher
import com.bookphone.app.data.smartlib.OnlineBookCandidate
import com.bookphone.app.ui.theme.BookCoverArt
import com.bookphone.app.ui.theme.LiterataFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

fun starGoldColor(isDark: Boolean): Color =
    if (isDark) Color(0xFFE6B655) else Color(0xFFC48212)

fun ratingSemanticLabel(rating: Int): String = when (rating) {
    1 -> "1 · Not for me"
    2 -> "2 · Mixed"
    3 -> "3 · Good"
    4 -> "4 · Loved it"
    5 -> "5 · Masterpiece"
    else -> "Tap stars to rate"
}

@Composable
fun EditorialStarRatingBar(
    rating: Int,
    onRatingChanged: (Int) -> Unit,
    modifier: Modifier = Modifier,
    starSize: Dp = 28.dp,
    spacing: Dp = 4.dp,
    isDark: Boolean = isSystemInDarkTheme()
) {
    val haptics = LocalHapticFeedback.current
    val gold = starGoldColor(isDark)
    val emptyTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (star in 1..5) {
            val filled = star <= rating
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val next = if (star == rating) 0 else star
                        onRatingChanged(next)
                    }
                    .padding(2.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (filled) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = "Rate $star stars",
                    tint = if (filled) gold else emptyTint,
                    modifier = Modifier.size(starSize)
                )
            }
        }
    }
}

@Composable
fun RatingBadgePill(
    rating: Int,
    modifier: Modifier = Modifier,
    darkOverlay: Boolean = false
) {
    if (rating !in 1..5) return
    val isDark = isSystemInDarkTheme()
    val gold = if (darkOverlay) Color(0xFFF3C666) else starGoldColor(isDark)
    val bg = if (darkOverlay) Color(0xCC181614) else gold.copy(alpha = 0.14f)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = gold,
                modifier = Modifier.size(10.dp)
            )
            Text(
                text = rating.toString(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (darkOverlay) Color(0xFFFFF8EC) else gold
            )
        }
    }
}

@Composable
fun BookRatingCard(
    rating: Int,
    reviewNote: String,
    onRatingChanged: (Int) -> Unit,
    onSaveNote: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingNote by remember { mutableStateOf(false) }
    var noteDraft by remember(reviewNote) { mutableStateOf(reviewNote) }
    val isDark = isSystemInDarkTheme()
    val gold = starGoldColor(isDark)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            0.75.dp,
            if (rating > 0) gold.copy(alpha = 0.40f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Your Rating",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (rating > 0) {
                            "${ratingSemanticLabel(rating)} · Guides AI picks"
                        } else {
                            "Guides AI Curator & Tonight's Pick"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (rating > 0) gold else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                EditorialStarRatingBar(
                    rating = rating,
                    onRatingChanged = onRatingChanged,
                    starSize = 26.dp,
                    spacing = 2.dp,
                    isDark = isDark
                )
            }

            if (rating > 0 || reviewNote.isNotBlank()) {
                if (editingNote) {
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it },
                        label = { Text("Short impression for AI (optional)") },
                        placeholder = { Text("e.g. Loved the prose & worldbuilding, slow middle") },
                        minLines = 2,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = {
                            noteDraft = reviewNote
                            editingNote = false
                        }) { Text("Cancel") }
                        TextButton(onClick = {
                            onSaveNote(noteDraft.trim())
                            editingNote = false
                        }) { Text("Save note") }
                    }
                } else if (reviewNote.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f))
                            .clickable { editingNote = true }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "\"$reviewNote\"",
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit impression",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                } else {
                    Text(
                        text = "+ Add impression note for AI recommendations",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { editingNote = true }
                            .padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun QuickRateExternalDialog(
    title: String,
    author: String,
    initialRating: Int = 0,
    initialNote: String = "",
    year: Int? = null,
    genres: String = "",
    source: String = "Online",
    onSave: (rating: Int, note: String) -> Unit,
    onRemove: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var rating by remember(title, author) { mutableIntStateOf(if (initialRating in 1..5) initialRating else 5) }
    var note by remember(title, author) { mutableStateOf(initialNote) }
    val isDark = isSystemInDarkTheme()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = LiterataFontFamily),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = listOfNotNull(
                    author.takeIf { it.isNotBlank() },
                    year?.toString(),
                    source.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (sub.isNotBlank()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    EditorialStarRatingBar(
                        rating = rating,
                        onRatingChanged = { rating = it },
                        starSize = 34.dp,
                        spacing = 6.dp,
                        isDark = isDark
                    )
                    Text(
                        text = ratingSemanticLabel(rating),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (rating > 0) starGoldColor(isDark) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (genres.isNotBlank()) {
                    Text(
                        text = genres,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Why did you like or dislike it? (optional)") },
                    placeholder = { Text("Helps AI calibrate future picks...") },
                    minLines = 2,
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (rating in 1..5) {
                        onSave(rating, note.trim())
                    } else if (onRemove != null) {
                        onRemove()
                    }
                    onDismiss()
                },
                enabled = rating in 1..5 || onRemove != null
            ) {
                Text(if (rating in 1..5) "Save Rating" else "Remove")
            }
        },
        dismissButton = {
            Row {
                if (onRemove != null && initialRating > 0) {
                    TextButton(onClick = {
                        onRemove()
                        onDismiss()
                    }) { Text("Clear") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

private enum class RatedHubTab(val label: String) {
    ONLINE_SEARCH("Rate Online"),
    MY_RATINGS("My Ratings")
}

private enum class RatingsFilter(val label: String) {
    ALL("All"),
    FIVE("5★"),
    FOUR("4★"),
    THREE("3★"),
    LOW("1-2★"),
    LIBRARY("In Library"),
    ONLINE("Online")
}

private data class UnifiedRatedItem(
    val key: String,
    val title: String,
    val author: String,
    val rating: Int,
    val note: String,
    val genres: String,
    val year: Int?,
    val coverPath: String?,
    val coverUrl: String,
    val colorSeed: Int,
    val isExternal: Boolean,
    val libraryBookId: Long?,
    val externalId: Long?,
    val source: String,
    val updatedAt: Long
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RatedBooksHubSheet(
    allBooks: List<BookEntity>,
    externalRatings: List<ExternalBookRatingEntity>,
    onlineResults: List<OnlineBookCandidate>,
    isSearchingOnline: Boolean,
    onlineError: String?,
    initialOpenMyRatings: Boolean = false,
    onSearchOnline: (String) -> Unit,
    onRateLibraryBook: (bookId: Long, rating: Int, note: String) -> Unit,
    onRateExternalBook: (
        title: String,
        author: String,
        rating: Int,
        reviewNote: String,
        year: Int?,
        genres: String,
        language: String,
        coverUrl: String,
        source: String
    ) -> Unit,
    onDeleteExternalRating: (Long) -> Unit,
    onOpenBookDetail: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val ratedLibraryBooks = remember(allBooks) { allBooks.filter { it.userRating in 1..5 } }
    val totalRatedCount = ratedLibraryBooks.size + externalRatings.size
    var selectedTab by remember {
        mutableStateOf(
            if (initialOpenMyRatings && totalRatedCount > 0) RatedHubTab.MY_RATINGS else RatedHubTab.ONLINE_SEARCH
        )
    }
    var searchQuery by remember { mutableStateOf("") }
    var showManualEntry by remember { mutableStateOf(false) }
    var manualTitle by remember { mutableStateOf("") }
    var manualAuthor by remember { mutableStateOf("") }
    var manualGenres by remember { mutableStateOf("") }
    var manualRating by remember { mutableIntStateOf(5) }
    var manualNote by remember { mutableStateOf("") }
    var ratingsFilter by remember { mutableStateOf(RatingsFilter.ALL) }
    var noteDialogTarget by remember { mutableStateOf<UnifiedRatedItem?>(null) }

    val externalByKey = remember(externalRatings) {
        externalRatings.associateBy { it.normalizedKey }
    }
    val libraryByKey = remember(allBooks) {
        allBooks.associateBy { MetadataEnricher.canonicalExternalKey(it.title, it.authorNormalized) }
    }
    val isDark = isSystemInDarkTheme()
    val gold = starGoldColor(isDark)

    val unifiedRatings = remember(ratedLibraryBooks, externalRatings, ratingsFilter) {
        val list = buildList {
            for (b in ratedLibraryBooks) {
                add(
                    UnifiedRatedItem(
                        key = "lib_${b.id}",
                        title = b.title,
                        author = b.authorNormalized,
                        rating = b.userRating,
                        note = b.userReviewNote,
                        genres = b.genres,
                        year = b.publicationYear,
                        coverPath = b.coverPath,
                        coverUrl = "",
                        colorSeed = b.coverColorSeed,
                        isExternal = false,
                        libraryBookId = b.id,
                        externalId = null,
                        source = "Library",
                        updatedAt = b.ratedAt
                    )
                )
            }
            for (e in externalRatings) {
                add(
                    UnifiedRatedItem(
                        key = "ext_${e.id}",
                        title = e.title,
                        author = e.author,
                        rating = e.rating,
                        note = e.reviewNote,
                        genres = e.genres,
                        year = e.year,
                        coverPath = null,
                        coverUrl = e.coverUrl,
                        colorSeed = abs(e.title.hashCode()),
                        isExternal = true,
                        libraryBookId = null,
                        externalId = e.id,
                        source = e.source,
                        updatedAt = e.updatedAt
                    )
                )
            }
        }
        val filtered = when (ratingsFilter) {
            RatingsFilter.ALL -> list
            RatingsFilter.FIVE -> list.filter { it.rating == 5 }
            RatingsFilter.FOUR -> list.filter { it.rating == 4 }
            RatingsFilter.THREE -> list.filter { it.rating == 3 }
            RatingsFilter.LOW -> list.filter { it.rating in 1..2 }
            RatingsFilter.LIBRARY -> list.filter { !it.isExternal }
            RatingsFilter.ONLINE -> list.filter { it.isExternal }
        }
        filtered.sortedWith(compareByDescending<UnifiedRatedItem> { it.rating }.thenByDescending { it.updatedAt })
    }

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(gold.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = gold,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Rate Books & Train AI", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Rate online or library books to sharpen Taste DNA & AI picks",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 2-tab switch: Rate Online vs My Ratings
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedTab == RatedHubTab.ONLINE_SEARCH,
                    onClick = { selectedTab = RatedHubTab.ONLINE_SEARCH },
                    leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("Search Online") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(11.dp)
                )
                FilterChip(
                    selected = selectedTab == RatedHubTab.MY_RATINGS,
                    onClick = { selectedTab = RatedHubTab.MY_RATINGS },
                    leadingIcon = { Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(15.dp)) },
                    label = { Text("My Ratings ($totalRatedCount)") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(11.dp)
                )
            }

            when (selectedTab) {
                RatedHubTab.ONLINE_SEARCH -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search OpenLibrary & FantLab...") },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(19.dp)) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                if (searchQuery.trim().length >= 2) onSearchOnline(searchQuery)
                            }),
                            shape = RoundedCornerShape(13.dp),
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { onSearchOnline(searchQuery) },
                            enabled = searchQuery.trim().length >= 2 && !isSearchingOnline,
                            shape = RoundedCornerShape(13.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 15.dp)
                        ) {
                            if (isSearchingOnline) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text("Find")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (onlineResults.isNotEmpty()) {
                                "${onlineResults.size} online books · Tap stars to rate"
                            } else {
                                "Rate any book you read outside BookPhone"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = { showManualEntry = !showManualEntry },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = if (showManualEntry) Icons.Rounded.Close else Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(if (showManualEntry) "Hide" else "Add Manually", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    AnimatedVisibility(visible = showManualEntry) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Log an External Book (Offline)", style = MaterialTheme.typography.labelLarge)
                                OutlinedTextField(
                                    value = manualTitle,
                                    onValueChange = { manualTitle = it },
                                    label = { Text("Book title") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(11.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = manualAuthor,
                                        onValueChange = { manualAuthor = it },
                                        label = { Text("Author") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(11.dp),
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = manualGenres,
                                        onValueChange = { manualGenres = it },
                                        label = { Text("Genre (opt.)") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(11.dp),
                                        modifier = Modifier.weight(0.85f)
                                    )
                                }
                                OutlinedTextField(
                                    value = manualNote,
                                    onValueChange = { manualNote = it },
                                    label = { Text("Short note for AI (optional)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(11.dp),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    EditorialStarRatingBar(
                                        rating = manualRating,
                                        onRatingChanged = { manualRating = if (it == 0) 1 else it },
                                        starSize = 26.dp,
                                        isDark = isDark
                                    )
                                    Button(
                                        onClick = {
                                            if (manualTitle.isNotBlank() && manualRating in 1..5) {
                                                onRateExternalBook(
                                                    manualTitle.trim(),
                                                    manualAuthor.trim().ifBlank { "Unknown Author" },
                                                    manualRating,
                                                    manualNote.trim(),
                                                    null,
                                                    manualGenres.trim(),
                                                    "unknown",
                                                    "",
                                                    "Manual"
                                                )
                                                manualTitle = ""
                                                manualAuthor = ""
                                                manualGenres = ""
                                                manualNote = ""
                                                manualRating = 5
                                                showManualEntry = false
                                                selectedTab = RatedHubTab.MY_RATINGS
                                            }
                                        },
                                        enabled = manualTitle.isNotBlank() && manualRating in 1..5,
                                        shape = RoundedCornerShape(10.dp),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Save")
                                    }
                                }
                            }
                        }
                    }

                    if (!onlineError.isNullOrBlank()) {
                        Text(
                            text = onlineError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (onlineResults.isNotEmpty()) {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 400.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(onlineResults, key = { it.normalizedKey }) { cand ->
                                val ownedBook = libraryByKey[cand.normalizedKey]
                                val existingExt = externalByKey[cand.normalizedKey]
                                val currentRating = ownedBook?.userRating?.takeIf { it > 0 } ?: existingExt?.rating ?: 0
                                val currentNote = ownedBook?.userReviewNote?.takeIf { it.isNotBlank() }
                                    ?: existingExt?.reviewNote.orEmpty()

                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        0.75.dp,
                                        if (currentRating > 0) gold.copy(alpha = 0.45f)
                                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        OnlineCoverThumbnail(
                                            title = cand.title,
                                            author = cand.author,
                                            coverUrl = cand.coverUrl,
                                            localCoverPath = ownedBook?.coverPath,
                                            colorSeed = abs(cand.title.hashCode())
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = cand.title,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = LiterataFontFamily),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (ownedBook != null) {
                                                        MaterialTheme.colorScheme.tertiaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                                    }
                                                ) {
                                                    Text(
                                                        text = if (ownedBook != null) "In Library" else cand.source,
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (ownedBook != null) {
                                                            MaterialTheme.colorScheme.onTertiaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            val meta = listOfNotNull(
                                                cand.author,
                                                cand.year?.toString(),
                                                cand.genres.split(',').firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                                            ).joinToString(" · ")
                                            Text(
                                                text = meta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                EditorialStarRatingBar(
                                                    rating = currentRating,
                                                    onRatingChanged = { newRating ->
                                                        if (ownedBook != null) {
                                                            onRateLibraryBook(ownedBook.id, newRating, currentNote)
                                                        } else if (newRating == 0 && existingExt != null) {
                                                            onDeleteExternalRating(existingExt.id)
                                                        } else if (newRating in 1..5) {
                                                            onRateExternalBook(
                                                                cand.title,
                                                                cand.author,
                                                                newRating,
                                                                currentNote,
                                                                cand.year,
                                                                cand.genres,
                                                                cand.language,
                                                                cand.coverUrl,
                                                                cand.source
                                                            )
                                                        }
                                                    },
                                                    starSize = 23.dp,
                                                    spacing = 1.dp,
                                                    isDark = isDark
                                                )
                                                if (currentRating > 0) {
                                                    IconButton(
                                                        onClick = {
                                                            noteDialogTarget = UnifiedRatedItem(
                                                                key = cand.normalizedKey,
                                                                title = cand.title,
                                                                author = cand.author,
                                                                rating = currentRating,
                                                                note = currentNote,
                                                                genres = cand.genres,
                                                                year = cand.year,
                                                                coverPath = ownedBook?.coverPath,
                                                                coverUrl = cand.coverUrl,
                                                                colorSeed = abs(cand.title.hashCode()),
                                                                isExternal = ownedBook == null,
                                                                libraryBookId = ownedBook?.id,
                                                                externalId = existingExt?.id,
                                                                source = if (ownedBook != null) "Library" else cand.source,
                                                                updatedAt = System.currentTimeMillis()
                                                            )
                                                        },
                                                        modifier = Modifier.size(28.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Edit,
                                                            contentDescription = "Add note for AI",
                                                            tint = MaterialTheme.colorScheme.primary,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (!isSearchingOnline && !showManualEntry) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(19.dp)
                                )
                                Text(
                                    text = "Search any book you read on paper, Kindle, or elsewhere (English or Russian). Your 4-5★ favorites and 1-2★ dislikes directly guide AI Curator roadmaps, Taste DNA, and Tonight's Pick.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                RatedHubTab.MY_RATINGS -> {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(RatingsFilter.entries) { f ->
                            FilterChip(
                                selected = ratingsFilter == f,
                                onClick = { ratingsFilter = f },
                                label = { Text(f.label, fontSize = 11.5.sp) },
                                shape = RoundedCornerShape(9.dp)
                            )
                        }
                    }

                    if (unifiedRatings.isEmpty()) {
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
                                Text(
                                    text = if (totalRatedCount == 0) "No rated books yet" else "No ratings in this filter",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Rate books on their details page or search any book online to feed your AI Taste DNA.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (totalRatedCount == 0) {
                                    OutlinedButton(onClick = { selectedTab = RatedHubTab.ONLINE_SEARCH }) {
                                        Text("Search Online Books")
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 430.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(unifiedRatings, key = { it.key }) { item ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            if (item.libraryBookId != null) {
                                                onDismiss()
                                                onOpenBookDetail(item.libraryBookId)
                                            } else {
                                                noteDialogTarget = item
                                            }
                                        },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        OnlineCoverThumbnail(
                                            title = item.title,
                                            author = item.author,
                                            coverUrl = item.coverUrl,
                                            localCoverPath = item.coverPath,
                                            colorSeed = item.colorSeed
                                        )
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = item.title,
                                                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = LiterataFontFamily),
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (!item.isExternal) {
                                                        MaterialTheme.colorScheme.tertiaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.secondaryContainer
                                                    }
                                                ) {
                                                    Text(
                                                        text = if (!item.isExternal) "Library" else "Online",
                                                        fontSize = 9.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (!item.isExternal) {
                                                            MaterialTheme.colorScheme.onTertiaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onSecondaryContainer
                                                        },
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = listOfNotNull(item.author, item.year?.toString()).joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (item.note.isNotBlank()) {
                                                Text(
                                                    text = "\"${item.note}\"",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontStyle = FontStyle.Italic,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                EditorialStarRatingBar(
                                                    rating = item.rating,
                                                    onRatingChanged = { newR ->
                                                        if (item.libraryBookId != null) {
                                                            onRateLibraryBook(item.libraryBookId, newR, item.note)
                                                        } else if (newR == 0 && item.externalId != null) {
                                                            onDeleteExternalRating(item.externalId)
                                                        } else if (newR in 1..5) {
                                                            onRateExternalBook(
                                                                item.title,
                                                                item.author,
                                                                newR,
                                                                item.note,
                                                                item.year,
                                                                item.genres,
                                                                "unknown",
                                                                item.coverUrl,
                                                                item.source
                                                            )
                                                        }
                                                    },
                                                    starSize = 22.dp,
                                                    spacing = 1.dp,
                                                    isDark = isDark
                                                )
                                                Row {
                                                    IconButton(
                                                        onClick = { noteDialogTarget = item },
                                                        modifier = Modifier.size(28.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Edit,
                                                            contentDescription = "Edit rating note",
                                                            modifier = Modifier.size(15.dp)
                                                        )
                                                    }
                                                    IconButton(
                                                        onClick = {
                                                            if (item.libraryBookId != null) {
                                                                onRateLibraryBook(item.libraryBookId, 0, "")
                                                            } else if (item.externalId != null) {
                                                                onDeleteExternalRating(item.externalId)
                                                            }
                                                        },
                                                        modifier = Modifier.size(28.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.DeleteOutline,
                                                            contentDescription = "Remove rating",
                                                            modifier = Modifier.size(15.dp)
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
                }
            }
        }
    }

    noteDialogTarget?.let { target ->
        QuickRateExternalDialog(
            title = target.title,
            author = target.author,
            initialRating = target.rating,
            initialNote = target.note,
            year = target.year,
            genres = target.genres,
            source = target.source,
            onSave = { newRating, newNote ->
                if (target.libraryBookId != null) {
                    onRateLibraryBook(target.libraryBookId, newRating, newNote)
                } else {
                    onRateExternalBook(
                        target.title,
                        target.author,
                        newRating,
                        newNote,
                        target.year,
                        target.genres,
                        "unknown",
                        target.coverUrl,
                        target.source
                    )
                }
            },
            onRemove = {
                if (target.libraryBookId != null) {
                    onRateLibraryBook(target.libraryBookId, 0, "")
                } else if (target.externalId != null) {
                    onDeleteExternalRating(target.externalId)
                }
            },
            onDismiss = { noteDialogTarget = null }
        )
    }
}

private val onlineCoverBitmapCache = LruCache<String, ImageBitmap>(48)

@Composable
private fun OnlineCoverThumbnail(
    title: String,
    author: String,
    coverUrl: String,
    localCoverPath: String?,
    colorSeed: Int
) {
    if (!localCoverPath.isNullOrBlank()) {
        BookCoverArt(
            title = title,
            author = author,
            coverPath = localCoverPath,
            colorSeed = colorSeed,
            modifier = Modifier.width(46.dp),
            cornerRadius = 6.dp,
            elevation = 2.dp,
            compactText = true
        )
    } else if (coverUrl.isNotBlank()) {
        var loadedBitmap by remember(coverUrl) { mutableStateOf(onlineCoverBitmapCache.get(coverUrl)) }
        LaunchedEffect(coverUrl) {
            if (loadedBitmap == null) {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching {
                        val conn = (URL(coverUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 6_000
                            readTimeout = 8_000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "BookPhone/3.2 (Android E-Book Reader)")
                        }
                        try {
                            if (conn.responseCode in 200..299) {
                                val bytes = conn.inputStream.use { it.readBytes() }
                                if (bytes.size > 1024) {
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                } else null
                            } else null
                        } finally {
                            conn.disconnect()
                        }
                    }.getOrNull()
                }
                if (bmp != null) {
                    onlineCoverBitmapCache.put(coverUrl, bmp)
                    loadedBitmap = bmp
                }
            }
        }
        Box(
            modifier = Modifier
                .size(width = 46.dp, height = 68.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            if (loadedBitmap != null) {
                Image(
                    bitmap = loadedBitmap!!,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
            } else {
                BookCoverArt(
                    title = title,
                    author = author,
                    coverPath = null,
                    colorSeed = colorSeed,
                    modifier = Modifier.width(46.dp),
                    cornerRadius = 6.dp,
                    elevation = 0.dp,
                    compactText = true
                )
            }
        }
    } else {
        BookCoverArt(
            title = title,
            author = author,
            coverPath = null,
            colorSeed = colorSeed,
            modifier = Modifier.width(46.dp),
            cornerRadius = 6.dp,
            elevation = 2.dp,
            compactText = true
        )
    }
}
