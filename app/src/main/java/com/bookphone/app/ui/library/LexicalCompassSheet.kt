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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.lexical.BookCompassScore
import com.bookphone.app.data.lexical.LexicalBucket
import com.bookphone.app.data.lexical.VocabLevelPreset
import com.bookphone.app.ui.theme.BookCoverArt
import com.bookphone.app.ui.theme.LiterataFontFamily
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LexicalCompassSheet(
    viewModel: LibraryViewModel,
    onOpenBookDetail: (Long) -> Unit,
    onOpenReader: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val allBooks by viewModel.allBooks.collectAsStateWithLifecycle()
    val vocabModel by viewModel.personalVocabModel.collectAsStateWithLifecycle()
    val scores by viewModel.compassScores.collectAsStateWithLifecycle()
    val scanProg by viewModel.compassScanProgress.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val englishBooks = remember(allBooks) {
        allBooks.filter { it.language.equals("en", ignoreCase = true) }
    }
    val profiledCount = remember(englishBooks, scores) {
        englishBooks.count { scores.containsKey(it.id) }
    }

    // Automatically analyze unprofiled English books when opening Compass!
    LaunchedEffect(englishBooks.size, profiledCount) {
        if (englishBooks.isNotEmpty() && profiledCount < englishBooks.size && !scanProg.isScanning) {
            viewModel.startCompassLibraryScan(forceRescan = false)
        }
    }

    var selectedBucket by remember { mutableStateOf(LexicalBucket.SWEET_SPOT) }

    val scoredByBucket = remember(englishBooks, scores) {
        val grouped = LexicalBucket.entries.associateWith { mutableListOf<Pair<BookEntity, BookCompassScore>>() }
        for (book in englishBooks) {
            val sc = scores[book.id] ?: continue
            grouped[sc.bucket]?.add(book to sc)
        }
        grouped.mapValues { (bucket, list) ->
            when (bucket) {
                LexicalBucket.SWEET_SPOT -> list.sortedBy { it.second.sweetSpotDistance }
                LexicalBucket.COMFORT -> list.sortedByDescending { it.second.knownCoveragePercent }
                LexicalBucket.STRETCH -> list.sortedByDescending { it.second.knownCoveragePercent }
                LexicalBucket.DEEP_END -> list.sortedByDescending { it.second.knownCoveragePercent }
            }
        }
    }

    // Auto-select first non-empty bucket if Sweet Spot currently empty
    LaunchedEffect(scoredByBucket) {
        if (scoredByBucket[selectedBucket].isNullOrEmpty()) {
            val nonEmpty = LexicalBucket.entries.firstOrNull { !scoredByBucket[it].isNullOrEmpty() }
            if (nonEmpty != null) selectedBucket = nonEmpty
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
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
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Explore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Personal i+1 Vocabulary Compass",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Matches your entire English shelf to your exact known words",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Personal Vocabulary Profile + Instant Level Calibration Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Estimated Known Vocabulary",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "~${String.format(Locale.US, "%,d", vocabModel.effectiveVocabSize)} words · ${vocabModel.estimatedCefrLabel}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.75f)
                        ) {
                            Text(
                                text = "${vocabModel.masteredLemmas.size} mastered · ${vocabModel.learningOrLookedUpLemmas.size} learning",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = "Calibrate baseline level (re-scores all books instantly):",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val activePreset = VocabLevelPreset.closestFor(vocabModel.baselineVocabSize)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VocabLevelPreset.entries.forEach { preset ->
                            val selected = activePreset == preset
                            val shortCount = preset.label.substringAfter("· ").ifBlank { "${preset.wordCount / 1000}k" }
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { viewModel.setEstimatedVocabSize(preset.wordCount) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.25.dp else 0.75.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 7.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = preset.cefr,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = shortCount,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Scan progress / manual rescan strip
            if (scanProg.isScanning) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Profiling English shelf (${scanProg.processed}/${scanProg.total}): ${scanProg.currentTitle}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        LinearProgressIndicator(
                            progress = {
                                if (scanProg.total <= 0) 0f
                                else (scanProg.processed.toFloat() / scanProg.total.toFloat()).coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$profiledCount of ${englishBooks.size} English books profiled",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = { viewModel.startCompassLibraryScan(forceRescan = true) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Re-scan all", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // 4 Bucket Tabs
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(LexicalBucket.entries) { bucket ->
                    val count = scoredByBucket[bucket]?.size ?: 0
                    FilterChip(
                        selected = selectedBucket == bucket,
                        onClick = { selectedBucket = bucket },
                        label = { Text("${bucket.label} ($count)", style = MaterialTheme.typography.labelSmall) },
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            Text(
                text = selectedBucket.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            val bucketList = scoredByBucket[selectedBucket].orEmpty()
            if (bucketList.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Text(
                        text = if (englishBooks.isEmpty()) {
                            "No English books in your library yet. Translate a Russian book to English or add English EPUB/FB2 files."
                        } else {
                            "No books fall into \"${selectedBucket.label}\" at your current ${vocabModel.estimatedCefrLabel} baseline. Try another shelf above or adjust your level."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                bucketList.take(25).forEach { (book, score) ->
                    CompassBookRow(
                        book = book,
                        score = score,
                        onOpenDetail = {
                            onDismiss()
                            onOpenBookDetail(book.id)
                        },
                        onRead = {
                            onDismiss()
                            onOpenReader(book.id)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CompassBookRow(
    book: BookEntity,
    score: BookCompassScore,
    onOpenDetail: () -> Unit,
    onRead: () -> Unit
) {
    val badgeColor = bucketAccentColor(score.bucket)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onOpenDetail),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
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
                modifier = Modifier.width(52.dp),
                cornerRadius = 6.dp,
                elevation = 2.dp,
                compactText = true
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = LiterataFontFamily),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = book.authorNormalized,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badgeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "${score.knownCoveragePercent.roundToInt()}% known",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "${score.cefrBand} · ~${score.newWordsPerPage.roundToInt()} new/p",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (score.topNewWords.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "New: ${score.topNewWords.take(4).joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            TextButton(
                onClick = onRead,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Read", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookDetailCompassCard(
    score: BookCompassScore?,
    isEnglishBook: Boolean,
    vocabCefr: String,
    onAnalyzeNow: () -> Unit
) {
    if (!isEnglishBook) return
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        if (score == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Explore, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Check your personal i+1 vocabulary match",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onAnalyzeNow,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text("Analyze", style = MaterialTheme.typography.labelMedium)
                }
            }
        } else {
            val badgeColor = bucketAccentColor(score.bucket)
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Explore, contentDescription = null, tint = badgeColor, modifier = Modifier.size(18.dp))
                        Text(
                            text = "i+1 Vocabulary Match",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = badgeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "${score.knownCoveragePercent.roundToInt()}% · ${score.bucket.label}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { (score.knownCoveragePercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = badgeColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                )

                Text(
                    text = "Book level ${score.cefrBand} vs your $vocabCefr profile · ~${score.newWordsPerPage.roundToInt()} new words/page",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (score.topNewWords.isNotEmpty()) {
                    Text(
                        text = "Key new words you'll meet:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        score.topNewWords.take(7).forEach { w ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Text(
                                    text = w,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

fun bucketAccentColor(bucket: LexicalBucket): Color = when (bucket) {
    LexicalBucket.SWEET_SPOT -> Color(0xFF3E8E63) // rich literary sage green
    LexicalBucket.COMFORT -> Color(0xFF4A7C9B)    // calm slate blue
    LexicalBucket.STRETCH -> Color(0xFFC27A34)    // warm amber
    LexicalBucket.DEEP_END -> Color(0xFFB8544B)   // terracotta crimson
}
