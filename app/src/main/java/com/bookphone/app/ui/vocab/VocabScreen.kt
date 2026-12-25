package com.bookphone.app.ui.vocab

import android.content.Intent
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FormatClear
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.data.db.VocabCardEntity
import com.bookphone.app.data.db.WordLookupEntity
import com.bookphone.app.data.translate.GrammarBreakdown
import com.bookphone.app.data.translate.OfflineDictionary
import com.bookphone.app.data.translate.WordLookupTier
import com.bookphone.app.ui.reader.GrammarAnalysisSheet
import com.bookphone.app.ui.theme.EmptyPlaceholder
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.pluralWords
import kotlinx.coroutines.launch

@Composable
fun VocabScreen(
    viewModel: VocabViewModel,
    onStartReview: () -> Unit
) {
    val allCards by viewModel.allCards.collectAsStateWithLifecycle()
    val filteredCards by viewModel.filteredCards.collectAsStateWithLifecycle()
    val underlinedLookups by viewModel.underlinedLookups.collectAsStateWithLifecycle()
    val cachedContextByWord by viewModel.cachedContextByWord.collectAsStateWithLifecycle()
    val savedGrammars by viewModel.savedGrammarAnalyses.collectAsStateWithLifecycle()
    val dueCount by viewModel.dueCount.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedBook by viewModel.selectedBookFilter.collectAsStateWithLifecycle()
    val dailyStats by viewModel.dailyStats.collectAsStateWithLifecycle()

    var sectionTab by remember { mutableIntStateOf(0) } // 0 = Vocabulary, 1 = Underlined, 2 = Grammar
    var openedGrammar by remember { mutableStateOf<GrammarBreakdown?>(null) }
    var showClearUnderlinedDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val learnedCount = remember(allCards) { allCards.count { it.repetitions >= 2 || it.intervalDays >= 6 } }
    val bookTitlesWithCounts = remember(allCards) {
        allCards
            .filter { it.bookTitle.isNotBlank() }
            .groupBy { it.bookTitle }
            .map { (title, list) -> title to list.size }
            .sortedByDescending { it.second }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Cards & Grammar",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "${pluralWords(allCards.size)} · ${underlinedLookups.size} underlined · $dueCount due",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Sub-tabs: Vocabulary | Underlined Taps | Grammar X-Ray Cache
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = sectionTab == 0,
                    onClick = { sectionTab = 0 },
                    label = { Text("Words (${allCards.size})", maxLines = 1, softWrap = false) },
                    shape = RoundedCornerShape(10.dp)
                )
            }
            item {
                FilterChip(
                    selected = sectionTab == 1,
                    onClick = { sectionTab = 1 },
                    label = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Rounded.FormatUnderlined, contentDescription = null, modifier = Modifier.size(15.dp))
                            Text("Underlined (${underlinedLookups.size})", maxLines = 1, softWrap = false)
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                )
            }
            item {
                FilterChip(
                    selected = sectionTab == 2,
                    onClick = { sectionTab = 2 },
                    label = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Rounded.Psychology, contentDescription = null, modifier = Modifier.size(15.dp))
                            Text("Grammar (${savedGrammars.size})", maxLines = 1, softWrap = false)
                        }
                    },
                    shape = RoundedCornerShape(10.dp)
                )
            }
        }

        if (sectionTab == 1) {
            var sortByTier by remember { mutableStateOf(false) }
            val displayedUnderlined = remember(underlinedLookups, sortByTier) {
                if (sortByTier) {
                    underlinedLookups.sortedWith(
                        compareByDescending<WordLookupEntity> { it.lookupCount }
                            .thenByDescending { it.lastSeenAt }
                    )
                } else {
                    underlinedLookups
                }
            }
            if (underlinedLookups.isEmpty()) {
                EmptyPlaceholder(
                    title = "No underlined words",
                    subtitle = "Words you tap while reading appear here with their lookup tier so you can review or clear accidental underlines."
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = !sortByTier,
                        onClick = { sortByTier = false },
                        label = { Text("Recent", maxLines = 1, softWrap = false) },
                        shape = RoundedCornerShape(9.dp)
                    )
                    FilterChip(
                        selected = sortByTier,
                        onClick = { sortByTier = true },
                        label = { Text("Highest Tier", maxLines = 1, softWrap = false) },
                        shape = RoundedCornerShape(9.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { showClearUnderlinedDialog = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Rounded.FormatClear, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Clear all")
                    }
                }
                val underlinedListState = rememberLazyListState()
                LaunchedEffect(sortByTier) {
                    underlinedListState.scrollToItem(0)
                }
                LazyColumn(
                    state = underlinedListState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(displayedUnderlined, key = { it.lemma }) { item ->
                        val cachedCtx = cachedContextByWord[item.displayWord.trim().lowercase()]
                            ?: cachedContextByWord[item.lemma.trim().lowercase()].orEmpty()
                        UnderlinedWordRow(
                            item = item,
                            cachedContext = cachedCtx,
                            onSpeak = { viewModel.ttsSpeaker.speakAuto(item.displayWord.ifBlank { item.lemma }) },
                            onUnmark = { viewModel.deleteUnderlinedLookup(item) }
                        )
                    }
                }
            }

            if (showClearUnderlinedDialog) {
                AlertDialog(
                    onDismissRequest = { showClearUnderlinedDialog = false },
                    title = { Text("Clear underlined words?") },
                    text = {
                        Text(
                            "Remove underlines from all ${underlinedLookups.size} tapped words? Your saved flashcards will stay untouched."
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showClearUnderlinedDialog = false
                                viewModel.clearAllUnderlinedLookups()
                            }
                        ) {
                            Text("Clear all")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showClearUnderlinedDialog = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }
            return
        }

        if (sectionTab == 2) {
            if (savedGrammars.isEmpty()) {
                EmptyPlaceholder(
                    title = "No saved breakdowns yet",
                    subtitle = "Tap any word inside a tricky English sentence while reading and choose \"Grammar\". Every breakdown is cached here for instant offline review."
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(savedGrammars, key = { it.sentenceHash }) { item ->
                        SavedGrammarRow(
                            item = item,
                            onClick = { openedGrammar = item },
                            onDelete = { viewModel.deleteGrammarAnalysis(item.sentenceHash) }
                        )
                    }
                }
            }

            openedGrammar?.let { g ->
                GrammarAnalysisSheet(
                    sentence = g.sentence,
                    breakdown = g,
                    isLoading = false,
                    errorMessage = null,
                    onSpeakSentence = { viewModel.ttsSpeaker.speakEnglish(it) },
                    onRefresh = {},
                    onDismiss = { openedGrammar = null }
                )
            }
            return
        }

        if (allCards.isEmpty()) {
            EmptyPlaceholder(
                title = "Your vocabulary is empty",
                subtitle = "Tap any English word while reading and choose \"Save to Cards\". Each card keeps its quote and context from the book."
            )
            return
        }

        // Compact Learning Progress Summary Card (Due / Learned / Streak)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp, horizontal = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                LearningStatMetric(
                    value = dueCount.toString(),
                    label = "Due Today",
                    accent = dueCount > 0,
                    modifier = Modifier.weight(1f)
                )
                LearningStatMetric(
                    value = learnedCount.toString(),
                    label = "Learned",
                    accent = false,
                    modifier = Modifier.weight(1f)
                )
                LearningStatMetric(
                    value = if (dailyStats.streakDays > 0) "${dailyStats.streakDays}d" else "0d",
                    label = "Streak",
                    accent = dailyStats.streakDays > 0,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Action buttons: SM-2 review + Anki export
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val reviewLabel = when {
                selectedBook != null -> "Study Book (${filteredCards.size})"
                dueCount > 0 -> "Review ($dueCount)"
                else -> "Practice"
            }
            Button(
                onClick = onStartReview,
                modifier = Modifier.weight(1.25f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(reviewLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        val uri = viewModel.exportAnkiFile() ?: return@launch
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/tab-separated-values"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "BookPhone Anki Deck")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, "Export to Anki"))
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Anki (.tsv)")
            }
        }

        // Compact search bar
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
                            text = "Search words and translations...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = viewModel::updateSearch,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { viewModel.updateSearch("") }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        // Filter cards by source book (also focuses SM-2 review on that book!)
        if (bookTitlesWithCounts.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedBook == null,
                        onClick = { viewModel.selectBookFilter(null) },
                        label = { Text("All Books") },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
                items(bookTitlesWithCounts) { (title, count) ->
                    FilterChip(
                        selected = selectedBook == title,
                        onClick = { viewModel.selectBookFilter(title) },
                        label = { Text("$title ($count)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filteredCards, key = { it.id }) { card ->
                VocabCardRow(
                    card = card,
                    onSpeak = { viewModel.ttsSpeaker.speakEnglish(card.displayWord) },
                    onDelete = { viewModel.deleteCard(card.id) }
                )
            }
        }
    }
}

@Composable
private fun LearningStatMetric(
    value: String,
    label: String,
    accent: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = LiterataFontFamily,
                fontWeight = FontWeight.SemiBold
            ),
            color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun VocabCardRow(
    card: VocabCardEntity,
    onSpeak: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = card.displayWord,
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = LiterataFontFamily)
                        )
                        if (card.partOfSpeech.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = OfflineDictionary.normalizePosTag(card.partOfSpeech),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                    if (card.ipa.isNotBlank()) {
                        Text(
                            text = card.ipa,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onSpeak, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Speak",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete card",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            if (card.contextualTranslation.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(11.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = card.contextualTranslation,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        if (card.contextualNuance.isNotBlank()) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = card.contextualNuance,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (card.translation.isNotBlank() &&
                    !card.translation.equals(card.contextualTranslation, ignoreCase = true)
                ) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = "Dict: ${card.translation}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = card.translation,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (card.contextSentence.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "\"${card.contextSentence}\"",
                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (card.sentenceTranslation.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = card.sentenceTranslation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (card.bookTitle.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = card.bookTitle,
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
private fun SavedGrammarRow(
    item: GrammarBreakdown,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (item.tenseName.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = item.tenseName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete breakdown",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = item.sentence,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LiterataFontFamily),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (item.naturalTranslation.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.naturalTranslation,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (item.bookTitle.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.bookTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun UnderlinedWordRow(
    item: WordLookupEntity,
    cachedContext: String = "",
    onSpeak: () -> Unit,
    onUnmark: () -> Unit
) {
    val label = item.displayWord.ifBlank { item.lemma }
    val showLemma = item.lemma.isNotBlank() && !item.lemma.equals(label, ignoreCase = true)
    val isDark = isSystemInDarkTheme()
    val tier = WordLookupTier.fromLookupCount(item.lookupCount)
    val tierColor = tier.accentColor(isDark)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = LiterataFontFamily),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (showLemma) {
                        Text(
                            text = "-> ${item.lemma}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = tierColor.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = "${tier.label} · ${item.lookupCount}x",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = tierColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
                if (cachedContext.isNotBlank()) {
                    Text(
                        text = "In context: $cachedContext",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(onClick = onSpeak, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Speak",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }
            IconButton(onClick = onUnmark, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.FormatClear,
                    contentDescription = "Remove underline",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}
