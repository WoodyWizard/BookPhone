package com.bookphone.app.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.db.SeriesBibliographyEntity
import com.bookphone.app.data.smartlib.LibraryIntelligence
import com.bookphone.app.data.smartlib.MetadataEnricher
import com.bookphone.app.data.smartlib.SeriesTrackerEngine
import com.bookphone.app.ui.theme.BookCoverArt
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.StatusPill
import com.bookphone.app.ui.theme.pluralBooks
import kotlin.math.abs
import kotlin.math.roundToInt

private sealed class SeriesTimelineItem {
    abstract val sortOrder: Float
    abstract val key: String

    data class Owned(
        override val sortOrder: Float,
        val orderLabel: String,
        val book: BookEntity
    ) : SeriesTimelineItem() {
        override val key: String = "owned_${book.id}"
    }

    data class MissingGhost(
        override val sortOrder: Float,
        val orderLabel: String,
        val title: String,
        val subtitle: String,
        val year: Int?,
        val isNovella: Boolean,
        val source: String
    ) : SeriesTimelineItem() {
        override val key: String = "ghost_${orderLabel}_$title"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesDetailScreen(
    seriesName: String,
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onOpenAuthor: (String) -> Unit,
    onOpenBookDetail: (Long) -> Unit,
    onOpenReader: (Long) -> Unit
) {
    val booksFlow = remember(seriesName) { viewModel.observeBooksBySeries(seriesName) }
    val allSeriesBooks by booksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val distinctLangs = remember(allSeriesBooks) {
        allSeriesBooks.map { it.language.lowercase() }.filter { it.isNotBlank() && it != "unknown" }.distinct().sorted()
    }
    var localLangFilter by remember(seriesName) { mutableStateOf<String?>(null) }
    val books = remember(allSeriesBooks, localLangFilter) {
        if (localLangFilter == null) allSeriesBooks
        else allSeriesBooks.filter { it.language.equals(localLangFilter, ignoreCase = true) }
    }

    val authorName = books.firstOrNull()?.authorNormalized.orEmpty()
    val seriesInsight = remember(seriesName, books) {
        SeriesTrackerEngine.analyzeSeries(seriesName, books)
    }
    val finishedCount = seriesInsight.finishedCount
    val nextBookToRead = seriesInsight.nextBookToRead
    val overallProgress = seriesInsight.overallProgressFraction

    val bibliographyFlow = remember(seriesName, authorName) {
        viewModel.observeSeriesBibliography(seriesName, authorName)
    }
    val bibliography by bibliographyFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val externalRatingsByKey by viewModel.externalRatingsByKey.collectAsStateWithLifecycle()
    val isFetchingRadar by viewModel.fetchingSeriesRadar.collectAsStateWithLifecycle()
    val radarMessage by viewModel.seriesRadarMessage.collectAsStateWithLifecycle()
    var rateGhostTarget by remember { mutableStateOf<SeriesTimelineItem.MissingGhost?>(null) }

    val timelineItems = remember(books, allSeriesBooks, bibliography) {
        buildSeriesTimeline(books = books, allOwnedInSeries = allSeriesBooks, bibliography = bibliography)
    }
    val missingCount = remember(timelineItems) {
        timelineItems.count { it is SeriesTimelineItem.MissingGhost }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = seriesName,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = seriesName,
                            style = MaterialTheme.typography.headlineMedium
                        )
                        if (authorName.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = authorName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { onOpenAuthor(authorName) }
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Read $finishedCount of ${books.size} · ${(overallProgress * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            val missingPill = seriesInsight.missingBadgeLabel
                            if (!missingPill.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(7.dp),
                                    color = Color(0x28D97706),
                                    border = BorderStroke(0.75.dp, Color(0x99D97706))
                                ) {
                                    Text(
                                        text = missingPill,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = Color(0xFFD97706),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = pluralBooks(books.size),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { overallProgress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        if (nextBookToRead != null) {
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = { onOpenReader(nextBookToRead.id) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "${seriesInsight.nextBookActionLabel ?: "Read"}: ${nextBookToRead.title}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Series Completeness Radar action
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { viewModel.fetchSeriesBibliography(seriesName, authorName) },
                            enabled = !isFetchingRadar,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            if (isFetchingRadar) {
                                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    isFetchingRadar -> "Checking FantLab & OpenLibrary..."
                                    missingCount > 0 -> "Series Radar · $missingCount missing · Refresh"
                                    bibliography.isNotEmpty() -> "Series Complete · Refresh Radar"
                                    else -> "Check Full Cycle (FantLab / OpenLibrary)"
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        if (!radarMessage.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = radarMessage!!,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (distinctLangs.size > 1) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = localLangFilter == null,
                            onClick = { localLangFilter = null },
                            label = { Text("All (${allSeriesBooks.size})") },
                            shape = RoundedCornerShape(10.dp)
                        )
                        distinctLangs.forEach { langCode ->
                            val cnt = allSeriesBooks.count { it.language.equals(langCode, true) }
                            val label = when (langCode) {
                                "ru" -> "Russian ($cnt)"
                                "en" -> "English ($cnt)"
                                else -> "${langCode.uppercase()} ($cnt)"
                            }
                            FilterChip(
                                selected = localLangFilter == langCode,
                                onClick = { localLangFilter = if (localLangFilter == langCode) null else langCode },
                                label = { Text(label) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }
                }
            }

            items(timelineItems, key = { it.key }) { entry ->
                when (entry) {
                    is SeriesTimelineItem.Owned -> {
                        SeriesBookRow(
                            orderNumber = entry.orderLabel,
                            book = entry.book,
                            onClick = { onOpenBookDetail(entry.book.id) }
                        )
                    }
                    is SeriesTimelineItem.MissingGhost -> {
                        val key = MetadataEnricher.canonicalExternalKey(entry.title, authorName)
                        val existingExt = externalRatingsByKey[key]
                        MissingVolumeGhostRow(
                            item = entry,
                            existingRating = existingExt?.rating ?: 0,
                            onRateClick = if (entry.source != "Local Gap Radar") {
                                { rateGhostTarget = entry }
                            } else null
                        )
                    }
                }
            }
        }
    }

    rateGhostTarget?.let { ghost ->
        val key = MetadataEnricher.canonicalExternalKey(ghost.title, authorName)
        val existing = externalRatingsByKey[key]
        QuickRateExternalDialog(
            title = ghost.title,
            author = authorName,
            initialRating = existing?.rating ?: 0,
            initialNote = existing?.reviewNote.orEmpty(),
            year = ghost.year,
            source = ghost.source,
            onSave = { rating, note ->
                viewModel.rateExternalBook(
                    title = ghost.title,
                    author = authorName,
                    rating = rating,
                    reviewNote = note,
                    year = ghost.year,
                    source = ghost.source
                )
            },
            onRemove = {
                viewModel.rateExternalBook(
                    title = ghost.title,
                    author = authorName,
                    rating = 0,
                    reviewNote = "",
                    year = ghost.year,
                    source = ghost.source
                )
            },
            onDismiss = { rateGhostTarget = null }
        )
    }
}

private fun formatOrderLabel(value: Float): String {
    return if (value % 1f == 0f) value.toInt().toString() else value.toString()
}

private fun buildSeriesTimeline(
    books: List<BookEntity>,
    allOwnedInSeries: List<BookEntity>,
    bibliography: List<SeriesBibliographyEntity>
): List<SeriesTimelineItem> {
    val ownedItems = books.mapIndexed { idx, book ->
        val order = book.seriesIndex ?: (idx + 1).toFloat()
        SeriesTimelineItem.Owned(
            sortOrder = order,
            orderLabel = book.seriesIndex?.let(::formatOrderLabel) ?: (idx + 1).toString(),
            book = book
        )
    }

    val ghosts = mutableListOf<SeriesTimelineItem.MissingGhost>()
    val ownedIndices = allOwnedInSeries.mapNotNull { it.seriesIndex }
    val ownedTitlesNorm = allOwnedInSeries.flatMap { b ->
        listOfNotNull(b.title, b.originalTitle)
            .map { LibraryIntelligence.transliterateCyrillicToLatin(it).replace(Regex("[^a-z0-9]"), "") }
    }.filter { it.length >= 3 }

    if (bibliography.isNotEmpty()) {
        for (bib in bibliography) {
            val idxOwned = ownedIndices.any { abs(it - bib.orderIndex) < 0.05f }
            val bibNormRu = LibraryIntelligence.transliterateCyrillicToLatin(bib.titleRu).replace(Regex("[^a-z0-9]"), "")
            val bibNormEn = LibraryIntelligence.transliterateCyrillicToLatin(bib.titleEn).replace(Regex("[^a-z0-9]"), "")
            val titleOwned = ownedTitlesNorm.any { owned ->
                (bibNormRu.length >= 4 && (owned.contains(bibNormRu) || bibNormRu.contains(owned))) ||
                    (bibNormEn.length >= 4 && (owned.contains(bibNormEn) || bibNormEn.contains(owned)))
            }
            if (!idxOwned && !titleOwned) {
                val primaryTitle = bib.titleEn.ifBlank { bib.titleRu }
                val altTitle = if (bib.titleEn.isNotBlank() && bib.titleRu.isNotBlank() && !bib.titleEn.equals(bib.titleRu, true)) {
                    bib.titleRu
                } else {
                    ""
                }
                ghosts.add(
                    SeriesTimelineItem.MissingGhost(
                        sortOrder = bib.orderIndex,
                        orderLabel = formatOrderLabel(bib.orderIndex),
                        title = primaryTitle,
                        subtitle = altTitle,
                        year = bib.year,
                        isNovella = bib.isNovella,
                        source = bib.source
                    )
                )
            }
        }
    } else if (ownedIndices.isNotEmpty()) {
        // Offline gap radar: detect missing integer book numbers between #1 and max owned volume
        val missingNums = SeriesTrackerEngine.detectMissingVolumeNumbers(allOwnedInSeries)
        for (n in missingNums) {
            ghosts.add(
                SeriesTimelineItem.MissingGhost(
                    sortOrder = n.toFloat(),
                    orderLabel = n.toString(),
                    title = "Missing Volume #$n",
                    subtitle = "Not in your collection · Tap \"Check Full Cycle\" to look up title",
                    year = null,
                    isNovella = false,
                    source = "Local Gap Radar"
                )
            )
        }
    }

    return (ownedItems + ghosts).sortedWith(
        compareBy<SeriesTimelineItem> { it.sortOrder }.thenBy { it is SeriesTimelineItem.MissingGhost }
    )
}

@Composable
private fun MissingVolumeGhostRow(
    item: SeriesTimelineItem.MissingGhost,
    existingRating: Int = 0,
    onRateClick: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(0.76f),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.width(30.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#${item.orderLabel}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(80.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoStories,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = LiterataFontFamily,
                        fontStyle = FontStyle.Italic
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = item.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(5.dp))
                val metaParts = buildList {
                    add("Not in library")
                    if (item.isNovella) add("Novella")
                    if (item.year != null) add(item.year.toString())
                }
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (onRateClick != null) {
                    val gold = starGoldColor(androidx.compose.foundation.isSystemInDarkTheme())
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onRateClick),
                        shape = RoundedCornerShape(8.dp),
                        color = gold.copy(alpha = 0.16f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = gold, modifier = Modifier.size(12.dp))
                            Text(
                                text = if (existingRating > 0) "Rated $existingRating/5 · Edit" else "Already read? Rate",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = gold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesBookRow(
    orderNumber: String,
    book: BookEntity,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.width(30.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#$orderNumber",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.width(6.dp))
            BookCoverArt(
                title = book.title,
                author = book.authorNormalized,
                coverPath = book.coverPath,
                colorSeed = book.coverColorSeed,
                formatBadge = book.format,
                languageBadge = book.language,
                isAiTranslated = book.isAiTranslated,
                showLanguageAlways = true,
                progressPercent = book.progressPercent,
                modifier = Modifier.width(56.dp),
                cornerRadius = 6.dp,
                elevation = 2.dp,
                compactText = true
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = LiterataFontFamily),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill(status = book.readingStatus)
                    if (book.userRating in 1..5) {
                        RatingBadgePill(rating = book.userRating)
                    }
                    if (book.progressPercent > 0.01f) {
                        Text(
                            text = "${(book.progressPercent * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
