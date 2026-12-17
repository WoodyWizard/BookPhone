package com.bookphone.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.lexical.LexicalBucket
import com.bookphone.app.data.prefs.AppThemeMode
import com.bookphone.app.data.prefs.DailyReadingStats
import com.bookphone.app.ui.library.LexicalCompassSheet
import com.bookphone.app.ui.library.LibraryViewModel
import com.bookphone.app.ui.library.TonightsPickSheet
import com.bookphone.app.ui.theme.BookCoverArt
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.ScanProgressBanner
import com.bookphone.app.ui.theme.editorialPaletteForSeed
import com.bookphone.app.ui.theme.pluralBooks
import com.bookphone.app.ui.theme.pluralDays
import com.bookphone.app.ui.theme.pluralWords
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    viewModel: LibraryViewModel,
    onOpenReader: (Long) -> Unit,
    onOpenBookDetail: (Long) -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenTranslatedTab: () -> Unit,
    onOpenFlashcards: () -> Unit,
    onOpenSettings: () -> Unit,
    onPickFolder: () -> Unit
) {
    val recentBooks by viewModel.recentBooks.collectAsStateWithLifecycle()
    val allBooks by viewModel.allBooks.collectAsStateWithLifecycle()
    val totalCount by viewModel.totalBookCount.collectAsStateWithLifecycle()
    val dueCards by viewModel.dueCardsCount.collectAsStateWithLifecycle()
    val totalVocab by viewModel.totalVocabCount.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val settings by viewModel.readerSettings.collectAsStateWithLifecycle()
    val dailyStats by viewModel.dailyStats.collectAsStateWithLifecycle()
    val compassScores by viewModel.compassScores.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    var showTonightsPickSheet by remember { mutableStateOf(false) }
    var showCompassSheet by remember { mutableStateOf(false) }

    val isDarkApp = when (settings.appTheme) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val currentBook = recentBooks.firstOrNull()
    val otherRecent = recentBooks.drop(1)
    val englishSpotlight = allBooks.filter { it.language.equals("en", ignoreCase = true) }.take(10)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 10.dp, top = 16.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "BookPhone",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (totalCount > 0) {
                        Text(
                            text = "${pluralBooks(totalCount)} in your library",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.preferences.toggleAppDarkMode(isDarkApp)
                    }) {
                        Icon(
                            imageVector = if (isDarkApp) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                            contentDescription = if (isDarkApp) "Switch to Light Mode" else "Switch to Dark Mode",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            ScanProgressBanner(progress = scanProgress)
        }

        if (totalCount == 0) {
            item {
                WelcomeOnboardingCard(
                    onPickFolder = onPickFolder,
                    onOpenSettings = onOpenSettings
                )
            }
        } else {
            // Hero "Reading Now" card with subtle ambient cover tint
            item {
                if (currentBook != null) {
                    SectionTitle(
                        title = "Reading Now",
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 10.dp)
                    )
                    CurrentlyReadingHeroCard(
                        book = currentBook,
                        onContinue = { onOpenReader(currentBook.id) },
                        onDetail = { onOpenBookDetail(currentBook.id) }
                    )
                } else {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Row(
                            modifier = Modifier.padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoStories,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Your library is ready",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "Open any book from the catalog to start reading.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = onOpenLibrary,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Browse")
                            }
                        }
                    }
                }
            }

            // Compact daily reading & learning rhythm strip
            if (dailyStats.readingSecondsToday > 0 || dailyStats.wordsLookedUpToday > 0 || dailyStats.streakDays > 0) {
                item {
                    Spacer(Modifier.height(10.dp))
                    DailyRhythmPill(stats = dailyStats)
                }
            }

            // Flashcards review banner
            if (totalVocab > 0) {
                item {
                    Spacer(Modifier.height(12.dp))
                    FlashcardsCalloutCard(
                        dueCount = dueCards,
                        totalCount = totalVocab,
                        onOpen = onOpenFlashcards
                    )
                }
            }

            // Smart Discovery Row: "Tonight's Pick" + "i+1 Vocab Compass" side-by-side!
            item {
                Spacer(Modifier.height(12.dp))
                val sweetCount = compassScores.values.count { it.bucket == LexicalBucket.SWEET_SPOT }
                SmartDiscoveryQuickRow(
                    sweetSpotCount = sweetCount,
                    hasEnglishBooks = englishSpotlight.isNotEmpty(),
                    onOpenTonightsPick = { showTonightsPickSheet = true },
                    onOpenCompass = { showCompassSheet = true }
                )
            }

            // Recently opened carousel
            if (otherRecent.isNotEmpty()) {
                item {
                    SectionTitle(
                        title = "Continue Reading",
                        actionLabel = "All",
                        onAction = onOpenLibrary,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 10.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(otherRecent, key = { it.id }) { book ->
                            RecentBookRailItem(
                                book = book,
                                onClick = { onOpenBookDetail(book.id) }
                            )
                        }
                    }
                }
            }

            // English books shelf for quick access to English reading + 1-tap translation
            if (englishSpotlight.isNotEmpty()) {
                item {
                    SectionTitle(
                        title = "In English",
                        actionLabel = "Library",
                        onAction = onOpenLibrary,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 10.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(englishSpotlight, key = { "en_${it.id}" }) { book ->
                            RecentBookRailItem(
                                book = book,
                                onClick = { onOpenBookDetail(book.id) }
                            )
                        }
                    }
                }
            } else if (recentBooks.isEmpty() && allBooks.isNotEmpty()) {
                item {
                    SectionTitle(
                        title = "Recently Added",
                        actionLabel = "All",
                        onAction = onOpenLibrary,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 10.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(allBooks.take(12), key = { "add_${it.id}" }) { book ->
                            RecentBookRailItem(
                                book = book,
                                onClick = { onOpenBookDetail(book.id) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showTonightsPickSheet) {
        TonightsPickSheet(
            viewModel = viewModel,
            onOpenBookDetail = onOpenBookDetail,
            onOpenReader = onOpenReader,
            onDismiss = { showTonightsPickSheet = false }
        )
    }

    if (showCompassSheet) {
        LexicalCompassSheet(
            viewModel = viewModel,
            onOpenBookDetail = onOpenBookDetail,
            onOpenReader = onOpenReader,
            onDismiss = { showCompassSheet = false }
        )
    }
}

@Composable
private fun SmartDiscoveryQuickRow(
    sweetSpotCount: Int,
    hasEnglishBooks: Boolean,
    onOpenTonightsPick: () -> Unit,
    onOpenCompass: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenTonightsPick),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Spacer(Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tonight's Pick",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "By mood & vibe",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenCompass),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Explore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(17.dp)
                    )
                }
                Spacer(Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "i+1 Compass",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = when {
                            sweetSpotCount > 0 -> "$sweetSpotCount ideal match" + if (sweetSpotCount == 1) "" else "es"
                            hasEnglishBooks -> "Match EN shelf"
                            else -> "Vocab radar"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DailyRhythmPill(stats: DailyReadingStats) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                val parts = buildList {
                    if (stats.readingSecondsToday > 0) add("Today ${stats.readingMinutesToday}m")
                    if (stats.wordsLookedUpToday > 0) add("${pluralWords(stats.wordsLookedUpToday)} looked up")
                }
                Text(
                    text = parts.ifEmpty { listOf("Active today") }.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (stats.streakDays > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = pluralDays(stats.streakDays),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeOnboardingCard(
    onPickFolder: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(24.dp)) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoStories,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Your entire library, organized",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Choose a folder with your books (FB2, FB2.ZIP, EPUB, PDF, TXT, RTF). BookPhone automatically groups authors and series, extracts covers, and gives you instant 1-tap offline English translation.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onPickFolder,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Select Books Folder")
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOpenSettings,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Translation & Storage Settings")
            }
        }
    }
}

@Composable
private fun CurrentlyReadingHeroCard(
    book: BookEntity,
    onContinue: () -> Unit,
    onDetail: () -> Unit
) {
    val coverTint = editorialPaletteForSeed(book.coverColorSeed).bgTop
    val surfaceLow = MaterialTheme.colorScheme.surfaceContainerLow

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onDetail),
        shape = RoundedCornerShape(22.dp),
        color = surfaceLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        tonalElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            coverTint.copy(alpha = 0.14f),
                            Color.Transparent
                        )
                    )
                )
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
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
                    seriesIndexBadge = book.seriesIndex,
                    progressPercent = book.progressPercent,
                    modifier = Modifier.width(104.dp),
                    elevation = 8.dp
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (!book.seriesName.isNullOrBlank()) {
                        val idxLabel = book.seriesIndex?.let { idx ->
                            if (idx % 1f == 0f) " · #${idx.toInt()}" else " · #$idx"
                        }.orEmpty()
                        Text(
                            text = "${book.seriesName}$idxLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(3.dp))
                    }
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = book.authorNormalized,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))

                    val pct = (book.progressPercent * 100f).roundToInt().coerceIn(0, 100)
                    val chapterHint = buildChapterTimeMeta(book)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = chapterHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.height(5.dp))
                    LinearProgressIndicator(
                        progress = { book.progressPercent.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Spacer(Modifier.height(14.dp))
                    Button(
                        onClick = onContinue,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (pct > 0) "Continue" else "Start Reading")
                    }
                }
            }
        }
    }
}

private fun buildChapterTimeMeta(book: BookEntity): String {
    val parts = mutableListOf<String>()
    if (book.totalChapters > 0) {
        parts += "Ch. ${book.currentChapterIndex + 1} of ${book.totalChapters}"
    }
    if (book.fileSize > 0L) {
        val estTotalMinutes = ((book.fileSize / 1600f) * (1f - book.progressPercent.coerceIn(0f, 0.98f)))
            .roundToInt()
            .coerceAtLeast(1)
        val timeLabel = when {
            estTotalMinutes >= 60 -> "~${estTotalMinutes / 60}h ${estTotalMinutes % 60}m left"
            else -> "~${estTotalMinutes}m left"
        }
        parts += timeLabel
    }
    return parts.ifEmpty { listOf("Progress") }.joinToString(" · ")
}

@Composable
private fun FlashcardsCalloutCard(
    dueCount: Int,
    totalCount: Int,
    onOpen: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.School,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (dueCount > 0) "Review ${pluralWords(dueCount)}" else "All caught up",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Text(
                    text = "${pluralWords(totalCount)} saved in vocabulary",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.78f)
                )
            }
        }
    }
}

@Composable
private fun RecentBookRailItem(
    book: BookEntity,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(108.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        BookCoverArt(
            title = book.title,
            author = book.authorNormalized,
            coverPath = book.coverPath,
            colorSeed = book.coverColorSeed,
            formatBadge = book.format,
            languageBadge = book.language,
            isAiTranslated = book.isAiTranslated,
            seriesIndexBadge = book.seriesIndex,
            progressPercent = book.progressPercent,
            modifier = Modifier.fillMaxWidth(),
            compactText = true
        )
        Spacer(Modifier.height(7.dp))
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
private fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (actionLabel != null && onAction != null) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
