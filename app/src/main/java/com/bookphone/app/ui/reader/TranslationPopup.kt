package com.bookphone.app.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FormatClear
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.companion.CharacterSemanticPalette
import com.bookphone.app.data.db.LoreEntity
import com.bookphone.app.data.translate.ContextualWordMeaning
import com.bookphone.app.data.translate.MlKitModelState
import com.bookphone.app.data.translate.TranslationResult
import com.bookphone.app.data.translate.WordLookupTier
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.ReaderPalette

@Composable
fun TranslationPopupCard(
    result: TranslationResult,
    palette: ReaderPalette,
    isSavedToVocab: Boolean,
    lookupCount: Int,
    contextualMeaning: ContextualWordMeaning?,
    previousContextNotes: List<ContextualWordMeaning> = emptyList(),
    isContextualLoading: Boolean,
    contextualError: String?,
    matchedLore: LoreEntity? = null,
    originalParagraphText: String? = null,
    canExpandLeft: Boolean,
    canExpandRight: Boolean,
    mlKitModelState: MlKitModelState,
    onExpandLeft: () -> Unit,
    onExpandRight: () -> Unit,
    onSelectPhrasal: (String) -> Unit,
    onTranslateSentence: () -> Unit,
    onExplainInContext: () -> Unit,
    onRefreshInContext: () -> Unit = onExplainInContext,
    onAnalyzeGrammar: () -> Unit,
    onHighlightQuote: () -> Unit = {},
    onJumpToLoreMention: (chapterIndex: Int, charOffset: Int) -> Unit = { _, _ -> },
    onSaveCard: () -> Unit,
    onUnmarkWord: () -> Unit = {},
    onSpeak: (String) -> Unit,
    onDownloadModel: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var showOriginalPeek by remember(result.sourceText, originalParagraphText) { mutableStateOf(false) }
    var expandAllDefinitions by remember(result.sourceText) { mutableStateOf(false) }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .shadow(14.dp, RoundedCornerShape(20.dp))
            .pointerInput(Unit) { detectTapGestures { } },
        shape = RoundedCornerShape(20.dp),
        color = palette.cardBg,
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Top bar: Word + Lemma + IPA/Stress + Lookup count badge + TTS + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val primaryHeadword = if (result.isRussianSource && result.stressedForm.isNotBlank() &&
                        result.stressedForm.replace("\u0301", "").equals(result.sourceText, ignoreCase = true)
                    ) {
                        result.stressedForm
                    } else {
                        result.sourceText
                    }
                    val lemmaDisplay = if (result.isRussianSource && result.stressedForm.isNotBlank()) {
                        result.stressedForm
                    } else {
                        result.lemma
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = primaryHeadword,
                            fontFamily = LiterataFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp,
                            color = palette.text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (lemmaDisplay.isNotBlank() &&
                            !lemmaDisplay.replace("\u0301", "").equals(result.sourceText, ignoreCase = true)
                        ) {
                            Text(
                                text = "-> $lemmaDisplay",
                                fontSize = 12.sp,
                                color = palette.accent,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (result.ipa.isNotBlank()) {
                            Text(
                                text = result.ipa,
                                fontSize = 12.5.sp,
                                color = palette.secondaryText
                            )
                        }
                        if (lookupCount >= 2) {
                            val tier = WordLookupTier.fromLookupCount(lookupCount)
                            val tierColor = tier.accentColor(palette.isDark)
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = tierColor.copy(alpha = 0.16f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = tierColor,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = "${tier.label} · ${lookupCount}x",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = tierColor
                                    )
                                }
                            }
                        }
                    }
                }

                IconButton(
                    onClick = { onSpeak(result.sourceText) },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "Speak",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = palette.secondaryText,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Primary translation entries (for English words/phrases; Russian words show definitions directly below)
            if (result.isRussianSource) {
                if (!result.mlKitTranslation.isNullOrBlank()) {
                    Text(
                        text = "EN: ${result.mlKitTranslation}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.accent
                    )
                    Spacer(Modifier.height(4.dp))
                }
                if (result.definitions.isEmpty() && result.mlKitTranslation.isNullOrBlank()) {
                    Text(
                        text = "Definition not found in offline Russian dictionary",
                        fontSize = 13.5.sp,
                        color = palette.secondaryText
                    )
                }
            } else {
                if (result.isPhrase && !result.mlKitTranslation.isNullOrBlank()) {
                    Text(
                        text = result.mlKitTranslation,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.text,
                        lineHeight = 22.sp
                    )
                }

                if (result.dictionaryEntries.isNotEmpty()) {
                    if (result.isPhrase && !result.mlKitTranslation.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                    }
                    result.dictionaryEntries.take(3).forEach { entry ->
                        Row(
                            modifier = Modifier.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            if (entry.pos.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 2.dp, end = 7.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(palette.accent.copy(alpha = 0.14f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = entry.pos,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accent
                                    )
                                }
                            }
                            Text(
                                text = entry.translations,
                                fontSize = 15.sp,
                                color = palette.text,
                                lineHeight = 20.sp
                            )
                        }
                    }
                } else if (!result.isPhrase && !result.mlKitTranslation.isNullOrBlank()) {
                    Text(
                        text = result.mlKitTranslation,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.text
                    )
                } else if (result.needsModelDownload) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        Text(
                            text = if (mlKitModelState == MlKitModelState.DOWNLOADING) {
                                "Downloading offline model (~30 MB)..."
                            } else {
                                "Download offline EN-RU model for phrases and rare words"
                            },
                            fontSize = 13.sp,
                            color = palette.secondaryText,
                            modifier = Modifier.weight(1f)
                        )
                        if (mlKitModelState == MlKitModelState.DOWNLOADING) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = palette.accent
                            )
                        } else {
                            TextButton(
                                onClick = onDownloadModel,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Download", fontSize = 12.5.sp)
                            }
                        }
                    }
                } else if (result.bestShortTranslation.isBlank()) {
                    Text(
                        text = "Translation not found",
                        fontSize = 14.sp,
                        color = palette.secondaryText
                    )
                }
            }

            // Offline Explanatory Definitions (English WordNet 2026 & Russian Wiktionary)
            if (result.definitions.isNotEmpty()) {
                val defaultVisible = if (result.isRussianSource) 2 else 1
                val shownDefs = if (expandAllDefinitions) result.definitions else result.definitions.take(defaultVisible)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (result.isRussianSource) 2.dp else 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.background.copy(alpha = 0.68f),
                    border = BorderStroke(0.75.dp, palette.cardBorder.copy(alpha = 0.85f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (result.isRussianSource) "DEFINITION (RU)" else "DEFINITION (EN)",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accent
                                )
                            }
                            if (result.definitions.size > defaultVisible) {
                                Text(
                                    text = if (expandAllDefinitions) "Show less" else "+${result.definitions.size - defaultVisible} more",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { expandAllDefinitions = !expandAllDefinitions }
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }

                        shownDefs.forEach { def ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.Top) {
                                    if (def.pos.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 2.dp, end = 6.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(palette.accent.copy(alpha = 0.14f))
                                                .padding(horizontal = 5.dp, vertical = 0.5.dp)
                                        ) {
                                            Text(
                                                text = def.pos,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.accent
                                            )
                                        }
                                    }
                                    Text(
                                        text = def.definition,
                                        fontSize = if (result.isRussianSource) 13.5.sp else 12.5.sp,
                                        color = palette.text,
                                        lineHeight = if (result.isRussianSource) 18.5.sp else 17.sp
                                    )
                                }
                                if (def.example.isNotBlank()) {
                                    Text(
                                        text = "\"${def.example}\"",
                                        fontSize = 11.5.sp,
                                        fontStyle = FontStyle.Italic,
                                        color = palette.secondaryText,
                                        lineHeight = 16.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (def.synonyms.isNotEmpty()) {
                                    Text(
                                        text = (if (result.isRussianSource) "Синонимы: " else "Syn: ") + def.synonyms.joinToString(", "),
                                        fontSize = 11.sp,
                                        color = palette.accent.copy(alpha = 0.88f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Contextual AI meaning reveal ("In Context")
            AnimatedVisibility(
                visible = isContextualLoading || contextualMeaning != null || !contextualError.isNullOrBlank(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.accent.copy(alpha = 0.09f),
                    border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.28f))
                ) {
                    Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
                        when {
                            isContextualLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.accent
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "AI is checking meaning in this sentence...",
                                    fontSize = 12.sp,
                                    color = palette.secondaryText
                                )
                            }
                            contextualMeaning != null -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "In context: ${contextualMeaning.contextualTranslation}",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.text,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = palette.accent.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = if (isSavedToVocab) "In card" else "Cached",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.accent,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = onRefreshInContext,
                                        modifier = Modifier.size(22.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Refresh contextual meaning",
                                            tint = palette.secondaryText,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                                if (contextualMeaning.nuanceExplanation.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = contextualMeaning.nuanceExplanation,
                                        fontSize = 12.5.sp,
                                        color = palette.secondaryText,
                                        lineHeight = 17.sp
                                    )
                                }
                            }
                            !contextualError.isNullOrBlank() -> Text(
                                text = contextualError,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            // Cached contextual notes from earlier sentences (supplements dictionary even in a new sentence!)
            if (contextualMeaning == null && !isContextualLoading && previousContextNotes.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 7.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = palette.background.copy(alpha = 0.62f),
                    border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.22f))
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = palette.accent.copy(alpha = 0.85f),
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Earlier in context: ${previousContextNotes.joinToString(" · ") { it.contextualTranslation }}",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val topNuance = previousContextNotes.firstOrNull()?.nuanceExplanation.orEmpty()
                        if (topNuance.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = topNuance,
                                fontSize = 11.5.sp,
                                color = palette.secondaryText,
                                lineHeight = 15.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Contextual phrasal verb hint
            val phrasal = result.phrasalMatch
            if (!result.isPhrase && phrasal != null && phrasal.entries.isNotEmpty()) {
                Spacer(Modifier.height(7.dp))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelectPhrasal(phrasal.matchedLemma) },
                    shape = RoundedCornerShape(10.dp),
                    color = palette.accent.copy(alpha = 0.10f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = phrasal.matchedLemma,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent
                        )
                        Text(
                            text = " - ${phrasal.entries.first().translations}",
                            fontSize = 12.5.sp,
                            color = palette.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Full sentence offline translation expansion
            AnimatedVisibility(
                visible = result.isTranslatingSentence || !result.sentenceTranslation.isNullOrBlank(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(modifier = Modifier.padding(top = 8.dp)) {
                    HorizontalDivider(color = palette.cardBorder)
                    Spacer(Modifier.height(7.dp))
                    if (result.isTranslatingSentence) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = palette.accent
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Translating sentence...",
                                fontSize = 12.5.sp,
                                color = palette.secondaryText
                            )
                        }
                    } else if (!result.sentenceTranslation.isNullOrBlank()) {
                        Text(
                            text = result.sentenceTranslation,
                            fontSize = 13.5.sp,
                            fontStyle = FontStyle.Italic,
                            color = palette.text,
                            lineHeight = 19.sp
                        )
                    }
                }
            }

            // Zero-Spoiler "Who Is This?" Lore Tap-Card (instant 0ms Room match up to current chapter)
            if (matchedLore != null) {
                val loreColor = CharacterSemanticPalette.colorForEntity(matchedLore, palette.isDark)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = loreColor.copy(alpha = 0.11f),
                    border = BorderStroke(0.75.dp, loreColor.copy(alpha = 0.36f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(loreColor)
                                )
                                val subtitleTag = matchedLore.roleTag.ifBlank { matchedLore.category }
                                Text(
                                    text = "${matchedLore.canonicalName} · $subtitleTag",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.text
                                )
                            }
                            Text(
                                text = "Zero-spoiler",
                                fontSize = 10.sp,
                                color = loreColor,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        val blurb = matchedLore.blurbRu.ifBlank { matchedLore.blurbEn }
                        if (blurb.isNotBlank()) {
                            Text(
                                text = blurb,
                                fontSize = 12.5.sp,
                                color = palette.secondaryText,
                                lineHeight = 17.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onJumpToLoreMention(matchedLore.firstChapter, matchedLore.firstCharOffset)
                                    },
                                shape = RoundedCornerShape(8.dp),
                                color = palette.cardBg
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MyLocation,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "Jump to 1st mention (Ch. ${matchedLore.firstChapter + 1})",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.accent
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Offline "Peek Original" paragraph comparison (for AI translated/adapted books & Brain-Tired overlay)
            AnimatedVisibility(
                visible = showOriginalPeek && !originalParagraphText.isNullOrBlank(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.background.copy(alpha = 0.78f),
                    border = BorderStroke(0.75.dp, palette.cardBorder)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)) {
                        Text(
                            text = "ORIGINAL PARAGRAPH",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = originalParagraphText.orEmpty(),
                            fontSize = 12.5.sp,
                            color = palette.text,
                            lineHeight = 18.sp,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Quick English learning chips row (Context AI / Sentence / Grammar X-Ray / Original Peek)
            if (result.contextSentence.isNotBlank() || !originalParagraphText.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!originalParagraphText.isNullOrBlank()) {
                        item {
                            PopupActionChip(
                                label = if (showOriginalPeek) "Hide Original" else "Original",
                                icon = Icons.AutoMirrored.Rounded.CompareArrows,
                                tint = palette.accent,
                                borderColor = palette.accent.copy(alpha = 0.35f),
                                onClick = { showOriginalPeek = !showOriginalPeek }
                            )
                        }
                    }
                    if (result.contextSentence.isNotBlank() && contextualMeaning == null && !isContextualLoading) {
                        item {
                            PopupActionChip(
                                label = "In Context",
                                icon = Icons.Rounded.AutoAwesome,
                                tint = palette.accent,
                                borderColor = palette.accent.copy(alpha = 0.32f),
                                onClick = onExplainInContext
                            )
                        }
                    }
                    if (result.contextSentence.isNotBlank() && result.sentenceTranslation.isNullOrBlank()) {
                        item {
                            PopupActionChip(
                                label = "Sentence",
                                icon = Icons.Rounded.Translate,
                                tint = palette.text,
                                borderColor = palette.cardBorder,
                                onClick = onTranslateSentence
                            )
                        }
                    }
                    if (result.contextSentence.isNotBlank() && !result.isRussianSource) {
                        item {
                            PopupActionChip(
                                label = "Grammar",
                                icon = Icons.Rounded.Psychology,
                                tint = palette.accent,
                                borderColor = palette.accent.copy(alpha = 0.38f),
                                onClick = onAnalyzeGrammar
                            )
                        }
                    }
                    if (result.contextSentence.isNotBlank()) {
                        item {
                            PopupActionChip(
                                label = "Quote",
                                icon = Icons.Rounded.FormatQuote,
                                tint = palette.text,
                                borderColor = palette.cardBorder,
                                onClick = onHighlightQuote
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.7f))
            Spacer(Modifier.height(2.dp))

            // Bottom row: < phrase > arrows + Unmark + Save to Cards
            val showUnmark = (!result.isPhrase && lookupCount >= 1) || isSavedToVocab
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onExpandLeft,
                        enabled = canExpandLeft,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Add previous word",
                            tint = if (canExpandLeft) palette.text else palette.secondaryText.copy(alpha = 0.3f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = if (result.isPhrase) "phrase" else "word",
                        fontSize = 11.sp,
                        color = palette.secondaryText,
                        maxLines = 1,
                        softWrap = false
                    )
                    IconButton(
                        onClick = onExpandRight,
                        enabled = canExpandRight,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Add next word",
                            tint = if (canExpandRight) palette.text else palette.secondaryText.copy(alpha = 0.3f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (showUnmark) {
                        TextButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onUnmarkWord()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FormatClear,
                                contentDescription = null,
                                tint = palette.secondaryText,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "Unmark",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.secondaryText,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    val highlightSave = !isSavedToVocab && (lookupCount >= 2 || contextualMeaning != null)
                    val canSaveCard = result.bestShortTranslation.isNotBlank() || !contextualMeaning?.contextualTranslation.isNullOrBlank()
                    TextButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onSaveCard()
                        },
                        enabled = canSaveCard,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = if (isSavedToVocab) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                            contentDescription = null,
                            tint = when {
                                isSavedToVocab -> MaterialTheme.colorScheme.tertiary
                                highlightSave -> palette.accent
                                else -> palette.text
                            },
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = when {
                                isSavedToVocab -> "Saved"
                                showUnmark -> "Save"
                                else -> "Save to Cards"
                            },
                            fontSize = 12.5.sp,
                            fontWeight = if (highlightSave) FontWeight.SemiBold else FontWeight.Medium,
                            color = when {
                                isSavedToVocab -> MaterialTheme.colorScheme.tertiary
                                highlightSave -> palette.accent
                                else -> palette.text
                            },
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PopupActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    borderColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = tint.copy(alpha = 0.08f),
        border = BorderStroke(0.75.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = tint
            )
        }
    }
}
