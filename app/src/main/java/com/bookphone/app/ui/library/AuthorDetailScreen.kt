package com.bookphone.app.ui.library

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.ui.theme.BookCoverArt
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.pluralBooks
import com.bookphone.app.ui.theme.pluralSeries

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthorDetailScreen(
    authorName: String,
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onOpenSeries: (String) -> Unit,
    onOpenBookDetail: (Long) -> Unit
) {
    val booksFlow = remember(authorName) { viewModel.observeBooksByAuthor(authorName) }
    val allAuthorBooks by booksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val rootLang by viewModel.languageFilter.collectAsStateWithLifecycle()

    // Show series matching the root language (including ALL language variants inside a mixed-language series!)
    val books = remember(allAuthorBooks, rootLang) {
        if (rootLang == LibraryLanguageFilter.ALL) {
            allAuthorBooks
        } else {
            val matchingSeriesNames = allAuthorBooks
                .filter { !it.seriesName.isNullOrBlank() && LibraryViewModel.matchesLanguage(it, rootLang) }
                .mapTo(HashSet()) { it.seriesName!! }
            allAuthorBooks.filter { b ->
                LibraryViewModel.matchesLanguage(b, rootLang) ||
                    (b.seriesName != null && b.seriesName in matchingSeriesNames)
            }
        }
    }

    val seriesGroups = remember(books) {
        books
            .filter { !it.seriesName.isNullOrBlank() }
            .groupBy { it.seriesName!! }
            .entries
            .sortedBy { it.key.lowercase() }
    }
    val standaloneBooks = remember(books) {
        books.filter { it.seriesName.isNullOrBlank() }
    }
    val finishedCount = remember(books) {
        books.count { it.readingStatus == ReadingStatus.FINISHED }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = authorName,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = buildList {
                            add(pluralBooks(books.size))
                            if (seriesGroups.isNotEmpty()) add(pluralSeries(seriesGroups.size))
                            if (finishedCount > 0) add("$finishedCount finished")
                        }.joinToString(" · ")
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            if (seriesGroups.isNotEmpty()) {
                item {
                    Text(
                        text = "Series",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp)
                    )
                }

                items(seriesGroups, key = { it.key }) { (seriesName, seriesBooks) ->
                    AuthorSeriesBlock(
                        seriesName = seriesName,
                        books = seriesBooks,
                        onOpenSeries = { onOpenSeries(seriesName) },
                        onOpenBook = onOpenBookDetail
                    )
                }
            }

            if (standaloneBooks.isNotEmpty()) {
                item {
                    Text(
                        text = if (seriesGroups.isNotEmpty()) "Standalone Books" else "Books",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp)
                    )
                }

                // Render standalone books in clean 3-column rows inside the LazyColumn
                val rows = standaloneBooks.chunked(3)
                items(rows.size, key = { "row_$it" }) { rowIndex ->
                    val rowBooks = rows[rowIndex]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        rowBooks.forEach { book ->
                            BookGridCard(
                                book = book,
                                onClick = { onOpenBookDetail(book.id) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(3 - rowBooks.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthorSeriesBlock(
    seriesName: String,
    books: List<BookEntity>,
    onOpenSeries: () -> Unit,
    onOpenBook: (Long) -> Unit
) {
    val finished = books.count { it.readingStatus == ReadingStatus.FINISHED }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 7.dp),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(vertical = 14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenSeries)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = seriesName,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${pluralBooks(books.size)} · $finished of ${books.size} finished",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = "Open series",
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            if (finished > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (finished.toFloat() / books.size.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(3.5.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )
            }

            Spacer(Modifier.height(12.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(books, key = { it.id }) { book ->
                    Column(
                        modifier = Modifier
                            .width(96.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenBook(book.id) }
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
                            seriesIndexBadge = book.seriesIndex,
                            progressPercent = book.progressPercent,
                            modifier = Modifier.fillMaxWidth(),
                            compactText = true
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = LiterataFontFamily),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
