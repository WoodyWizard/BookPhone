package com.bookphone.app.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.companion.BookAnalysisJobState
import com.bookphone.app.data.companion.BookAnalysisPhase
import com.bookphone.app.data.companion.CharacterSemanticPalette
import com.bookphone.app.data.companion.CompanionDigestProgress
import com.bookphone.app.data.companion.MysteryItem
import com.bookphone.app.data.companion.RecapLanguage
import com.bookphone.app.data.companion.RecapScope
import com.bookphone.app.data.companion.SpoilerFreeCompanion
import com.bookphone.app.data.db.ChapterDigestEntity
import com.bookphone.app.data.db.CompanionChatMessageEntity
import com.bookphone.app.data.db.LoreEntity
import com.bookphone.app.data.db.ReaderTheoryEntity
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.ReaderPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

enum class CompanionTab(val label: String) {
    RECAP("Recap"),
    CONSTELLATION("Cast"),
    TIMELINE("Timeline"),
    THEORIES("Theories"),
    ASK("Ask")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZeroSpoilerCompanionSheet(
    bookTitle: String,
    hasSeries: Boolean,
    currentChapterIndex: Int,
    totalChapters: Int,
    palette: ReaderPalette,
    recapScope: RecapScope,
    recapLanguage: RecapLanguage,
    recapText: String?,
    isRecapLoading: Boolean,
    recapError: String?,
    digestProgress: CompanionDigestProgress?,
    analysisJob: BookAnalysisJobState? = null,
    chapterDigests: List<ChapterDigestEntity> = emptyList(),
    loreEntities: List<LoreEntity>,
    mysteries: List<MysteryItem>,
    theories: List<ReaderTheoryEntity>,
    isSubmittingTheory: Boolean,
    chatMessages: List<CompanionChatMessageEntity> = emptyList(),
    isSendingChat: Boolean = false,
    chatError: String? = null,
    highlightCharacterNames: Boolean = true,
    onToggleHighlightCharacters: (Boolean) -> Unit = {},
    onStartFullBookAnalysis: () -> Unit = {},
    onCancelFullBookAnalysis: () -> Unit = {},
    onSelectRecapScope: (RecapScope) -> Unit,
    onSelectRecapLanguage: (RecapLanguage) -> Unit,
    onGenerateRecap: () -> Unit,
    onSyncDigests: () -> Unit,
    onSubmitTheory: (String) -> Unit,
    onDeleteTheory: (Long) -> Unit,
    onSendChat: (String) -> Unit = {},
    onClearChat: () -> Unit = {},
    onJumpToPosition: (chapterIndex: Int, charOffset: Int) -> Unit,
    onDismiss: () -> Unit
) {
    var activeTab by remember { mutableStateOf(CompanionTab.RECAP) }
    var theoryDraft by remember { mutableStateOf("") }
    var chatDraft by remember { mutableStateOf("") }

    ReaderThemedBottomSheet(
        palette = palette,
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true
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
            // Header with hard Zero-Spoiler Watermark Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Explore,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Zero-Spoiler Companion",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.text
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Locked at Ch. ${currentChapterIndex + 1} of ${totalChapters.coerceAtLeast(1)} · Zero future text",
                            fontSize = 11.5.sp,
                            color = palette.secondaryText
                        )
                    }
                }
                IconButton(onClick = onSyncDigests, enabled = digestProgress == null) {
                    if (digestProgress != null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = palette.accent
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Sync chapter digests",
                            tint = palette.accent
                        )
                    }
                }
            }

            if (digestProgress != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = palette.accent.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = "${digestProgress.statusText} (${digestProgress.current}/${digestProgress.total})",
                        fontSize = 12.sp,
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }

            // Full-Book AI Analysis status / trigger bar
            if (analysisJob != null && analysisJob.isActive) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.accent.copy(alpha = 0.12f),
                    border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.32f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Analyzing book: Ch. ${analysisJob.currentChapter}/${analysisJob.totalChapters.coerceAtLeast(1)} (${analysisJob.charactersFound} cast)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.accent,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = onCancelFullBookAnalysis, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = palette.secondaryText, modifier = Modifier.size(16.dp))
                            }
                        }
                        LinearProgressIndicator(
                            progress = { analysisJob.progress.coerceIn(0.02f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                            color = palette.accent
                        )
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.background.copy(alpha = 0.62f),
                    border = BorderStroke(0.75.dp, palette.cardBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (chapterDigests.isNotEmpty()) {
                                    "Book Intelligence · ${chapterDigests.size} ch. indexed"
                                } else {
                                    "Full-Book AI Analysis"
                                },
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.text
                            )
                            Text(
                                text = "Spoiler-locked at Ch. ${currentChapterIndex + 1} · Characters, graph & timeline",
                                fontSize = 11.sp,
                                color = palette.secondaryText
                            )
                        }
                        TextButton(
                            onClick = onStartFullBookAnalysis,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (chapterDigests.size >= totalChapters) "Re-analyze" else "Analyze", fontSize = 12.sp)
                        }
                    }
                }
            }

            // Tab selector pills
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(CompanionTab.entries) { tab ->
                    val selected = activeTab == tab
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(11.dp))
                            .clickable { activeTab = tab },
                        shape = RoundedCornerShape(11.dp),
                        color = if (selected) palette.accent else palette.background.copy(alpha = 0.7f),
                        border = if (selected) null else BorderStroke(0.75.dp, palette.cardBorder)
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 13.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) Color.White else palette.text,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            when (activeTab) {
                CompanionTab.RECAP -> {
                    // Scope selector
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val scopes = if (hasSeries) RecapScope.entries else listOf(RecapScope.LAST_CHAPTERS, RecapScope.STORY_SO_FAR)
                        items(scopes) { sc ->
                            FilterChip(
                                selected = recapScope == sc,
                                onClick = { onSelectRecapScope(sc) },
                                label = { Text(sc.label, fontSize = 12.sp) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }

                    // Language selector
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        RecapLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = recapLanguage == lang,
                                onClick = { onSelectRecapLanguage(lang) },
                                label = { Text(lang.label, fontSize = 11.5.sp) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }

                    Button(
                        onClick = onGenerateRecap,
                        enabled = !isRecapLoading,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isRecapLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Building spoiler-free briefing...")
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (recapText.isNullOrBlank()) "Generate Catch-Up Briefing" else "Refresh Briefing")
                        }
                    }

                    if (!recapError.isNullOrBlank()) {
                        Text(
                            text = recapError,
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (!recapText.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = palette.background.copy(alpha = 0.72f),
                            border = BorderStroke(0.75.dp, palette.cardBorder)
                        ) {
                            Text(
                                text = recapText,
                                fontFamily = LiterataFontFamily,
                                fontSize = 14.5.sp,
                                lineHeight = 22.sp,
                                color = palette.text,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    } else if (!isRecapLoading) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = palette.background.copy(alpha = 0.55f),
                            border = BorderStroke(0.75.dp, palette.cardBorder)
                        ) {
                            Text(
                                text = "Get a warm, spoiler-free \"Previously On...\" catch-up for \"$bookTitle\" using only chapters you have already read up to Ch. ${currentChapterIndex + 1}.",
                                fontSize = 13.sp,
                                color = palette.secondaryText,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }

                CompanionTab.CONSTELLATION -> {
                    CharacterConstellationTab(
                        entities = loreEntities,
                        chapterDigests = chapterDigests,
                        currentChapterIndex = currentChapterIndex,
                        palette = palette,
                        highlightCharacterNames = highlightCharacterNames,
                        onToggleHighlightCharacters = onToggleHighlightCharacters,
                        onSyncDigests = onSyncDigests,
                        isSyncing = digestProgress != null || analysisJob?.isActive == true,
                        onJumpToPosition = { ch, off ->
                            onDismiss()
                            onJumpToPosition(ch, off)
                        }
                    )
                }

                CompanionTab.TIMELINE -> {
                    SceneTimelineTab(
                        chapterDigests = chapterDigests,
                        loreEntities = loreEntities,
                        currentChapterIndex = currentChapterIndex,
                        palette = palette,
                        isAnalyzing = analysisJob?.isActive == true,
                        onStartAnalysis = onStartFullBookAnalysis,
                        onJumpToChapter = { ch ->
                            onDismiss()
                            onJumpToPosition(ch, 0)
                        }
                    )
                }

                CompanionTab.THEORIES -> {
                    // Open Mysteries Board
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HelpOutline,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "Open Mysteries (up to Ch. ${currentChapterIndex + 1})",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.text
                        )
                    }

                    if (mysteries.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = palette.background.copy(alpha = 0.55f)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Tap Sync above to auto-track unanswered mysteries as you read.",
                                    fontSize = 12.5.sp,
                                    color = palette.secondaryText,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onSyncDigests, enabled = digestProgress == null) {
                                    Text("Sync")
                                }
                            }
                        }
                    } else {
                        mysteries.take(8).forEach { m ->
                            val resolved = m.status == "RESOLVED"
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = palette.background.copy(alpha = 0.65f),
                                border = BorderStroke(0.75.dp, palette.cardBorder)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (resolved) Icons.Rounded.CheckCircle else Icons.Rounded.HelpOutline,
                                        contentDescription = null,
                                        tint = if (resolved) Color(0xFF4C9A6A) else palette.accent,
                                        modifier = Modifier.size(16.dp).padding(top = 2.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = m.question,
                                            fontSize = 13.sp,
                                            color = palette.text
                                        )
                                        Text(
                                            text = if (resolved) "Answered by Ch. ${m.chapterIndex + 1}" else "Raised in Ch. ${m.chapterIndex + 1}",
                                            fontSize = 11.sp,
                                            color = palette.secondaryText
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.6f))

                    // "Did I Call It?" Theory Journal
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "\"Did I Call It?\" Theory Journal",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.text
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = theoryDraft,
                            onValueChange = { theoryDraft = it },
                            placeholder = { Text("Log a prediction at Ch. ${currentChapterIndex + 1}...", fontSize = 13.sp) },
                            modifier = Modifier.weight(1f),
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp)
                        )
                        IconButton(
                            onClick = {
                                val text = theoryDraft.trim()
                                if (text.isNotEmpty()) {
                                    theoryDraft = ""
                                    onSubmitTheory(text)
                                }
                            },
                            enabled = theoryDraft.isNotBlank() && !isSubmittingTheory
                        ) {
                            if (isSubmittingTheory) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = palette.accent)
                            } else {
                                Icon(Icons.Rounded.Send, contentDescription = "Save theory", tint = palette.accent)
                            }
                        }
                    }

                    theories.forEach { theory ->
                        val paidOff = theory.resolvedChapter != null && theory.resolvedChapter <= currentChapterIndex
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = palette.background.copy(alpha = 0.7f),
                            border = BorderStroke(
                                1.dp,
                                if (paidOff) Color(0xFF4C9A6A).copy(alpha = 0.65f) else palette.cardBorder
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (paidOff) Color(0xFF4C9A6A).copy(alpha = 0.16f) else palette.accent.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = if (paidOff) {
                                                "Theory Paid Off · Ch. ${theory.resolvedChapter + 1}"
                                            } else {
                                                "Logged at Ch. ${theory.chapterIndex + 1}"
                                            },
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (paidOff) Color(0xFF4C9A6A) else palette.accent,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteTheory(theory.id) },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete theory",
                                            tint = palette.secondaryText,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "\"${theory.theoryText}\"",
                                    fontFamily = LiterataFontFamily,
                                    fontSize = 14.sp,
                                    color = palette.text
                                )
                                if (theory.aiReply.isNotBlank()) {
                                    Text(
                                        text = theory.aiReply,
                                        fontSize = 12.5.sp,
                                        fontStyle = FontStyle.Italic,
                                        color = palette.secondaryText
                                    )
                                }
                                if (paidOff && theory.payoffNote.isNotBlank()) {
                                    Text(
                                        text = "Reveal: ${theory.payoffNote}",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color(0xFF4C9A6A)
                                    )
                                }
                            }
                        }
                    }
                }

                CompanionTab.ASK -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ask anything (EN or RU) · Zero spoilers past Ch. ${currentChapterIndex + 1}",
                            fontSize = 12.sp,
                            color = palette.secondaryText,
                            modifier = Modifier.weight(1f)
                        )
                        if (chatMessages.isNotEmpty()) {
                            TextButton(
                                onClick = onClearChat,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("Clear", fontSize = 11.5.sp)
                            }
                        }
                    }

                    // Starter prompt chips so readers can ask in 1 tap
                    val starterPrompts = listOf(
                        "Why did this happen here?",
                        "Explain this idiom or reference",
                        "Что сейчас происходит в этой сцене?",
                        "Кто этот персонаж и чего он хочет?"
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        starterPrompts.forEach { prompt ->
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !isSendingChat) { onSendChat(prompt) },
                                shape = RoundedCornerShape(10.dp),
                                color = palette.background.copy(alpha = 0.75f),
                                border = BorderStroke(0.75.dp, palette.cardBorder)
                            ) {
                                Text(
                                    text = prompt,
                                    fontSize = 11.5.sp,
                                    color = palette.text,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    if (chatMessages.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = palette.background.copy(alpha = 0.55f),
                            border = BorderStroke(0.75.dp, palette.cardBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Zero-Spoiler Book Chat",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.text
                                )
                                Text(
                                    text = "Ask about character motives, confusing sentences, cultural references, or plot clues in English or Russian. AI only sees what you have read up to Chapter ${currentChapterIndex + 1}.",
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    color = palette.secondaryText
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            chatMessages.forEach { msg ->
                                val isUser = msg.role.equals("USER", ignoreCase = true)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                                ) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(if (isUser) 0.86f else 0.94f),
                                        shape = RoundedCornerShape(
                                            topStart = 14.dp,
                                            topEnd = 14.dp,
                                            bottomStart = if (isUser) 14.dp else 4.dp,
                                            bottomEnd = if (isUser) 4.dp else 14.dp
                                        ),
                                        color = if (isUser) {
                                            palette.accent.copy(alpha = 0.16f)
                                        } else {
                                            palette.background.copy(alpha = 0.8f)
                                        },
                                        border = BorderStroke(
                                            0.75.dp,
                                            if (isUser) palette.accent.copy(alpha = 0.45f) else palette.cardBorder
                                        )
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (isUser) "You" else "Co-Reader",
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = if (isUser) palette.accent else palette.secondaryText
                                                )
                                                Text(
                                                    text = "· Ch. ${msg.chapterIndex + 1}",
                                                    fontSize = 10.sp,
                                                    color = palette.secondaryText.copy(alpha = 0.8f)
                                                )
                                            }
                                            Text(
                                                text = msg.messageText,
                                                fontFamily = if (isUser) MaterialTheme.typography.bodyMedium.fontFamily else LiterataFontFamily,
                                                fontSize = if (isUser) 13.5.sp else 14.sp,
                                                lineHeight = 20.sp,
                                                color = palette.text
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!chatError.isNullOrBlank()) {
                        Text(
                            text = chatError,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = chatDraft,
                            onValueChange = { chatDraft = it },
                            placeholder = {
                                Text(
                                    text = "Ask about \"$bookTitle\"...",
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.weight(1f),
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp)
                        )
                        IconButton(
                            onClick = {
                                val q = chatDraft.trim()
                                if (q.isNotEmpty()) {
                                    chatDraft = ""
                                    onSendChat(q)
                                }
                            },
                            enabled = chatDraft.isNotBlank() && !isSendingChat
                        ) {
                            if (isSendingChat) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.accent
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Send,
                                    contentDescription = "Ask book",
                                    tint = palette.accent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class GraphNodePos(
    val entity: LoreEntity,
    val x: Float, // normalized -1..1
    val y: Float
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CharacterConstellationTab(
    entities: List<LoreEntity>,
    chapterDigests: List<ChapterDigestEntity>,
    currentChapterIndex: Int,
    palette: ReaderPalette,
    highlightCharacterNames: Boolean,
    onToggleHighlightCharacters: (Boolean) -> Unit,
    onSyncDigests: () -> Unit,
    isSyncing: Boolean,
    onJumpToPosition: (Int, Int) -> Unit
) {
    var scrubbedChapter by remember(currentChapterIndex) { mutableIntStateOf(currentChapterIndex) }
    var showPresenceHeatmap by remember { mutableStateOf(false) }
    val visibleEntities = remember(entities, scrubbedChapter) {
        entities.filter { it.firstChapter <= scrubbedChapter }.take(18)
    }
    val resolvedSnapshots = remember(visibleEntities, scrubbedChapter) {
        visibleEntities.associate { ent ->
            ent.id to CharacterSemanticPalette.resolveAtChapter(ent, scrubbedChapter)
        }
    }
    var selectedEntityId by remember(visibleEntities) {
        mutableStateOf(visibleEntities.firstOrNull()?.id)
    }
    val selectedEntity = visibleEntities.firstOrNull { it.id == selectedEntityId } ?: visibleEntities.firstOrNull()
    val selectedSnap = selectedEntity?.let { resolvedSnapshots[it.id] }

    // Sub-mode switcher: Graph | Presence Map + quick "Color Names" toggle
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FilterChip(
            selected = !showPresenceHeatmap,
            onClick = { showPresenceHeatmap = false },
            label = { Text("Graph", fontSize = 11.5.sp) },
            leadingIcon = { Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(14.dp)) },
            shape = RoundedCornerShape(10.dp)
        )
        FilterChip(
            selected = showPresenceHeatmap,
            onClick = { showPresenceHeatmap = true },
            label = { Text("Presence Map", fontSize = 11.5.sp) },
            leadingIcon = { Icon(Icons.Rounded.GridOn, contentDescription = null, modifier = Modifier.size(14.dp)) },
            shape = RoundedCornerShape(10.dp)
        )
        Spacer(Modifier.weight(1f))
        FilterChip(
            selected = highlightCharacterNames,
            onClick = { onToggleHighlightCharacters(!highlightCharacterNames) },
            label = { Text("Color Names", fontSize = 11.sp) },
            leadingIcon = { Icon(Icons.Rounded.Palette, contentDescription = null, modifier = Modifier.size(13.dp)) },
            shape = RoundedCornerShape(10.dp)
        )
    }

    // Chapter timeline scrubber (Ch. 1 .. Current Ch.)
    if (currentChapterIndex > 0 && !showPresenceHeatmap) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Zero-Spoiler Scrubber",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.secondaryText
                )
                Text(
                    text = "Up to Ch. ${scrubbedChapter + 1} (${visibleEntities.size} nodes)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent
                )
            }
            Slider(
                value = scrubbedChapter.toFloat(),
                onValueChange = { scrubbedChapter = it.roundToInt().coerceIn(0, currentChapterIndex) },
                valueRange = 0f..currentChapterIndex.toFloat(),
                steps = (currentChapterIndex - 1).coerceAtLeast(0),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    if (visibleEntities.isEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.background.copy(alpha = 0.65f)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Hub, contentDescription = null, tint = palette.accent, modifier = Modifier.size(28.dp))
                Text(
                    text = "No characters mapped yet for Ch. 1..${scrubbedChapter + 1}",
                    fontSize = 13.sp,
                    color = palette.secondaryText
                )
                OutlinedButton(onClick = onSyncDigests, enabled = !isSyncing) {
                    Text(if (isSyncing) "Analyzing..." else "Scan & Sync Cast")
                }
            }
        }
        return
    }

    // Optional Character Presence Heatmap (Chapters x Cast, spoiler-capped at currentChapterIndex)
    if (showPresenceHeatmap) {
        val readDigests = remember(chapterDigests, currentChapterIndex) {
            chapterDigests.filter { it.chapterIndex <= currentChapterIndex }.sortedBy { it.chapterIndex }
        }
        val topCharacters = remember(visibleEntities) {
            visibleEntities.filter { it.category.equals("CHARACTER", ignoreCase = true) }.take(12)
        }
        if (readDigests.isEmpty() || topCharacters.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.background.copy(alpha = 0.62f)
            ) {
                Text(
                    text = "Run \"Analyze\" above to build the spoiler-free chapter presence map.",
                    fontSize = 12.5.sp,
                    color = palette.secondaryText,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.background.copy(alpha = 0.8f),
                border = BorderStroke(0.75.dp, palette.cardBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Character",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.secondaryText,
                            modifier = Modifier.width(104.dp)
                        )
                        readDigests.forEach { d ->
                            Text(
                                text = "C${d.chapterIndex + 1}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.secondaryText,
                                modifier = Modifier
                                    .width(26.dp)
                                    .clickable { onJumpToPosition(d.chapterIndex, 0) }
                            )
                        }
                    }
                    topCharacters.forEach { chEnt ->
                        val cColor = CharacterSemanticPalette.colorForEntity(chEnt, palette.isDark)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                modifier = Modifier.width(104.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(Modifier.size(7.dp).clip(CircleShape).background(cColor))
                                Text(
                                    text = chEnt.canonicalName,
                                    fontSize = 11.5.sp,
                                    color = palette.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            readDigests.forEach { d ->
                                val presentList = CharacterSemanticPalette.parseStringListJson(d.presentCharactersJson)
                                val present = presentList.any { it.equals(chEnt.canonicalName, ignoreCase = true) } ||
                                    d.povCharacter.equals(chEnt.canonicalName, ignoreCase = true) ||
                                    d.chapterIndex == chEnt.firstChapter
                                Box(
                                    modifier = Modifier
                                        .width(26.dp)
                                        .height(20.dp)
                                        .clickable { onJumpToPosition(d.chapterIndex, 0) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(if (d.povCharacter.equals(chEnt.canonicalName, true)) 11.dp else if (present) 8.dp else 3.dp)
                                            .clip(CircleShape)
                                            .background(if (present) cColor else palette.cardBorder.copy(alpha = 0.55f))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Deterministic spring-force constellation layout using strictly spoiler-gated edges at scrubbedChapter
    val nodePositions = remember(visibleEntities, resolvedSnapshots) {
        computeForceDirectedLayout(visibleEntities, resolvedSnapshots)
    }
    val posByName = remember(nodePositions) {
        nodePositions.associateBy { it.entity.canonicalName.lowercase() }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val textMeasurer = rememberTextMeasurer()

    LaunchedEffect(scrubbedChapter) {
        scale = 1f
        pan = Offset.Zero
    }

    // Interactive pannable / zoomable Relationship Graph Canvas
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        color = palette.background.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(nodePositions) {
                        detectTransformGestures { _, panChange, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(0.85f, 2.4f)
                            val zoomChanged = kotlin.math.abs(zoom - 1f) > 0.01f
                            scale = nextScale
                            if (zoomChanged || nextScale > 1.04f) {
                                pan = Offset(
                                    x = (pan.x + panChange.x).coerceIn(-size.width * 0.32f, size.width * 0.32f),
                                    y = (pan.y + panChange.y).coerceIn(-size.height * 0.28f, size.height * 0.28f)
                                )
                            }
                        }
                    }
                    .pointerInput(nodePositions, scale, pan) {
                        detectTapGestures { tap ->
                            val cx = size.width / 2f + pan.x
                            val cy = size.height / 2f + pan.y
                            val rx = size.width * 0.35f * scale
                            val ry = size.height * 0.34f * scale
                            val hit = nodePositions.minByOrNull { node ->
                                val nx = cx + node.x * rx
                                val ny = cy + node.y * ry
                                hypot(tap.x - nx, tap.y - ny)
                            }
                            if (hit != null) {
                                val nx = cx + hit.x * rx
                                val ny = cy + hit.y * ry
                                if (hypot(tap.x - nx, tap.y - ny) <= 44.dp.toPx()) {
                                    selectedEntityId = hit.entity.id
                                }
                            }
                        }
                    }
            ) {
                val cx = size.width / 2f + pan.x
                val cy = size.height / 2f + pan.y
                val rx = size.width * 0.35f * scale
                val ry = size.height * 0.34f * scale

                val ringColor = palette.secondaryText.copy(alpha = 0.12f)
                drawCircle(color = ringColor, radius = minOf(rx, ry) * 0.55f, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
                drawCircle(color = ringColor, radius = minOf(rx, ry) * 1.05f, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))

                val edgeLabelStyle = TextStyle(
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.accent
                )

                // Draw spoiler-gated relationship edges first (deduplicate bidirectional edge labels per pair!)
                val drawnLabelPairs = HashSet<String>()
                // Process selected entity first so its outgoing relationship label always wins over the reverse edge
                val orderedNodes = if (selectedEntity != null) {
                    nodePositions.sortedByDescending { it.entity.id == selectedEntity.id }
                } else {
                    nodePositions
                }
                for (node in orderedNodes) {
                    val edges = resolvedSnapshots[node.entity.id]?.edges.orEmpty()
                    val p1 = Offset(cx + node.x * rx, cy + node.y * ry)
                    for (edge in edges) {
                        val target = posByName[edge.target.lowercase()] ?: continue
                        val p2 = Offset(cx + target.x * rx, cy + target.y * ry)
                        val isSelectedEdge = selectedEntity?.id == node.entity.id || selectedEntity?.id == target.entity.id
                        val edgeColor = if (isSelectedEdge) {
                            CharacterSemanticPalette.colorForEntity(node.entity, palette.isDark).copy(alpha = 0.72f)
                        } else {
                            palette.secondaryText.copy(alpha = 0.24f)
                        }
                        drawLine(
                            color = edgeColor,
                            start = p1,
                            end = p2,
                            strokeWidth = if (isSelectedEdge) 2.2.dp.toPx() else 1.1.dp.toPx()
                        )
                        val pairKey = if (node.entity.id < target.entity.id) {
                            "${node.entity.id}:${target.entity.id}"
                        } else {
                            "${target.entity.id}:${node.entity.id}"
                        }
                        if (isSelectedEdge && edge.relation.isNotBlank() && drawnLabelPairs.add(pairKey)) {
                            val mid = Offset((p1.x + p2.x) / 2f, (p1.y + p2.y) / 2f)
                            val mEdge = textMeasurer.measure(AnnotatedString(edge.relation.take(14)), style = edgeLabelStyle)
                            val padH = 4.dp.toPx()
                            val padV = 1.5.dp.toPx()
                            val ex = (mid.x - mEdge.size.width / 2f).coerceIn(padH + 4f, size.width - mEdge.size.width - padH - 4f)
                            val ey = (mid.y - mEdge.size.height / 2f).coerceIn(padV + 4f, size.height - mEdge.size.height - padV - 4f)
                            drawRoundRect(
                                color = palette.background.copy(alpha = 0.92f),
                                topLeft = Offset(ex - padH, ey - padV),
                                size = Size(mEdge.size.width + padH * 2, mEdge.size.height + padV * 2),
                                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                            )
                            drawText(mEdge, topLeft = Offset(ex, ey))
                        }
                    }
                }

                // Draw semantic-colored nodes + labels
                val labelStyle = TextStyle(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.text
                )
                for (node in nodePositions) {
                    val center = Offset(cx + node.x * rx, cy + node.y * ry)
                    val isSelected = selectedEntity?.id == node.entity.id
                    val baseColor = when (node.entity.category) {
                        "PLACE" -> Color(0xFF4A8B71)
                        "FACTION" -> Color(0xFFC58B3B)
                        else -> CharacterSemanticPalette.colorForEntity(node.entity, palette.isDark)
                    }
                    val radius = if (isSelected) 11.dp.toPx() else 7.5.dp.toPx()
                    if (isSelected) {
                        drawCircle(
                            color = baseColor.copy(alpha = 0.24f),
                            radius = 18.dp.toPx(),
                            center = center
                        )
                    }
                    drawCircle(color = baseColor, radius = radius, center = center)
                    drawCircle(color = palette.background, radius = radius * 0.35f, center = center)

                    val shortLabel = node.entity.canonicalName.take(16)
                    val measured = textMeasurer.measure(AnnotatedString(shortLabel), style = labelStyle)
                    val tx = (center.x - measured.size.width / 2f).coerceIn(6f, size.width - measured.size.width - 6f)
                    val ty = (center.y + radius + 3.dp.toPx()).coerceIn(6f, size.height - measured.size.height - 6f)
                    drawText(measured, topLeft = Offset(tx, ty))
                }
            }

            if (scale > 1.04f || scale < 0.96f || pan != Offset.Zero) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = palette.cardBg.copy(alpha = 0.92f),
                    border = BorderStroke(0.5.dp, palette.cardBorder),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            scale = 1f
                            pan = Offset.Zero
                        }
                ) {
                    Text(
                        text = "Reset",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }

    // Quick entity selector chips with semantic color dots
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(visibleEntities, key = { it.id }) { ent ->
            val dotColor = CharacterSemanticPalette.colorForEntity(ent, palette.isDark)
            FilterChip(
                selected = selectedEntity?.id == ent.id,
                onClick = { selectedEntityId = ent.id },
                leadingIcon = {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                },
                label = { Text(ent.canonicalName, fontSize = 12.sp) },
                shape = RoundedCornerShape(10.dp)
            )
        }
    }

    // Selected Entity Dossier Card (strictly resolved at scrubbedChapter -> 0 spoilers!)
    if (selectedEntity != null && selectedSnap != null) {
        val edges = selectedSnap.edges
        val aliases = remember(selectedEntity.aliasesJson) { SpoilerFreeCompanion.parseStringArray(selectedEntity.aliasesJson) }
        val entColor = CharacterSemanticPalette.colorForSlot(selectedSnap.colorSlot, palette.isDark)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.background.copy(alpha = 0.72f),
            border = BorderStroke(0.75.dp, entColor.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(Modifier.size(11.dp).clip(CircleShape).background(entColor))
                        Column {
                            Text(
                                text = selectedEntity.canonicalName,
                                fontFamily = LiterataFontFamily,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.text
                            )
                            val subMeta = buildList {
                                if (selectedEntity.roleTag.isNotBlank()) add(selectedEntity.roleTag)
                                if (selectedEntity.faction.isNotBlank()) add(selectedEntity.faction)
                                if (aliases.isNotEmpty()) add("Also: ${aliases.take(3).joinToString(", ")}")
                            }.joinToString(" · ")
                            if (subMeta.isNotBlank()) {
                                Text(
                                    text = subMeta,
                                    fontSize = 11.5.sp,
                                    color = palette.secondaryText
                                )
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = entColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = selectedEntity.category,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = entColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                if (selectedSnap.blurbRu.isNotBlank()) {
                    Text(
                        text = selectedSnap.blurbRu,
                        fontSize = 13.sp,
                        color = palette.text,
                        lineHeight = 19.sp
                    )
                }
                if (selectedSnap.blurbEn.isNotBlank() && selectedSnap.blurbEn != selectedSnap.blurbRu) {
                    Text(
                        text = selectedSnap.blurbEn,
                        fontSize = 12.sp,
                        color = palette.secondaryText,
                        lineHeight = 17.5.sp
                    )
                }

                if (edges.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        edges.take(6).forEach { edge ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = palette.cardBg,
                                border = BorderStroke(0.5.dp, palette.cardBorder)
                            ) {
                                Text(
                                    text = "${edge.relation.ifBlank { "linked" }}: ${edge.target}",
                                    fontSize = 11.sp,
                                    color = palette.secondaryText,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedSnap.statusTag.ifBlank { "First seen Ch. ${selectedEntity.firstChapter + 1}" },
                        fontSize = 11.5.sp,
                        color = palette.secondaryText
                    )
                    TextButton(
                        onClick = { onJumpToPosition(selectedEntity.firstChapter, selectedEntity.firstCharOffset) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("1st mention (Ch. ${selectedEntity.firstChapter + 1})", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneTimelineTab(
    chapterDigests: List<ChapterDigestEntity>,
    loreEntities: List<LoreEntity>,
    currentChapterIndex: Int,
    palette: ReaderPalette,
    isAnalyzing: Boolean,
    onStartAnalysis: () -> Unit,
    onJumpToChapter: (Int) -> Unit
) {
    val visibleDigests = remember(chapterDigests, currentChapterIndex) {
        chapterDigests.filter { it.chapterIndex <= currentChapterIndex }.sortedBy { it.chapterIndex }
    }
    val colorByName = remember(loreEntities, palette.isDark) {
        loreEntities.associate { it.canonicalName.lowercase() to CharacterSemanticPalette.colorForEntity(it, palette.isDark) }
    }

    if (visibleDigests.isEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.background.copy(alpha = 0.62f),
            border = BorderStroke(0.75.dp, palette.cardBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Timeline, contentDescription = null, tint = palette.accent, modifier = Modifier.size(28.dp))
                Text(
                    text = "Scene Timeline (Ch. 1..${currentChapterIndex + 1})",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.text
                )
                Text(
                    text = "Run Book Analysis to index chapter locations, POV characters, scene hooks, and key shifts without spoilers.",
                    fontSize = 12.5.sp,
                    color = palette.secondaryText
                )
                Button(onClick = onStartAnalysis, enabled = !isAnalyzing, shape = RoundedCornerShape(12.dp)) {
                    Text(if (isAnalyzing) "Analyzing..." else "Analyze Book")
                }
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        visibleDigests.forEach { d ->
            val bullets = remember(d.debriefBulletsJson) { CharacterSemanticPalette.parseStringListJson(d.debriefBulletsJson) }
            val present = remember(d.presentCharactersJson) { CharacterSemanticPalette.parseStringListJson(d.presentCharactersJson) }
            val isCurrent = d.chapterIndex == currentChapterIndex
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onJumpToChapter(d.chapterIndex) },
                shape = RoundedCornerShape(14.dp),
                color = if (isCurrent) palette.accent.copy(alpha = 0.11f) else palette.background.copy(alpha = 0.7f),
                border = BorderStroke(
                    width = if (isCurrent) 1.dp else 0.75.dp,
                    color = if (isCurrent) palette.accent.copy(alpha = 0.45f) else palette.cardBorder
                )
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = d.chapterTitle.ifBlank { "Chapter ${d.chapterIndex + 1}" },
                            fontFamily = LiterataFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            color = palette.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (d.povCharacter.isNotBlank()) {
                            val povColor = colorByName[d.povCharacter.lowercase()] ?: palette.accent
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = povColor.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = "POV: ${d.povCharacter}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = povColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    val settingMeta = listOf(d.settingLocation, d.settingTime)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    if (settingMeta.isNotBlank()) {
                        Text(
                            text = settingMeta,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.accent
                        )
                    }

                    val hookText = d.sceneHook.ifBlank { d.summaryRu.ifBlank { d.summaryEn } }
                    if (hookText.isNotBlank()) {
                        Text(
                            text = hookText,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            color = palette.text
                        )
                    }

                    if (bullets.isNotEmpty()) {
                        bullets.take(3).forEach { b ->
                            Text(
                                text = "• $b",
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                color = palette.secondaryText
                            )
                        }
                    }

                    if (present.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            present.take(6).forEach { name ->
                                val c = colorByName[name.lowercase()] ?: palette.secondaryText
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(c.copy(alpha = 0.12f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(c))
                                    Text(text = name, fontSize = 10.5.sp, color = palette.text)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun computeForceDirectedLayout(
    entities: List<LoreEntity>,
    resolvedSnapshots: Map<Long, com.bookphone.app.data.companion.ResolvedLoreSnapshot>
): List<GraphNodePos> {
    val n = entities.size
    if (n == 0) return emptyList()
    if (n == 1) return listOf(GraphNodePos(entities[0], 0f, 0f))

    val x = FloatArray(n) { i ->
        val angle = (2.0 * PI * i / n) - PI / 2.0
        (0.75 * cos(angle)).toFloat()
    }
    val y = FloatArray(n) { i ->
        val angle = (2.0 * PI * i / n) - PI / 2.0
        (0.72 * sin(angle)).toFloat()
    }

    val indexByName = entities.mapIndexed { i, e -> e.canonicalName.lowercase() to i }.toMap()
    val edges = mutableListOf<Pair<Int, Int>>()
    entities.forEachIndexed { i, e ->
        val snapEdges = resolvedSnapshots[e.id]?.edges ?: SpoilerFreeCompanion.parseEdges(e.edgesJson)
        snapEdges.forEach { edge ->
            val j = indexByName[edge.target.lowercase()]
            if (j != null && j != i) edges.add(i to j)
        }
    }

    // 32 deterministic spring-repulsion steps
    repeat(32) {
        val dx = FloatArray(n)
        val dy = FloatArray(n)
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val vx = x[i] - x[j]
                val vy = y[i] - y[j]
                val dist = max(0.08f, hypot(vx, vy))
                val rep = 0.045f / (dist * dist)
                val fx = (vx / dist) * rep
                val fy = (vy / dist) * rep
                dx[i] += fx; dy[i] += fy
                dx[j] -= fx; dy[j] -= fy
            }
        }
        for ((a, b) in edges) {
            val vx = x[b] - x[a]
            val vy = y[b] - y[a]
            val dist = max(0.05f, hypot(vx, vy))
            val pull = (dist - 0.55f) * 0.08f
            val fx = (vx / dist) * pull
            val fy = (vy / dist) * pull
            dx[a] += fx; dy[a] += fy
            dx[b] -= fx; dy[b] -= fy
        }
        for (i in 0 until n) {
            // Gentle centering gravity
            dx[i] -= x[i] * 0.06f
            dy[i] -= y[i] * 0.06f
            x[i] = (x[i] + dx[i].coerceIn(-0.12f, 0.12f)).coerceIn(-0.92f, 0.92f)
            y[i] = (y[i] + dy[i].coerceIn(-0.12f, 0.12f)).coerceIn(-0.88f, 0.88f)
        }
    }

    // Re-center centroid strictly at (0, 0) and scale comfortably inside the canvas
    val avgX = x.average().toFloat()
    val avgY = y.average().toFloat()
    var maxAbsX = 0.01f
    var maxAbsY = 0.01f
    for (i in 0 until n) {
        x[i] -= avgX
        y[i] -= avgY
        maxAbsX = max(maxAbsX, kotlin.math.abs(x[i]))
        maxAbsY = max(maxAbsY, kotlin.math.abs(y[i]))
    }
    val sx = if (maxAbsX > 0.80f) 0.80f / maxAbsX else 1f
    val sy = if (maxAbsY > 0.72f) 0.72f / maxAbsY else 1f
    return entities.mapIndexed { i, ent -> GraphNodePos(ent, x[i] * sx, y[i] * sy) }
}
