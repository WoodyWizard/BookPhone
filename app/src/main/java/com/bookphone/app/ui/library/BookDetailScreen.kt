package com.bookphone.app.ui.library

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.bookphone.app.data.booktranslate.BookTransformMode
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.prefs.AiProviderPreset
import com.bookphone.app.data.prefs.AiTranslatorConfig
import com.bookphone.app.data.prefs.BookTranslationStyle
import com.bookphone.app.ui.theme.BookCoverArt
import com.bookphone.app.ui.theme.editorialPaletteForSeed
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BookDetailScreen(
    bookId: Long,
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onOpenReader: (Long) -> Unit,
    onOpenAuthor: (String) -> Unit,
    onOpenSeries: (String) -> Unit,
    onOpenBookDetail: (Long) -> Unit,
    onOpenSettings: () -> Unit
) {
    val bookFlow = remember(bookId) { viewModel.observeBook(bookId) }
    val book by bookFlow.collectAsStateWithLifecycle(initialValue = null)

    val existingTransFlow = remember(bookId) { viewModel.observeTranslationForBook(bookId) }
    val existingTranslation by existingTransFlow.collectAsStateWithLifecycle(initialValue = null)

    val allJobs by viewModel.translationJobs.collectAsStateWithLifecycle()
    val activeJob = allJobs[bookId]
    val allAnalysisJobs by viewModel.bookAnalysisJobs.collectAsStateWithLifecycle()
    val activeAnalysisJob = allAnalysisJobs[bookId]
    val analyzedChaptersFlow = remember(bookId) { viewModel.observeBookAnalysisChapterCount(bookId) }
    val analyzedChaptersCount by analyzedChaptersFlow.collectAsStateWithLifecycle(initialValue = 0)
    val collections by viewModel.collections.collectAsStateWithLifecycle()
    val collectionItemsByCollection by viewModel.collectionItemsByCollection.collectAsStateWithLifecycle()
    val memberCollectionIds = remember(collectionItemsByCollection, bookId) {
        collectionItemsByCollection
            .filterValues { items -> items.any { it.bookId == bookId } }
            .keys
    }
    val aiConfig by viewModel.aiConfig.collectAsStateWithLifecycle()
    val enrichingIds by viewModel.enrichingBookIds.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.statusBannerMessage.collectAsStateWithLifecycle()
    val compassScores by viewModel.compassScores.collectAsStateWithLifecycle()
    val vocabModel by viewModel.personalVocabModel.collectAsStateWithLifecycle()
    val bookCompassScore = compassScores[bookId]

    LaunchedEffect(book?.id) {
        book?.let { viewModel.ensureBookProfiled(it) }
    }

    val editionsFlow = remember(book?.id, book?.workGroupId) {
        book?.let { viewModel.observeEditionsForBook(it) }
    }
    val editions by (editionsFlow ?: remember { kotlinx.coroutines.flow.flowOf(emptyList()) })
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var showEditDialog by remember { mutableStateOf(false) }
    var showTranslateSheet by remember { mutableStateOf(false) }
    var showAddToCollectionSheet by remember { mutableStateOf(false) }
    var expandSynopsis by remember { mutableStateOf(false) }

    val currentBook = book
    val bgColor = MaterialTheme.colorScheme.background

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        if (currentBook != null) {
            val coverPalette = editorialPaletteForSeed(currentBook.coverColorSeed)
            val coverFile = remember(currentBook.coverPath) {
                currentBook.coverPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Apple Books-style atmospheric cover header with soft ambient blur wash
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(330.dp)
                    ) {
                        if (coverFile != null) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(coverFile)
                                    .build(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .blur(26.dp)
                                    .alpha(0.32f)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                coverPalette.bgTop.copy(alpha = 0.28f),
                                                coverPalette.bgBottom.copy(alpha = 0.08f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                            )
                        }
                        // Smooth fade into screen background
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.0f to bgColor.copy(alpha = 0.12f),
                                        0.62f to bgColor.copy(alpha = 0.62f),
                                        1.0f to bgColor
                                    )
                                )
                        )
                    }

                    // Elevated cover art centered inside the atmospheric header
                    Box(
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(top = 56.dp, bottom = 10.dp)
                    ) {
                        BookCoverArt(
                            title = currentBook.title,
                            author = currentBook.authorNormalized,
                            coverPath = currentBook.coverPath,
                            colorSeed = currentBook.coverColorSeed,
                            formatBadge = currentBook.format,
                            languageBadge = currentBook.language,
                            isAiTranslated = currentBook.isAiTranslated,
                            seriesIndexBadge = currentBook.seriesIndex,
                            progressPercent = currentBook.progressPercent,
                            modifier = Modifier.width(174.dp),
                            cornerRadius = 13.dp,
                            elevation = 16.dp
                        )
                    }
                }

                // Body content
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = currentBook.title,
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text = currentBook.authorNormalized,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onOpenAuthor(currentBook.authorNormalized) }
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )

                    if (!currentBook.seriesName.isNullOrBlank()) {
                        val idxText = currentBook.seriesIndex?.let {
                            if (it % 1f == 0f) " · Book ${it.toInt()}" else " · Book $it"
                        }.orEmpty()
                        Spacer(Modifier.height(6.dp))
                        AssistChip(
                            onClick = { onOpenSeries(currentBook.seriesName) },
                            label = { Text("${currentBook.seriesName}$idxText") },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MetaPill(currentBook.format.replace('_', '.'))
                        if (currentBook.isAiTranslated) {
                            MetaPill(
                                when (currentBook.transformMode) {
                                    "SIMPLIFY_EN_B1" -> "Adapted B1"
                                    "SIMPLIFY_EN_B2" -> "Adapted B2"
                                    else -> "AI EN"
                                }
                            )
                        } else if (currentBook.language != "unknown") {
                            MetaPill(currentBook.language.uppercase())
                        }
                        if (currentBook.publicationYear != null) {
                            MetaPill(currentBook.publicationYear.toString())
                        }
                        if (currentBook.fileSize > 0L) {
                            MetaPill(formatFileSize(currentBook.fileSize))
                            MetaPill(estimateReadingTimeLabel(currentBook.fileSize))
                        }
                        currentBook.genres.split(',')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .take(3)
                            .forEach { genre ->
                                MetaPill(genre)
                            }
                    }

                    // Edition Switcher when multiple formats / languages exist for this work
                    if (editions.size > 1) {
                        Spacer(Modifier.height(12.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            items(editions, key = { "ed_${it.id}" }) { ed ->
                                val isCurrent = ed.id == currentBook.id
                                val edLabel = buildString {
                                    append(ed.format.replace('_', '.'))
                                    if (ed.isAiTranslated) {
                                        append(
                                            when (ed.transformMode) {
                                                "SIMPLIFY_EN_B1" -> " · B1"
                                                "SIMPLIFY_EN_B2" -> " · B2"
                                                else -> " · AI EN"
                                            }
                                        )
                                    } else if (ed.language != "unknown") {
                                        append(" · ${ed.language.uppercase()}")
                                    }
                                }
                                FilterChip(
                                    selected = isCurrent,
                                    onClick = { if (!isCurrent) onOpenBookDetail(ed.id) },
                                    label = { Text(edLabel, style = MaterialTheme.typography.labelSmall) },
                                    shape = RoundedCornerShape(10.dp)
                                )
                            }
                        }
                    }

                    // Online Metadata & Cover Enrichment trigger
                    val isEnriching = currentBook.id in enrichingIds
                    if (currentBook.coverPath.isNullOrBlank() || currentBook.annotation.length < 40 || currentBook.genres.isBlank()) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            onClick = { viewModel.enrichBookMetadataOnline(currentBook) },
                            enabled = !isEnriching
                        ) {
                            if (isEnriching) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isEnriching) "Searching OpenLibrary & FantLab..." else "Enrich Cover & Synopsis Online",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    if (!bannerMessage.isNullOrBlank()) {
                        Text(
                            text = bannerMessage!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    if (currentBook.isAiTranslated && !currentBook.translatedByModel.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Translated with ${currentBook.translatedByModel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    Spacer(Modifier.height(20.dp))

                    if (currentBook.progressPercent > 0.01f) {
                        val pct = (currentBook.progressPercent * 100f).roundToInt()
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Reading progress",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            LinearProgressIndicator(
                                progress = { currentBook.progressPercent.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                    }

                    Button(
                        onClick = { onOpenReader(currentBook.id) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 15.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (currentBook.progressPercent > 0.01f) "Continue Reading" else "Read",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // AI Full-Book Translation section
                    when {
                        activeJob != null -> {
                            BookTranslationJobCard(
                                job = activeJob,
                                onOpenTranslatedBook = { id -> onOpenReader(id) },
                                onCancel = { viewModel.cancelBookTranslation(currentBook.id) },
                                onDismiss = { viewModel.dismissBookTranslationJob(currentBook.id) }
                            )
                        }

                        currentBook.isAiTranslated && currentBook.sourceBookId != null -> {
                            OutlinedButton(
                                onClick = { onOpenBookDetail(currentBook.sourceBookId) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 12.dp)
                            ) {
                                Text("Open Original Book")
                            }
                        }

                        else -> {
                            if (existingTranslation != null) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onOpenBookDetail(existingTranslation!!.id) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "English AI edition available",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                            Text(
                                                text = existingTranslation!!.title,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }

                            val isEnglishSource = currentBook.language.equals("en", ignoreCase = true)
                            OutlinedButton(
                                onClick = { showTranslateSheet = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 13.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        isEnglishSource && existingTranslation != null -> "Re-adapt to B1 / B2 English (AI)"
                                        isEnglishSource -> "Adapt to Clear B1 / B2 English (AI)"
                                        existingTranslation != null -> "Re-translate to English (AI)"
                                        else -> "Translate to English (AI)"
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Full-Book AI Analysis (Characters, Relationship Graph & Zero-Spoiler Timeline) + Add to Collection
                    if (activeAnalysisJob != null && activeAnalysisJob.isActive) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Analyzing book: Ch. ${activeAnalysisJob.currentChapter}/${activeAnalysisJob.totalChapters.coerceAtLeast(1)} (${activeAnalysisJob.charactersFound} cast)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { viewModel.cancelFullBookAnalysis(currentBook.id) },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Cancel", modifier = Modifier.size(16.dp))
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { activeAnalysisJob.progress.coerceIn(0.02f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                                )
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.startFullBookAnalysis(currentBook, forceRebuild = false) },
                                modifier = Modifier.weight(1.1f),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 12.dp, horizontal = 10.dp)
                            ) {
                                Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (analyzedChaptersCount > 0) "Analyzed ($analyzedChaptersCount ch.)" else "Analyze Book",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { showAddToCollectionSheet = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 12.dp, horizontal = 10.dp)
                            ) {
                                Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (memberCollectionIds.isNotEmpty()) "Lists (${memberCollectionIds.size})" else "Add to List",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Reading status selector
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        val statuses = listOf(
                            ReadingStatus.UNREAD to "Unread",
                            ReadingStatus.READING to "Reading",
                            ReadingStatus.WANT_TO_READ to "Up Next",
                            ReadingStatus.FINISHED to "Finished"
                        )
                        statuses.forEach { (st, label) ->
                            FilterChip(
                                selected = currentBook.readingStatus == st,
                                onClick = { viewModel.updateBookStatus(currentBook.id, st) },
                                label = { Text(label) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Personal 1-5 star rating + optional impression note for AI recommendations
                    BookRatingCard(
                        rating = currentBook.userRating,
                        reviewNote = currentBook.userReviewNote,
                        onRatingChanged = { newRating ->
                            viewModel.rateLibraryBook(currentBook.id, newRating)
                        },
                        onSaveNote = { newNote ->
                            viewModel.rateLibraryBook(currentBook.id, currentBook.userRating, newNote)
                        }
                    )

                    if (currentBook.language.equals("en", ignoreCase = true)) {
                        Spacer(Modifier.height(14.dp))
                        BookDetailCompassCard(
                            score = bookCompassScore,
                            isEnglishBook = true,
                            vocabCefr = vocabModel.estimatedCefrLabel,
                            onAnalyzeNow = { viewModel.ensureBookProfiled(currentBook) }
                        )
                    }

                    if (currentBook.annotation.isNotBlank()) {
                        Spacer(Modifier.height(20.dp))
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateContentSize(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "About this book",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = currentBook.annotation,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = if (expandSynopsis) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (currentBook.annotation.length > 220) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = if (expandSynopsis) "Show less" else "Show more",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { expandSynopsis = !expandSynopsis }
                                            .padding(vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(32.dp))
                }
            }
        }

        // Translucent floating top action bar (Back + Edit)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                tonalElevation = 2.dp
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                }
            }
            if (currentBook != null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                    tonalElevation = 2.dp
                ) {
                    IconButton(onClick = { showEditDialog = true }, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit metadata", modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }

    if (showEditDialog && currentBook != null) {
        EditMetadataDialog(
            book = currentBook,
            onDismiss = { showEditDialog = false },
            onSave = { title, author, series, index, lang ->
                viewModel.updateBookMetadata(currentBook.id, title, author, series, index, lang)
                showEditDialog = false
            }
        )
    }

    if (showAddToCollectionSheet && currentBook != null) {
        AddBookToCollectionSheet(
            book = currentBook,
            collections = collections,
            memberCollectionIds = memberCollectionIds,
            onToggleMembership = { colId, isMember ->
                viewModel.toggleBookInCollection(colId, currentBook.id, isMember)
            },
            onCreateNewCollection = { title, desc, accent, ordered ->
                viewModel.createManualCollection(title, desc, accent, ordered, initialBookId = currentBook.id)
            },
            onDismiss = { showAddToCollectionSheet = false }
        )
    }

    if (showTranslateSheet && currentBook != null) {
        StartBookTranslationSheet(
            book = currentBook,
            config = aiConfig,
            onSaveQuickConfig = { preset, baseUrl, key, model ->
                viewModel.aiConfigPreferences.update {
                    it.copy(preset = preset, baseUrl = baseUrl, apiKey = key, modelId = model)
                }
            },
            onOpenFullSettings = {
                showTranslateSheet = false
                onOpenSettings()
            },
            onStart = { style, mode, bilingualInline ->
                showTranslateSheet = false
                viewModel.startBookTranslation(currentBook, style, mode, bilingualInline)
            },
            onDismiss = { showTranslateSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartBookTranslationSheet(
    book: BookEntity,
    config: AiTranslatorConfig,
    onSaveQuickConfig: (AiProviderPreset, String, String, String) -> Unit,
    onOpenFullSettings: () -> Unit,
    onStart: (BookTranslationStyle, BookTransformMode, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val isEnglishSource = book.language.equals("en", ignoreCase = true)
    var selectedStyle by remember { mutableStateOf(config.style) }
    var selectedAdaptMode by remember { mutableStateOf(BookTransformMode.SIMPLIFY_EN_B2) }
    var bilingualInline by remember { mutableStateOf(true) }
    var preset by remember { mutableStateOf(config.preset) }
    var baseUrl by remember { mutableStateOf(config.baseUrl) }
    var apiKey by remember { mutableStateOf(config.apiKey) }
    var modelId by remember { mutableStateOf(config.modelId) }
    var showKey by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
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
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (isEnglishSource) "Adapt English Difficulty" else "Translate Book to English",
                    style = MaterialTheme.typography.titleLarge
                )
            }

            Text(
                text = if (isEnglishSource) {
                    "\"${book.title}\" will be rewritten chapter by chapter into clearer modern English while preserving every plot beat, plus offline 1-tap Peek Original alignment."
                } else {
                    "\"${book.title}\" will be translated chapter by chapter with a character glossary and offline Peek Original alignment, saved inside Translated and the same series."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (isEnglishSource) {
                Text(text = "Target Reading Level", style = MaterialTheme.typography.titleSmall)
                val adaptOptions = listOf(
                    Triple(
                        BookTransformMode.SIMPLIFY_EN_B2,
                        "Smooth Modern B2",
                        "Untangles archaic & C2 phrasing while preserving literary tone and nuance"
                    ),
                    Triple(
                        BookTransformMode.SIMPLIFY_EN_B1,
                        "Clear Accessible B1",
                        "Everyday vocabulary & crisp sentences for effortless flow without constant lookups"
                    )
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    adaptOptions.forEach { (modeOpt, label, sub) ->
                        val chosen = selectedAdaptMode == modeOpt
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedAdaptMode = modeOpt },
                            shape = RoundedCornerShape(12.dp),
                            color = if (chosen) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            } else {
                Text(text = "English Style & Level", style = MaterialTheme.typography.titleSmall)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BookTranslationStyle.entries.forEach { st ->
                        val chosen = selectedStyle == st
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedStyle = st },
                            shape = RoundedCornerShape(12.dp),
                            color = if (chosen) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                Text(
                                    text = st.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = st.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Bilingual EPUB export toggle
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Bilingual EPUB (EN + Original)",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            text = "Embeds original paragraphs for Press-to-Peek Curtain, parallel reading, and external readers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = bilingualInline,
                        onCheckedChange = { bilingualInline = it }
                    )
                }
            }

            if (config.isConfigured) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${config.preset.displayName} · ${config.modelId}",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = config.baseUrl,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(onClick = onOpenFullSettings) {
                            Text("Change")
                        }
                    }
                }
            } else {
                Text(text = "Quick API Key Setup", style = MaterialTheme.typography.titleSmall)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AiProviderPreset.entries) { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = {
                                preset = p
                                if (p != AiProviderPreset.CUSTOM) {
                                    baseUrl = p.defaultBaseUrl
                                    modelId = p.defaultModel
                                }
                            },
                            label = { Text(p.displayName) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key (${preset.displayName})") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle key visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = modelId,
                    onValueChange = { modelId = it },
                    label = { Text("Model ID (e.g., deepseek-v4.1-flash)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (preset == AiProviderPreset.CUSTOM) {
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("Base URL (OpenAI-compatible)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Button(
                onClick = {
                    if (!config.isConfigured) {
                        onSaveQuickConfig(preset, baseUrl, apiKey, modelId)
                    }
                    onStart(
                        selectedStyle,
                        if (isEnglishSource) selectedAdaptMode else BookTransformMode.RU_TO_EN,
                        bilingualInline
                    )
                },
                enabled = apiKey.isNotBlank() && modelId.isNotBlank() && baseUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isEnglishSource) "Start English Adaptation" else "Start Book Translation",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
    }
}

@Composable
private fun MetaPill(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun EditMetadataDialog(
    book: BookEntity,
    onDismiss: () -> Unit,
    onSave: (String, String, String?, Float?, String) -> Unit
) {
    var title by remember { mutableStateOf(book.title) }
    var author by remember { mutableStateOf(book.authorNormalized) }
    var series by remember { mutableStateOf(book.seriesName.orEmpty()) }
    var seriesIdx by remember {
        mutableStateOf(
            book.seriesIndex?.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }.orEmpty()
        )
    }
    var language by remember { mutableStateOf(book.language) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Book Details") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it },
                    label = { Text("Author") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = series,
                    onValueChange = { series = it },
                    label = { Text("Series") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = seriesIdx,
                        onValueChange = { seriesIdx = it },
                        label = { Text("Series #") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = language,
                        onValueChange = { language = it },
                        label = { Text("Language (en/ru)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    title,
                    author,
                    series.trim().ifBlank { null },
                    seriesIdx.trim().replace(',', '.').toFloatOrNull(),
                    language.trim().lowercase().ifBlank { "unknown" }
                )
            }) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format("%.1f MB", bytes / (1024f * 1024f))
    }
}

private fun estimateReadingTimeLabel(bytes: Long): String {
    val mins = (bytes / 1600f).roundToInt().coerceAtLeast(1)
    return if (mins >= 60) "~${mins / 60}h ${mins % 60}m" else "~${mins}m read"
}
