package com.bookphone.app.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.data.db.AuthorSummary
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.lexical.BookCompassScore
import com.bookphone.app.data.search.FullTextHit
import com.bookphone.app.data.search.FullTextIndexProgress
import com.bookphone.app.data.smartlib.FoldedBookEntry
import com.bookphone.app.data.smartlib.VibeMatch
import com.bookphone.app.ui.theme.BookCoverArt
import com.bookphone.app.ui.theme.EmptyPlaceholder
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.ScanProgressBanner
import com.bookphone.app.ui.theme.SeriesStackCard
import com.bookphone.app.ui.theme.StatusPill
import com.bookphone.app.ui.theme.pluralAuthors
import com.bookphone.app.ui.theme.pluralBooks
import com.bookphone.app.ui.theme.pluralSeries
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenAuthor: (String) -> Unit,
    onOpenSeries: (String) -> Unit,
    onOpenBookDetail: (Long) -> Unit,
    onOpenReader: (Long) -> Unit,
    onOpenReaderAt: (bookId: Long, chapterIndex: Int, charOffset: Int) -> Unit = { id, _, _ -> onOpenReader(id) },
    onOpenSettings: () -> Unit,
    onPickFolder: () -> Unit
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val languageFilter by viewModel.languageFilter.collectAsStateWithLifecycle()
    val languageCounts by viewModel.languageCounts.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchMode by viewModel.searchMode.collectAsStateWithLifecycle()
    val fullTextIndexProgress by viewModel.fullTextIndexProgress.collectAsStateWithLifecycle()
    val fullTextSearchResults by viewModel.fullTextSearchResults.collectAsStateWithLifecycle()
    val vibeSearchResults by viewModel.vibeSearchResults.collectAsStateWithLifecycle()
    val hygieneReport by viewModel.hygieneReport.collectAsStateWithLifecycle()
    val authors by viewModel.filteredAuthors.collectAsStateWithLifecycle()
    val allSeries by viewModel.filteredSeries.collectAsStateWithLifecycle()
    val filteredBooks by viewModel.filteredBooks.collectAsStateWithLifecycle()
    val foldedFilteredBooks by viewModel.foldedFilteredBooks.collectAsStateWithLifecycle()
    val allBooksCount by viewModel.totalBookCount.collectAsStateWithLifecycle()
    val translatedBooks by viewModel.sortedTranslatedBooks.collectAsStateWithLifecycle()
    val translationJobs by viewModel.translationJobs.collectAsStateWithLifecycle()
    val shelfStatus by viewModel.selectedShelfStatus.collectAsStateWithLifecycle()
    val shelfBooks by viewModel.shelfBooks.collectAsStateWithLifecycle()
    val bookSort by viewModel.bookSort.collectAsStateWithLifecycle()
    val authorSort by viewModel.authorSort.collectAsStateWithLifecycle()
    val seriesSort by viewModel.seriesSort.collectAsStateWithLifecycle()
    val sortAscending by viewModel.sortAscending.collectAsStateWithLifecycle()
    val gridView by viewModel.gridView.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val compassScores by viewModel.compassScores.collectAsStateWithLifecycle()
    val sweetSpotOnly by viewModel.sweetSpotOnly.collectAsStateWithLifecycle()
    val collections by viewModel.collections.collectAsStateWithLifecycle()
    val collectionItemsByCollection by viewModel.collectionItemsByCollection.collectAsStateWithLifecycle()
    val booksById by viewModel.booksById.collectAsStateWithLifecycle()
    val allBooksList by viewModel.allBooks.collectAsStateWithLifecycle()
    val localTasteDna by viewModel.localTasteDna.collectAsStateWithLifecycle()
    val tasteProfile by viewModel.tasteProfile.collectAsStateWithLifecycle()
    val externalRatings by viewModel.externalRatings.collectAsStateWithLifecycle()
    val externalRatingsByKey by viewModel.externalRatingsByKey.collectAsStateWithLifecycle()
    val onlineSearchResults by viewModel.onlineSearchResults.collectAsStateWithLifecycle()
    val isSearchingOnline by viewModel.isSearchingOnline.collectAsStateWithLifecycle()
    val onlineSearchError by viewModel.onlineSearchError.collectAsStateWithLifecycle()
    val curatorDraft by viewModel.curatorDraft.collectAsStateWithLifecycle()
    val isCuratingRoadmap by viewModel.isCuratingRoadmap.collectAsStateWithLifecycle()
    val curatorError by viewModel.curatorError.collectAsStateWithLifecycle()
    val isGeneratingTasteAi by viewModel.isGeneratingTasteAi.collectAsStateWithLifecycle()
    val tasteAiError by viewModel.tasteAiError.collectAsStateWithLifecycle()

    var showSortSheet by remember { mutableStateOf(false) }
    var showHygieneSheet by remember { mutableStateOf(false) }
    var showCompassSheet by remember { mutableStateOf(false) }
    var showCuratorSheet by remember { mutableStateOf(false) }
    var showCreateCollectionDialog by remember { mutableStateOf(false) }
    var showTasteDnaSheet by remember { mutableStateOf(false) }
    var showRatedBooksHub by remember { mutableStateOf(false) }
    var ratedHubOpenMyRatings by remember { mutableStateOf(false) }
    var quickRateTarget by remember { mutableStateOf<Triple<String, String, Pair<Int, String>>?>(null) }
    var openedCollectionId by remember { mutableStateOf<Long?>(null) }
    val activeTranslationJobs = remember(translationJobs) {
        translationJobs.values.sortedByDescending { it.startedAtMillis }
    }
    val hasRunningTranslation = remember(activeTranslationJobs) {
        activeTranslationJobs.any { it.isActive }
    }

    val currentSortLabel = when (selectedTab) {
        LibraryTab.AUTHORS -> authorSort.label
        LibraryTab.SERIES -> seriesSort.label
        LibraryTab.ALL_BOOKS, LibraryTab.TRANSLATED, LibraryTab.SHELVES, LibraryTab.COLLECTIONS -> bookSort.label
    }

    // Collapsing top title + search area so books get maximum breathing room while scrolling
    val density = LocalDensity.current
    val maxHeaderCollapsePx = with(density) { 108.dp.toPx() }
    var headerCollapsePx by remember { mutableFloatStateOf(0f) }

    val nestedScrollConnection = remember(searchQuery, searchMode) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (searchQuery.isNotBlank() || searchMode == LibrarySearchMode.FULL_TEXT) {
                    headerCollapsePx = 0f
                    return Offset.Zero
                }
                val dy = available.y
                val next = (headerCollapsePx - dy).coerceIn(0f, maxHeaderCollapsePx)
                val consumed = headerCollapsePx - next
                headerCollapsePx = next
                return Offset(0f, consumed)
            }
        }
    }

    val visibleHeaderHeightDp = with(density) { (maxHeaderCollapsePx - headerCollapsePx).coerceAtLeast(0f).toDp() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .nestedScroll(nestedScrollConnection)
    ) {
        // Collapsible title + compact search pill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(visibleHeaderHeightDp)
                .clip(RoundedCornerShape(0.dp))
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Library",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1
                        )
                        Text(
                            text = "${pluralBooks(filteredBooks.size)} · ${pluralAuthors(authors.size)} · ${pluralSeries(allSeries.size)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selectedTab in setOf(LibraryTab.ALL_BOOKS, LibraryTab.SHELVES, LibraryTab.TRANSLATED)) {
                            IconButton(onClick = viewModel::toggleGridView, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    imageVector = if (gridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                                    contentDescription = "Toggle grid or list",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        IconButton(onClick = { showCompassSheet = true }, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Explore,
                                contentDescription = "Personal i+1 Vocabulary Compass",
                                tint = if (sweetSpotOnly) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = { showHygieneSheet = true }, modifier = Modifier.size(38.dp)) {
                            Box {
                                Icon(
                                    imageVector = Icons.Rounded.CleaningServices,
                                    contentDescription = "Library hygiene & editions",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                                if (hygieneReport.totalDuplicateFiles > 0 || hygieneReport.authorAliases.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .align(Alignment.TopEnd)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                }
                            }
                        }
                        IconButton(onClick = viewModel::rescanAll, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Rescan library",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = onPickFolder, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = "Add folder",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }

                CompactSearchBar(
                    query = searchQuery,
                    onQueryChange = viewModel::updateSearchQuery,
                    searchMode = searchMode,
                    onCycleMode = viewModel::cycleSearchMode,
                    placeholder = when (searchMode) {
                        LibrarySearchMode.TITLE -> "Search books, authors, series..."
                        LibrarySearchMode.FULL_TEXT -> "Find quote or scene inside all books..."
                        LibrarySearchMode.VIBE -> "Describe a vibe: cozy mystery, dark sci-fi..."
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                )
            }
        }

        ScanProgressBanner(progress = scanProgress)

        // When Full-Text mode or any search query is active, show crisp 3-way search mode strip + FTS5 status
        if (searchQuery.isNotBlank() || searchMode != LibrarySearchMode.TITLE) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LibrarySearchMode.entries.forEach { mode ->
                    val selected = searchMode == mode
                    val label = when (mode) {
                        LibrarySearchMode.TITLE -> "Titles"
                        LibrarySearchMode.FULL_TEXT -> "Inside Books"
                        LibrarySearchMode.VIBE -> "Vibe"
                    }
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { viewModel.setSearchMode(mode) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = if (selected) null else BorderStroke(
                            0.75.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        )
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        if (searchMode == LibrarySearchMode.FULL_TEXT) {
            FullTextIndexStatusBar(
                progress = fullTextIndexProgress,
                onStartIndex = { viewModel.startFullTextIndex(forceRebuild = false) },
                onCancelIndex = viewModel::cancelFullTextIndex
            )
        }

        // Sticky Level 1: Clean Editorial Underline Tab Bar (hidden while actively searching so results get full room)
        if (searchQuery.isBlank() && searchMode != LibrarySearchMode.FULL_TEXT) {
            EditorialUnderlineTabBar(
                selectedTab = selectedTab,
                translatedCount = translatedBooks.size,
                collectionsCount = collections.size,
                hasRunningTranslation = hasRunningTranslation,
                onSelectTab = {
                    headerCollapsePx = 0f
                    viewModel.selectTab(it)
                }
            )
        }

        if (searchQuery.isNotBlank() || searchMode == LibrarySearchMode.FULL_TEXT) {
            when (searchMode) {
                LibrarySearchMode.FULL_TEXT -> {
                    if (searchQuery.trim().length < 2) {
                        EmptyPlaceholder(
                            title = "Search Inside Every Book",
                            subtitle = "Type any quote, character name, idiom, or phrase (2+ chars) to search across your entire indexed library and jump straight to the paragraph."
                        )
                    } else if (fullTextSearchResults.isEmpty()) {
                        EmptyPlaceholder(
                            title = if (fullTextIndexProgress.isIndexing) "Indexing books..." else "No passages found",
                            subtitle = if (fullTextIndexProgress.indexedBooks == 0) {
                                "Tap \"Index All\" above to build the offline FTS5 full-text index."
                            } else {
                                "Searched ${fullTextIndexProgress.indexedBooks} indexed books. Try another word or phrase."
                            }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item(key = "fts_count_header") {
                                Text(
                                    text = "${fullTextSearchResults.size} passages matched · Tap to jump into paragraph",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                                )
                            }
                            items(
                                fullTextSearchResults,
                                key = { (b, hit) -> "fts_${b.id}_${hit.chapterIndex}_${hit.charOffset}" }
                            ) { (book, hit) ->
                                FullTextHitRow(
                                    book = book,
                                    hit = hit,
                                    onClick = { onOpenReaderAt(book.id, hit.chapterIndex, hit.charOffset) }
                                )
                            }
                        }
                    }
                }

                LibrarySearchMode.VIBE -> {
                    if (vibeSearchResults.isEmpty()) {
                        EmptyPlaceholder(
                            title = "No vibe matches found",
                            subtitle = "Try broader mood words in English or Russian (e.g., magic, detective, space, cozy, dystopia)."
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(vibeSearchResults, key = { "vb_${it.book.id}" }) { match ->
                                VibeSearchResultRow(
                                    match = match,
                                    onClick = { onOpenBookDetail(match.book.id) }
                                )
                            }
                        }
                    }
                }

                LibrarySearchMode.TITLE -> {
                    if (searchResults.isEmpty()) {
                        EmptyPlaceholder(
                            title = "No matching books",
                            subtitle = "Try another keyword, or switch to \"Inside Books\" to search full prose."
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(searchResults, key = { "sr_${it.id}" }) { book ->
                                BookListRow(book = book, onClick = { onOpenBookDetail(book.id) })
                            }
                        }
                    }
                }
            }
            return
        }

        // Sticky Level 2: Unified Language Filter + Compact Sort Control on ONE clean row
        if (allBooksCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (languageCounts.isNotEmpty() && selectedTab != LibraryTab.TRANSLATED) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 16.dp, end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(languageCounts, key = { it.filter.name }) { bucket ->
                            val selected = languageFilter == bucket.filter
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { viewModel.selectLanguageFilter(bucket.filter) },
                                shape = RoundedCornerShape(18.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = if (selected) null else BorderStroke(
                                    0.75.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = bucket.filter.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                        ),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                    Text(
                                        text = bucket.count.toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        }
                        if (selectedTab == LibraryTab.ALL_BOOKS) {
                            item(key = "i_plus_1_filter") {
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable { viewModel.toggleSweetSpotOnly() },
                                    shape = RoundedCornerShape(18.dp),
                                    color = if (sweetSpotOnly) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                    border = if (sweetSpotOnly) null else BorderStroke(
                                        0.75.dp,
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                    )
                                ) {
                                    Text(
                                        text = "i+1",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = if (sweetSpotOnly) {
                                            MaterialTheme.colorScheme.onTertiary
                                        } else {
                                            MaterialTheme.colorScheme.tertiary
                                        },
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                // Compact Sort trigger + direction arrow pinned at right edge
                Row(
                    modifier = Modifier.padding(end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { showSortSheet = true },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = "Sort",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = currentSortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { viewModel.toggleSortDirection() },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (sortAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                contentDescription = "Toggle sort direction",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }

        if (allBooksCount == 0 && activeTranslationJobs.isEmpty()) {
            EmptyPlaceholder(
                title = "No books yet",
                subtitle = "Add a folder on your phone containing your FB2, EPUB, or PDF collection.",
                actionLabel = "Select Folder",
                onAction = onPickFolder
            )
            return
        }

        when (selectedTab) {
            LibraryTab.AUTHORS -> {
                if (authors.isEmpty()) {
                    EmptyPlaceholder(
                        title = "No authors in this language",
                        subtitle = "Switch the language filter above back to All."
                    )
                } else {
                    val listState = rememberLazyListState()
                    val scope = rememberCoroutineScope()
                    val showRail = authorSort == AuthorSortOption.NAME && authors.size >= 3
                    val letterIndices = remember(authors, showRail) {
                        if (!showRail) emptyList()
                        else buildAlphabetIndex(authors) { it.sortKey.ifBlank { it.authorName } }
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                end = if (letterIndices.size >= 2) 22.dp else 0.dp,
                                bottom = 24.dp
                            )
                        ) {
                            items(authors, key = { it.authorName }) { author ->
                                AuthorListRow(
                                    author = author,
                                    onClick = { onOpenAuthor(author.authorName) }
                                )
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 76.dp, end = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                )
                            }
                        }
                        if (letterIndices.size >= 2) {
                            AlphabetFastScrollRail(
                                entries = letterIndices,
                                onSelectIndex = { idx -> scope.launch { listState.scrollToItem(idx) } },
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                }
            }

            LibraryTab.SERIES -> {
                if (allSeries.isEmpty()) {
                    EmptyPlaceholder(
                        title = "No series found",
                        subtitle = "No series match this language yet. You can also assign a series manually on any book detail screen."
                    )
                } else {
                    val gridState = rememberLazyGridState()
                    val scope = rememberCoroutineScope()
                    val showRail = seriesSort == SeriesSortOption.NAME && allSeries.size >= 4
                    val letterIndices = remember(allSeries, showRail) {
                        if (!showRail) emptyList()
                        else buildAlphabetIndex(allSeries) { it.seriesName }
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(2),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = if (letterIndices.size >= 2) 28.dp else 16.dp,
                                top = 8.dp,
                                bottom = 24.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(allSeries, key = { it.seriesName }) { series ->
                                SeriesStackCard(
                                    seriesName = series.seriesName,
                                    authorName = series.authorName,
                                    bookCount = series.bookCount,
                                    finishedCount = series.finishedCount,
                                    sampleCoverPath = series.sampleCoverPath,
                                    sampleColorSeed = series.sampleColorSeed,
                                    languagesTag = series.languagesBadge,
                                    overallProgress = series.overallProgress,
                                    missingBadgeLabel = series.missingBadgeLabel,
                                    nextBookLabel = series.nextBookActionLabel,
                                    onClick = { onOpenSeries(series.seriesName) }
                                )
                            }
                        }
                        if (letterIndices.size >= 2) {
                            AlphabetFastScrollRail(
                                entries = letterIndices,
                                onSelectIndex = { idx -> scope.launch { gridState.scrollToItem(idx) } },
                                modifier = Modifier.align(Alignment.CenterEnd)
                            )
                        }
                    }
                }
            }

            LibraryTab.ALL_BOOKS -> {
                if (foldedFilteredBooks.isEmpty()) {
                    EmptyPlaceholder(
                        title = "No books in this language",
                        subtitle = "Choose All in the language filter above."
                    )
                } else {
                    val primaryBooks = remember(foldedFilteredBooks) { foldedFilteredBooks.map { it.primary } }
                    val editionCounts = remember(foldedFilteredBooks) {
                        foldedFilteredBooks.associate { it.primary.id to it.editionCount }
                    }
                    val effectiveRatings = remember(foldedFilteredBooks) {
                        foldedFilteredBooks.associate { it.primary.id to it.effectiveRating }
                    }
                    val showRail = bookSort in setOf(BookSortOption.TITLE, BookSortOption.AUTHOR) && primaryBooks.size >= 4
                    val letterIndices = remember(primaryBooks, bookSort, showRail) {
                        if (!showRail) emptyList()
                        else buildAlphabetIndex(primaryBooks) { b ->
                            if (bookSort == BookSortOption.AUTHOR) b.authorSortKey else b.title
                        }
                    }
                    BooksCollectionView(
                        books = primaryBooks,
                        gridView = gridView,
                        showLanguageAlways = languageFilter != LibraryLanguageFilter.ALL,
                        letterIndices = letterIndices,
                        editionCounts = editionCounts,
                        effectiveRatings = effectiveRatings,
                        compassScores = compassScores,
                        scrollResetKey = Triple(bookSort, sortAscending, languageFilter),
                        onOpenBookDetail = onOpenBookDetail
                    )
                }
            }

            LibraryTab.COLLECTIONS -> {
                CollectionsTabContent(
                    collections = collections,
                    itemsByCollection = collectionItemsByCollection,
                    booksById = booksById,
                    tasteDna = localTasteDna,
                    tasteProfile = tasteProfile,
                    onOpenAiCurator = { showCuratorSheet = true },
                    onCreateManualCollection = { showCreateCollectionDialog = true },
                    onOpenTasteDna = { showTasteDnaSheet = true },
                    onOpenRatedBooksHub = { openMy ->
                        ratedHubOpenMyRatings = openMy
                        showRatedBooksHub = true
                    },
                    onOpenCollection = { col -> openedCollectionId = col.id }
                )
            }

            LibraryTab.TRANSLATED -> {
                if (activeTranslationJobs.isEmpty() && translatedBooks.isEmpty()) {
                    EmptyPlaceholder(
                        title = "No translated books yet",
                        subtitle = "Open any non-English book and tap \"Translate to English (AI)\" using your OpenCode Go, DeepSeek, or OpenAI key.",
                        actionLabel = "Configure API Key",
                        onAction = onOpenSettings
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (activeTranslationJobs.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Active Translations",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(activeTranslationJobs, key = { "job_${it.sourceBookId}" }) { job ->
                                BookTranslationJobCard(
                                    job = job,
                                    onOpenTranslatedBook = { id -> onOpenReader(id) },
                                    onCancel = { viewModel.cancelBookTranslation(job.sourceBookId) },
                                    onDismiss = { viewModel.dismissBookTranslationJob(job.sourceBookId) }
                                )
                            }
                        }

                        if (translatedBooks.isNotEmpty()) {
                            item {
                                Text(
                                    text = "Completed Translations (${translatedBooks.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(top = if (activeTranslationJobs.isNotEmpty()) 6.dp else 0.dp)
                                )
                            }
                            if (gridView) {
                                val rows = translatedBooks.chunked(3)
                                items(rows.size, key = { "tr_row_$it" }) { idx ->
                                    val row = rows[idx]
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        row.forEach { book ->
                                            BookGridCard(
                                                book = book,
                                                onClick = { onOpenBookDetail(book.id) },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            } else {
                                items(translatedBooks, key = { "tr_${it.id}" }) { book ->
                                    BookListRow(book = book, onClick = { onOpenBookDetail(book.id) })
                                }
                            }
                        }
                    }
                }
            }

            LibraryTab.SHELVES -> {
                val shelfOptions = listOf(
                    ReadingStatus.READING to "Reading",
                    ReadingStatus.WANT_TO_READ to "Up Next",
                    ReadingStatus.FINISHED to "Finished",
                    ReadingStatus.UNREAD to "Unread"
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(shelfOptions) { (status, label) ->
                        FilterChip(
                            selected = shelfStatus == status,
                            onClick = { viewModel.selectShelfStatus(status) },
                            label = { Text(label) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
                if (shelfBooks.isEmpty()) {
                    EmptyPlaceholder(
                        title = "This shelf is empty",
                        subtitle = "Set a book's status from its details page or start reading to populate your shelves."
                    )
                } else {
                    BooksCollectionView(
                        books = shelfBooks,
                        gridView = gridView,
                        onOpenBookDetail = onOpenBookDetail
                    )
                }
            }
        }
    }

    if (showCompassSheet) {
        LexicalCompassSheet(
            viewModel = viewModel,
            onOpenBookDetail = onOpenBookDetail,
            onOpenReader = onOpenReader,
            onDismiss = { showCompassSheet = false }
        )
    }

    if (showCuratorSheet) {
        LibraryCuratorSheet(
            totalBooksCount = allBooksCount,
            totalRatedCount = localTasteDna.totalRatedCount,
            externalRatingsByKey = externalRatingsByKey,
            draft = curatorDraft,
            isLoading = isCuratingRoadmap,
            errorMessage = curatorError,
            onGenerate = viewModel::generateCuratedRoadmap,
            onSaveDraft = { draft ->
                viewModel.saveCuratedRoadmap(draft)
                showCuratorSheet = false
            },
            onOpenBookDetail = { id ->
                showCuratorSheet = false
                onOpenBookDetail(id)
            },
            onRateMissingBook = { title, author, rating, note ->
                quickRateTarget = Triple(title, author, rating to note)
            },
            onOpenRatedBooksHub = {
                showCuratorSheet = false
                ratedHubOpenMyRatings = false
                showRatedBooksHub = true
            },
            onDismiss = {
                viewModel.clearCuratorDraft()
                showCuratorSheet = false
            }
        )
    }

    if (showCreateCollectionDialog) {
        CreateCollectionDialog(
            onCreate = { title, desc, accent, ordered ->
                viewModel.createManualCollection(title, desc, accent, ordered)
            },
            onDismiss = { showCreateCollectionDialog = false }
        )
    }

    if (showTasteDnaSheet) {
        TasteDnaSheet(
            dna = localTasteDna,
            aiProfile = tasteProfile,
            isGeneratingAi = isGeneratingTasteAi,
            aiError = tasteAiError,
            onGenerateAiPortrait = viewModel::generateAiTastePortrait,
            onCurateFromDna = { showCuratorSheet = true },
            onOpenRatedBooksHub = {
                ratedHubOpenMyRatings = true
                showRatedBooksHub = true
            },
            onDismiss = { showTasteDnaSheet = false }
        )
    }

    if (showRatedBooksHub) {
        RatedBooksHubSheet(
            allBooks = allBooksList,
            externalRatings = externalRatings,
            onlineResults = onlineSearchResults,
            isSearchingOnline = isSearchingOnline,
            onlineError = onlineSearchError,
            initialOpenMyRatings = ratedHubOpenMyRatings,
            onSearchOnline = viewModel::searchBooksOnline,
            onRateLibraryBook = { bId, r, n -> viewModel.rateLibraryBook(bId, r, n) },
            onRateExternalBook = viewModel::rateExternalBook,
            onDeleteExternalRating = viewModel::deleteExternalRating,
            onOpenBookDetail = onOpenBookDetail,
            onDismiss = {
                viewModel.clearOnlineSearch()
                showRatedBooksHub = false
            }
        )
    }

    quickRateTarget?.let { (mTitle, mAuthor, rPair) ->
        QuickRateExternalDialog(
            title = mTitle,
            author = mAuthor,
            initialRating = rPair.first,
            initialNote = rPair.second,
            source = "AI Curator",
            onSave = { newRating, newNote ->
                viewModel.rateExternalBook(
                    title = mTitle,
                    author = mAuthor,
                    rating = newRating,
                    reviewNote = newNote,
                    source = "AI Curator"
                )
            },
            onRemove = {
                viewModel.rateExternalBook(
                    title = mTitle,
                    author = mAuthor,
                    rating = 0,
                    reviewNote = "",
                    source = "AI Curator"
                )
            },
            onDismiss = { quickRateTarget = null }
        )
    }

    openedCollectionId?.let { colId ->
        val col = collections.firstOrNull { it.id == colId }
        if (col != null) {
            CollectionDetailSheet(
                collection = col,
                items = collectionItemsByCollection[col.id].orEmpty(),
                booksById = booksById,
                allBooks = allBooksList,
                externalRatingsByKey = externalRatingsByKey,
                onOpenBook = { id ->
                    openedCollectionId = null
                    onOpenBookDetail(id)
                },
                onAddBookToCollection = { bId, rat, tag ->
                    viewModel.addBookToCollection(col.id, bId, rat, tag)
                },
                onRemoveItem = { itemId -> viewModel.removeCollectionItem(col.id, itemId) },
                onMoveItem = { itemId, up -> viewModel.moveCollectionItem(col.id, itemId, up) },
                onUpdateItemNote = { itemId, rat, tag -> viewModel.updateCollectionItemNote(col.id, itemId, rat, tag) },
                onRateMissingBook = { title, author, rating, note ->
                    quickRateTarget = Triple(title, author, rating to note)
                },
                onDeleteCollection = {
                    viewModel.deleteCollection(col.id)
                    openedCollectionId = null
                },
                onDismiss = { openedCollectionId = null }
            )
        }
    }

    if (showHygieneSheet) {
        LibraryHygieneSheet(
            viewModel = viewModel,
            onOpenBookDetail = onOpenBookDetail,
            onDismiss = {
                viewModel.clearStatusBanner()
                showHygieneSheet = false
            }
        )
    }

    if (showSortSheet) {
        ModalBottomSheet(onDismissRequest = { showSortSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = "Sort by",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 10.dp)
                )

                when (selectedTab) {
                    LibraryTab.AUTHORS -> {
                        AuthorSortOption.entries.forEach { opt ->
                            SortOptionRow(
                                label = opt.label,
                                selected = authorSort == opt,
                                ascending = sortAscending,
                                onClick = {
                                    viewModel.selectAuthorSort(opt)
                                    showSortSheet = false
                                }
                            )
                        }
                    }
                    LibraryTab.SERIES -> {
                        SeriesSortOption.entries.forEach { opt ->
                            SortOptionRow(
                                label = opt.label,
                                selected = seriesSort == opt,
                                ascending = sortAscending,
                                onClick = {
                                    viewModel.selectSeriesSort(opt)
                                    showSortSheet = false
                                }
                            )
                        }
                    }
                    else -> {
                        BookSortOption.entries.forEach { opt ->
                            SortOptionRow(
                                label = opt.label,
                                selected = bookSort == opt,
                                ascending = sortAscending,
                                onClick = {
                                    viewModel.selectBookSort(opt)
                                    showSortSheet = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    searchMode: LibrarySearchMode,
    onCycleMode: () -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val activeAccent = searchMode != LibrarySearchMode.TITLE
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp),
        shape = RoundedCornerShape(13.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            0.75.dp,
            if (activeAccent) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when (searchMode) {
                    LibrarySearchMode.TITLE -> Icons.Rounded.Search
                    LibrarySearchMode.FULL_TEXT -> Icons.Rounded.FindInPage
                    LibrarySearchMode.VIBE -> Icons.Rounded.AutoAwesome
                },
                contentDescription = null,
                tint = if (activeAccent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .clickable(onClick = onCycleMode),
                shape = RoundedCornerShape(9.dp),
                color = if (activeAccent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Text(
                    text = searchMode.label,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (activeAccent) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun FullTextIndexStatusBar(
    progress: FullTextIndexProgress,
    onStartIndex: () -> Unit,
    onCancelIndex: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (progress.isIndexing) {
                            "${progress.engineName} indexing ${progress.indexedBooks} / ${progress.totalBooks}..."
                        } else {
                            "${progress.engineName} · ${progress.indexedBooks} / ${progress.totalBooks} books indexed"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sub = if (progress.isIndexing && progress.currentTitle.isNotBlank()) {
                        progress.currentTitle
                    } else if (progress.totalChunks > 0) {
                        "${progress.totalChunks} searchable passages ready"
                    } else {
                        "Builds an offline full-text index in background"
                    }
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (progress.isIndexing) {
                    TextButton(onClick = onCancelIndex) {
                        Text("Stop", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    TextButton(onClick = onStartIndex) {
                        Text(
                            text = if (progress.indexedBooks < progress.totalBooks) "Index All" else "Update",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }
            if (progress.isIndexing && progress.totalBooks > 0) {
                Spacer(Modifier.height(5.dp))
                LinearProgressIndicator(
                    progress = { (progress.indexedBooks.toFloat() / progress.totalBooks.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            }
        }
    }
}

@Composable
private fun FullTextHitRow(
    book: BookEntity,
    hit: FullTextHit,
    onClick: () -> Unit
) {
    val highlightColor = MaterialTheme.colorScheme.primary
    val highlightBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    val annotatedSnippet = remember(hit.snippet, hit.matchedTerms, highlightColor) {
        buildAnnotatedString {
            append(hit.snippet)
            val lower = hit.snippet.lowercase()
            for (term in hit.matchedTerms.distinct()) {
                if (term.length < 2) continue
                val needle = term.lowercase()
                var start = lower.indexOf(needle)
                while (start >= 0 && start + needle.length <= hit.snippet.length) {
                    addStyle(
                        SpanStyle(
                            color = highlightColor,
                            background = highlightBg,
                            fontWeight = FontWeight.SemiBold
                        ),
                        start = start,
                        end = start + needle.length
                    )
                    start = lower.indexOf(needle, startIndex = start + needle.length)
                }
            }
        }
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            BookCoverArt(
                title = book.title,
                author = book.authorNormalized,
                coverPath = book.coverPath,
                colorSeed = book.coverColorSeed,
                languageBadge = book.language,
                isAiTranslated = book.isAiTranslated,
                modifier = Modifier.width(46.dp),
                cornerRadius = 5.dp,
                elevation = 2.dp,
                compactText = true
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = LiterataFontFamily,
                        fontWeight = FontWeight.SemiBold
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = "${book.authorNormalized} · ${hit.chapterTitle.ifBlank { "Ch. ${hit.chapterIndex + 1}" }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    text = annotatedSnippet,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = LiterataFontFamily,
                        lineHeight = 18.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun VibeSearchResultRow(
    match: VibeMatch,
    onClick: () -> Unit
) {
    val book = match.book
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCoverArt(
                title = book.title,
                author = book.authorNormalized,
                coverPath = book.coverPath,
                colorSeed = book.coverColorSeed,
                formatBadge = book.format,
                languageBadge = book.language,
                isAiTranslated = book.isAiTranslated,
                showLanguageAlways = true,
                modifier = Modifier.width(54.dp),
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
                Text(
                    text = book.authorNormalized,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = match.reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EditorialUnderlineTabBar(
    selectedTab: LibraryTab,
    translatedCount: Int,
    collectionsCount: Int = 0,
    hasRunningTranslation: Boolean,
    onSelectTab: (LibraryTab) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            items(LibraryTab.entries) { tab ->
                val selected = selectedTab == tab
                val indicatorWidth by animateDpAsState(
                    targetValue = if (selected) 26.dp else 0.dp,
                    animationSpec = tween(200),
                    label = "tab_indicator"
                )
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (tab == LibraryTab.TRANSLATED && hasRunningTranslation) {
                            PulsingStatusDot()
                        } else if (tab == LibraryTab.TRANSLATED) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        val label = when {
                            tab == LibraryTab.TRANSLATED && translatedCount > 0 -> "${tab.label} ($translatedCount)"
                            tab == LibraryTab.COLLECTIONS && collectionsCount > 0 -> "${tab.label} ($collectionsCount)"
                            else -> tab.label
                        }
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (selected) {
                                MaterialTheme.colorScheme.onBackground
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .width(indicatorWidth)
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

private fun <T> buildAlphabetIndex(items: List<T>, keySelector: (T) -> String): List<Pair<Char, Int>> {
    val result = mutableListOf<Pair<Char, Int>>()
    val seen = HashSet<Char>()
    items.forEachIndexed { idx, item ->
        val raw = keySelector(item).trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: '#'
        val bucket = if (raw.isLetter()) raw else '#'
        if (seen.add(bucket)) {
            result += bucket to idx
        }
    }
    return result
}

@Composable
fun AlphabetFastScrollRail(
    entries: List<Pair<Char, Int>>,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (entries.size < 2) return
    val haptics = LocalHapticFeedback.current
    var activeLetter by remember { mutableStateOf<Char?>(null) }
    var railHeightPx by remember { mutableFloatStateOf(1f) }

    fun jumpForY(y: Float) {
        val frac = (y / railHeightPx.coerceAtLeast(1f)).coerceIn(0f, 0.999f)
        val idx = (frac * entries.size).toInt().coerceIn(0, entries.lastIndex)
        val (letter, listIndex) = entries[idx]
        if (letter != activeLetter) {
            activeLetter = letter
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onSelectIndex(listIndex)
        }
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 12.dp, horizontal = 2.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        // Floating active letter preview bubble
        AnimatedVisibility(
            visible = activeLetter != null,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 34.dp)
        ) {
            Surface(
                modifier = Modifier
                    .size(52.dp)
                    .shadow(8.dp, CircleShape),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = activeLetter?.toString().orEmpty(),
                        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = LiterataFontFamily),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }

        // Slim vertical letter scrubber strip
        Column(
            modifier = Modifier
                .width(22.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f))
                .onSizeChanged { railHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(entries) {
                    detectVerticalDragGestures(
                        onDragStart = { offset -> jumpForY(offset.y) },
                        onVerticalDrag = { change, _ -> jumpForY(change.position.y) },
                        onDragEnd = { activeLetter = null },
                        onDragCancel = { activeLetter = null }
                    )
                }
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            // Cap visible labels cleanly for very mixed-script alphabets while preserving full scrub precision
            val displayEntries = if (entries.size <= 28) entries else entries.filterIndexed { i, _ -> i % 2 == 0 }
            displayEntries.forEach { (letter, listIndex) ->
                val isCurrent = activeLetter == letter
                Text(
                    text = letter.toString(),
                    fontSize = 9.5.sp,
                    lineHeight = 12.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectIndex(listIndex)
                    }
                )
            }
        }
    }
}

@Composable
private fun SortOptionRow(
    label: String,
    selected: Boolean,
    ascending: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                else Color.Transparent
            )
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
        if (selected) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = if (ascending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun AuthorListRow(
    author: AuthorSummary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BookCoverArt(
            title = author.authorName,
            author = "",
            coverPath = author.sampleCoverPath,
            colorSeed = author.sampleColorSeed,
            modifier = Modifier.width(46.dp),
            cornerRadius = 6.dp,
            elevation = 2.dp,
            compactText = true
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = author.authorName,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = LiterataFontFamily),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            val parts = buildList {
                add(pluralBooks(author.bookCount))
                if (author.seriesCount > 0) add(pluralSeries(author.seriesCount))
                if (author.finishedCount > 0) add("${author.finishedCount} finished")
            }
            Text(
                text = parts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun BooksCollectionView(
    books: List<BookEntity>,
    gridView: Boolean,
    showLanguageAlways: Boolean = false,
    letterIndices: List<Pair<Char, Int>> = emptyList(),
    editionCounts: Map<Long, Int> = emptyMap(),
    effectiveRatings: Map<Long, Int> = emptyMap(),
    compassScores: Map<Long, BookCompassScore> = emptyMap(),
    scrollResetKey: Any = Unit,
    onOpenBookDetail: (Long) -> Unit
) {
    val scope = rememberCoroutineScope()
    val hasRail = letterIndices.size >= 2

    if (gridView) {
        val gridState: LazyGridState = rememberLazyGridState()
        LaunchedEffect(scrollResetKey) {
            if (books.isNotEmpty()) gridState.scrollToItem(0)
        }
        Box(modifier = Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = if (hasRail) 28.dp else 16.dp,
                    top = 8.dp,
                    bottom = 24.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(books, key = { it.id }) { book ->
                    BookGridCard(
                        book = book,
                        showLanguageAlways = showLanguageAlways,
                        editionCount = editionCounts[book.id] ?: 1,
                        displayRating = effectiveRatings[book.id] ?: book.userRating,
                        compassScore = compassScores[book.id],
                        onClick = { onOpenBookDetail(book.id) }
                    )
                }
            }
            if (hasRail) {
                AlphabetFastScrollRail(
                    entries = letterIndices,
                    onSelectIndex = { idx -> scope.launch { gridState.scrollToItem(idx) } },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }
    } else {
        val listState: LazyListState = rememberLazyListState()
        LaunchedEffect(scrollResetKey) {
            if (books.isNotEmpty()) listState.scrollToItem(0)
        }
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = if (hasRail) 28.dp else 16.dp,
                    top = 8.dp,
                    bottom = 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(books, key = { it.id }) { book ->
                    BookListRow(
                        book = book,
                        showLanguageAlways = showLanguageAlways,
                        editionCount = editionCounts[book.id] ?: 1,
                        displayRating = effectiveRatings[book.id] ?: book.userRating,
                        compassScore = compassScores[book.id],
                        onClick = { onOpenBookDetail(book.id) }
                    )
                }
            }
            if (hasRail) {
                AlphabetFastScrollRail(
                    entries = letterIndices,
                    onSelectIndex = { idx -> scope.launch { listState.scrollToItem(idx) } },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }
    }
}

@Composable
fun BookGridCard(
    book: BookEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLanguageAlways: Boolean = false,
    editionCount: Int = 1,
    displayRating: Int = book.userRating,
    compassScore: BookCompassScore? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            BookCoverArt(
                title = book.title,
                author = book.authorNormalized,
                coverPath = book.coverPath,
                colorSeed = book.coverColorSeed,
                formatBadge = book.format,
                languageBadge = book.language,
                isAiTranslated = book.isAiTranslated,
                showLanguageAlways = showLanguageAlways,
                seriesIndexBadge = book.seriesIndex,
                progressPercent = book.progressPercent,
                modifier = Modifier.fillMaxWidth(),
                compactText = true
            )
            if (displayRating in 1..5) {
                RatingBadgePill(
                    rating = displayRating,
                    darkOverlay = true,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 5.dp, top = 5.dp)
                )
            }
            if (compassScore != null && book.language.equals("en", ignoreCase = true)) {
                val badgeBg = bucketAccentColor(compassScore.bucket)
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 5.dp, bottom = 7.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = badgeBg.copy(alpha = 0.92f)
                ) {
                    Text(
                        text = compassScore.fullSummaryBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            if (editionCount > 1) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 5.dp, bottom = 7.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.86f)
                ) {
                    Text(
                        text = "$editionCount ed.",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = book.title,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = LiterataFontFamily),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = book.authorNormalized,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun BookListRow(
    book: BookEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showLanguageAlways: Boolean = false,
    editionCount: Int = 1,
    displayRating: Int = book.userRating,
    compassScore: BookCompassScore? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BookCoverArt(
                title = book.title,
                author = book.authorNormalized,
                coverPath = book.coverPath,
                colorSeed = book.coverColorSeed,
                formatBadge = book.format,
                languageBadge = book.language,
                isAiTranslated = book.isAiTranslated,
                showLanguageAlways = showLanguageAlways,
                seriesIndexBadge = book.seriesIndex,
                progressPercent = book.progressPercent,
                modifier = Modifier.width(54.dp),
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
                Spacer(Modifier.height(2.dp))
                val subtitleSuffix = buildString {
                    if (editionCount > 1) append(" · $editionCount editions")
                    if (compassScore != null && book.language.equals("en", true)) {
                        append(" · ${compassScore.fullSummaryBadge}")
                    }
                }
                Text(
                    text = book.authorNormalized + subtitleSuffix,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!book.seriesName.isNullOrBlank()) {
                    val idxText = book.seriesIndex?.let {
                        if (it % 1f == 0f) " #${it.toInt()}" else " #$it"
                    }.orEmpty()
                    Text(
                        text = "${book.seriesName}$idxText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (displayRating in 1..5) {
                        RatingBadgePill(rating = displayRating)
                    }
                    StatusPill(status = book.readingStatus)
                }
                if (book.progressPercent > 0.01f) {
                    Spacer(Modifier.height(4.dp))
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
