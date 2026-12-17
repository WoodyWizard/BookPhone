package com.bookphone.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.scanner.ScanProgress
import java.io.File
import kotlin.math.abs

data class EditorialCoverPalette(
    val bgTop: Color,
    val bgBottom: Color,
    val ink: Color,
    val accent: Color
)

private val editorialPalettes = listOf(
    EditorialCoverPalette(Color(0xFF2B3A42), Color(0xFF1D282E), Color(0xFFF4EFE6), Color(0xFFD69F6E)),
    EditorialCoverPalette(Color(0xFF5A332B), Color(0xFF3E211C), Color(0xFFF7EFE6), Color(0xFFE0B48C)),
    EditorialCoverPalette(Color(0xFF2D463B), Color(0xFF1E3129), Color(0xFFF2EFE8), Color(0xFFCBB987)),
    EditorialCoverPalette(Color(0xFF473C52), Color(0xFF302838), Color(0xFFF4F0F7), Color(0xFFD7B6C8)),
    EditorialCoverPalette(Color(0xFF7B573A), Color(0xFF583D27), Color(0xFFFAF4EB), Color(0xFFE8D1AD)),
    EditorialCoverPalette(Color(0xFF34475B), Color(0xFF22303F), Color(0xFFF2F5F8), Color(0xFFA9C3D9)),
    EditorialCoverPalette(Color(0xFF5C4B3B), Color(0xFF3E3227), Color(0xFFF7F2EA), Color(0xFFD9B891)),
    EditorialCoverPalette(Color(0xFF6B323A), Color(0xFF4A2026), Color(0xFFFAF0F1), Color(0xFFE2B59F)),
    EditorialCoverPalette(Color(0xFF3B4B3E), Color(0xFF27332A), Color(0xFFF3F5F0), Color(0xFFBFD1A5)),
    EditorialCoverPalette(Color(0xFF38383C), Color(0xFF222225), Color(0xFFF2F0EC), Color(0xFFD49770)),
    EditorialCoverPalette(Color(0xFF2F4F4F), Color(0xFF1E3636), Color(0xFFF0F5F4), Color(0xFFD8B884)),
    EditorialCoverPalette(Color(0xFF6A4E3D), Color(0xFF4B3529), Color(0xFFF9F3EC), Color(0xFFE4C59E))
)

fun editorialPaletteForSeed(colorSeed: Int): EditorialCoverPalette =
    editorialPalettes[abs(colorSeed) % editorialPalettes.size]

@Composable
fun BookCoverArt(
    title: String,
    author: String,
    coverPath: String?,
    colorSeed: Int,
    modifier: Modifier = Modifier,
    formatBadge: String? = null,
    languageBadge: String? = null,
    isAiTranslated: Boolean = false,
    showLanguageAlways: Boolean = false,
    seriesIndexBadge: Float? = null,
    progressPercent: Float = 0f,
    cornerRadius: Dp = 9.dp,
    elevation: Dp = 4.dp,
    compactText: Boolean = false
) {
    val context = LocalContext.current
    val coverFile = remember(coverPath) {
        coverPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
    }
    val shape = RoundedCornerShape(cornerRadius)

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(0.66f)
            .shadow(elevation = elevation, shape = shape, clip = false)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        val coverWidth = maxWidth
        if (coverFile != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(coverFile)
                    .crossfade(true)
                    .build(),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            TypographicCoverFallback(
                title = title,
                author = author,
                colorSeed = colorSeed,
                coverWidth = coverWidth,
                compactText = compactText
            )
        }

        // Delicate left book-spine sheen + subtle top rim light for tactile physical book feel
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(if (coverWidth < 68.dp) 5.dp else 8.dp)
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.28f),
                            Color.White.copy(alpha = 0.14f),
                            Color.Transparent
                        )
                    )
                )
        )

        // Sleek frosted-glass badges in top-right (suppress noisy badges on very tiny thumbnails)
        val tinyCover = coverWidth < 52.dp
        if (!tinyCover) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(if (coverWidth < 72.dp) 3.5.dp else 5.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (seriesIndexBadge != null) {
                    val idxText = if (seriesIndexBadge % 1f == 0f) "#${seriesIndexBadge.toInt()}" else "#$seriesIndexBadge"
                    CoverMiniPill(
                        text = idxText,
                        bg = Color(0xB8181614),
                        fg = Color(0xFFF6F1E9)
                    )
                }
                if (isAiTranslated) {
                    CoverMiniPill(
                        text = "AI EN",
                        bg = Color(0xD8275D49),
                        fg = Color(0xFFF5FBF8)
                    )
                } else if (languageBadge.equals("en", ignoreCase = true)) {
                    CoverMiniPill(
                        text = "EN",
                        bg = Color(0xD4A24E2E),
                        fg = Color(0xFFFFFBF7)
                    )
                } else if (showLanguageAlways && !languageBadge.isNullOrBlank() && languageBadge != "unknown") {
                    CoverMiniPill(
                        text = languageBadge.uppercase(),
                        bg = Color(0xB82C2926),
                        fg = Color(0xFFF6F1E9)
                    )
                } else if (!formatBadge.isNullOrBlank() && formatBadge == "PDF") {
                    CoverMiniPill(
                        text = "PDF",
                        bg = Color(0xB823303C),
                        fg = Color(0xFFF0F4F8)
                    )
                }
            }
        }

        // Thin reading progress bar along bottom edge of cover
        if (progressPercent > 0.01f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .background(Color.Black.copy(alpha = 0.35f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progressPercent.coerceIn(0f, 1f))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}

@Composable
private fun TypographicCoverFallback(
    title: String,
    author: String,
    colorSeed: Int,
    coverWidth: Dp,
    compactText: Boolean
) {
    val palette = editorialPaletteForSeed(colorSeed)
    val styleVariant = abs(colorSeed + title.length) % 3

    // For miniature thumbnails (<= 68dp), render an editorial monogram jacket so words never split mid-letter
    if (coverWidth <= 68.dp) {
        val monogram = remember(title) { buildCoverMonogram(title) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(palette.bgTop, palette.bgBottom)))
                .padding(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = 0.75.dp,
                        color = palette.accent.copy(alpha = 0.48f),
                        shape = RoundedCornerShape(3.dp)
                    )
                    .padding(4.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .height(1.5.dp)
                            .background(palette.accent)
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = monogram,
                        color = palette.ink,
                        fontFamily = LiterataFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = if (coverWidth < 52.dp) 13.sp else 16.sp,
                        letterSpacing = 0.5.sp,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .height(1.dp)
                            .background(palette.accent.copy(alpha = 0.6f))
                    )
                }
            }
        }
        return
    }

    val isMedium = compactText || coverWidth < 125.dp
    val titleFontSize = when {
        coverWidth < 96.dp -> 10.sp
        isMedium -> 11.5.sp
        else -> 15.sp
    }
    val titleLineHeight = when {
        coverWidth < 96.dp -> 13.sp
        isMedium -> 14.5.sp
        else -> 19.sp
    }
    val authorFontSize = if (isMedium) 8.5.sp else 10.5.sp

    when (styleVariant) {
        // Variant 0: Classic Framed Hardcover
        0 -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(palette.bgTop, palette.bgBottom)))
                .padding(if (isMedium) 7.dp else 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = 0.8.dp,
                        color = palette.accent.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(3.dp)
                    )
                    .padding(if (isMedium) 6.dp else 11.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = Modifier
                            .width(if (isMedium) 16.dp else 26.dp)
                            .height(1.8.dp)
                            .background(palette.accent)
                    )
                    Text(
                        text = title,
                        color = palette.ink,
                        fontFamily = LiterataFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = titleFontSize,
                        lineHeight = titleLineHeight,
                        maxLines = if (isMedium) 4 else 5,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = author,
                        color = palette.accent.copy(alpha = 0.92f),
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = authorFontSize,
                        lineHeight = authorFontSize * 1.3f,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Variant 1: Spine-Band Modern Edition
        1 -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(palette.bgTop, palette.bgBottom)))
        ) {
            // Subtle accent top band
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isMedium) 6.dp else 10.dp)
                    .background(palette.accent.copy(alpha = 0.78f))
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = if (isMedium) 10.dp else 16.dp,
                        end = if (isMedium) 8.dp else 14.dp,
                        top = if (isMedium) 18.dp else 28.dp,
                        bottom = if (isMedium) 10.dp else 16.dp
                    ),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = title,
                    color = palette.ink,
                    fontFamily = LiterataFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = titleFontSize,
                    lineHeight = titleLineHeight,
                    maxLines = if (isMedium) 4 else 5,
                    overflow = TextOverflow.Ellipsis
                )
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.38f)
                            .height(1.2.dp)
                            .background(palette.accent.copy(alpha = 0.7f))
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = author,
                        color = palette.ink.copy(alpha = 0.78f),
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = authorFontSize,
                        lineHeight = authorFontSize * 1.3f,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Variant 2: Swiss Editorial Centered Plaque
        else -> Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(palette.bgTop, palette.bgBottom)))
                .padding(if (isMedium) 9.dp else 14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = author.uppercase(),
                    color = palette.accent.copy(alpha = 0.9f),
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = (authorFontSize.value - 0.8f).coerceAtLeast(7.2f).sp,
                    letterSpacing = 0.7.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .width(if (isMedium) 20.dp else 32.dp)
                            .height(1.dp)
                            .background(palette.accent.copy(alpha = 0.55f))
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = title,
                        color = palette.ink,
                        fontFamily = LiterataFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = titleFontSize,
                        lineHeight = titleLineHeight,
                        maxLines = if (isMedium) 4 else 5,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .width(if (isMedium) 20.dp else 32.dp)
                            .height(1.dp)
                            .background(palette.accent.copy(alpha = 0.55f))
                    )
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}

private fun buildCoverMonogram(title: String): String {
    val words = title.trim()
        .split(Regex("[\\s\\-:]+"))
        .map { it.filter { ch -> ch.isLetterOrDigit() } }
        .filter { it.isNotEmpty() }
    if (words.isEmpty()) return "B"
    return if (words.size == 1) {
        words[0].take(2).uppercase()
    } else {
        "${words[0].first().uppercaseChar()}${words[1].first().uppercaseChar()}"
    }
}

@Composable
private fun CoverMiniPill(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(0.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(5.dp))
            .padding(horizontal = 4.5.dp, vertical = 1.5.dp)
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 10.5.sp,
            letterSpacing = 0.2.sp
        )
    }
}

@Composable
fun SeriesStackCard(
    seriesName: String,
    authorName: String,
    bookCount: Int,
    finishedCount: Int,
    sampleCoverPath: String?,
    sampleColorSeed: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    languagesTag: String? = null,
    overallProgress: Float = 0f,
    missingBadgeLabel: String? = null,
    nextBookLabel: String? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, end = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                val backPalette1 = editorialPaletteForSeed(sampleColorSeed + 3)
                val backPalette2 = editorialPaletteForSeed(sampleColorSeed + 7)

                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .offset(x = 12.dp, y = (-6).dp)
                        .aspectRatio(0.68f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(backPalette2.bgBottom.copy(alpha = 0.72f))
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .offset(x = 6.dp, y = (-3).dp)
                        .aspectRatio(0.68f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(backPalette1.bgTop.copy(alpha = 0.85f))
                )
                BookCoverArt(
                    title = seriesName,
                    author = authorName,
                    coverPath = sampleCoverPath,
                    colorSeed = sampleColorSeed,
                    modifier = Modifier.fillMaxWidth(0.84f),
                    compactText = true
                )
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = seriesName,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = LiterataFontFamily),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = authorName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = pluralBooks(bookCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!languagesTag.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        ) {
                            Text(
                                text = languagesTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    if (finishedCount > 0) {
                        Text(
                            text = "$finishedCount/$bookCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            val displayProgress = if (overallProgress > 0.005f) {
                overallProgress.coerceIn(0f, 1f)
            } else if (finishedCount > 0 && bookCount > 0) {
                (finishedCount.toFloat() / bookCount.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            if (displayProgress > 0.005f || !missingBadgeLabel.isNullOrBlank() || !nextBookLabel.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                if (displayProgress > 0.005f) {
                    LinearProgressIndicator(
                        progress = { displayProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Spacer(Modifier.height(5.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!missingBadgeLabel.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0x28D97706))
                                .border(0.6.dp, Color(0x88D97706), RoundedCornerShape(5.dp))
                                .padding(horizontal = 5.5.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                text = missingBadgeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 10.sp
                                ),
                                color = Color(0xFFD97706),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else if (!nextBookLabel.isNullOrBlank()) {
                        Text(
                            text = nextBookLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    if (displayProgress > 0.005f) {
                        Text(
                            text = "${(displayProgress * 100f).toInt()}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ScanProgressBanner(
    progress: ScanProgress,
    modifier: Modifier = Modifier
) {
    if (!progress.isScanning) return
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (progress.discoveredFiles > 0) {
                        "Indexing ${progress.processedFiles} of ${progress.discoveredFiles}"
                    } else {
                        progress.currentFileName.ifBlank { "Scanning for books..." }
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (progress.discoveredFiles > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = {
                        (progress.processedFiles.toFloat() / progress.discoveredFiles.coerceAtLeast(1))
                            .coerceIn(0f, 1f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.15f)
                )
            }
        }
    }
}

@Composable
fun StatusPill(status: String) {
    val (label, bg, fg) = when (status) {
        ReadingStatus.READING -> Triple(
            "Reading",
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        ReadingStatus.FINISHED -> Triple(
            "Finished",
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer
        )
        ReadingStatus.WANT_TO_READ -> Triple(
            "Up Next",
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        else -> Triple(
            "Unread",
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg
        )
    }
}

@Composable
fun EmptyPlaceholder(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.AutoStories,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(actionLabel)
            }
        }
    }
}

fun pluralBooks(count: Int): String = if (count == 1) "1 book" else "$count books"

fun pluralSeries(count: Int): String = "$count series"

fun pluralAuthors(count: Int): String = if (count == 1) "1 author" else "$count authors"

fun pluralWords(count: Int): String = if (count == 1) "1 word" else "$count words"

fun pluralCards(count: Int): String = if (count == 1) "1 card" else "$count cards"

fun pluralDays(count: Int): String = if (count == 1) "1 day" else "$count days"
