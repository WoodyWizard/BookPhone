package com.bookphone.app.ui.vocab

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bookphone.app.data.srs.ReviewGrade
import com.bookphone.app.data.srs.Sm2Scheduler
import com.bookphone.app.data.translate.OfflineDictionary
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.pluralCards
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlashcardReviewScreen(
    viewModel: VocabViewModel,
    onBack: () -> Unit
) {
    LaunchedEffect(Unit) {
        viewModel.startReviewSession(practiceAllIfNoneDue = true)
    }

    val session by viewModel.reviewSession.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val label = if (session.isFinished || session.queue.isEmpty()) {
                        "Review"
                    } else {
                        "Card ${session.currentIndex + 1} of ${session.queue.size}"
                    }
                    Text(label, style = MaterialTheme.typography.titleLarge)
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
        if (session.isFinished || session.currentCard == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Session complete",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Reviewed ${pluralCards(session.completedCount)}. Next review intervals were scheduled with SM-2.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(24.dp))
                    Button(
                        onClick = onBack,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("Done")
                    }
                }
            }
            return@Scaffold
        }

        val card = session.currentCard!!
        val progress = (session.currentIndex.toFloat() / session.queue.size.coerceAtLeast(1)).coerceIn(0f, 1f)

        // Smooth 3D card flip rotationY (0 -> 180 deg)
        val flipRotation by animateFloatAsState(
            targetValue = if (session.showAnswer) 180f else 0f,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
            label = "card_flip_3d"
        )

        // Swipe-to-grade horizontal drag state (active when answer is revealed)
        var rawDragX by remember(card.id, session.currentIndex) { mutableFloatStateOf(0f) }
        val animatedDragX by animateFloatAsState(
            targetValue = rawDragX,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "card_swipe_x"
        )
        val swipeThresholdPx = with(density) { 110.dp.toPx() }
        val swipeRatio = (animatedDragX / swipeThresholdPx).coerceIn(-1f, 1f)

        val borderTint = when {
            swipeRatio > 0.2f -> MaterialTheme.colorScheme.tertiary.copy(alpha = (swipeRatio * 0.85f).coerceIn(0f, 0.85f))
            swipeRatio < -0.2f -> MaterialTheme.colorScheme.error.copy(alpha = (-swipeRatio * 0.85f).coerceIn(0f, 0.85f))
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            Spacer(Modifier.height(20.dp))

            // 3D Flippable & Swipeable Tactile Flashcard
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .pointerInput(card.id, session.currentIndex, session.showAnswer) {
                        if (!session.showAnswer) return@pointerInput
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { _, dragAmount ->
                                rawDragX = (rawDragX + dragAmount).coerceIn(-swipeThresholdPx * 1.6f, swipeThresholdPx * 1.6f)
                            },
                            onDragEnd = {
                                when {
                                    rawDragX > swipeThresholdPx -> {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        rawDragX = 0f
                                        viewModel.submitGrade(ReviewGrade.GOOD)
                                    }
                                    rawDragX < -swipeThresholdPx -> {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        rawDragX = 0f
                                        viewModel.submitGrade(ReviewGrade.AGAIN)
                                    }
                                    else -> rawDragX = 0f
                                }
                            },
                            onDragCancel = { rawDragX = 0f }
                        )
                    }
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = animatedDragX
                            rotationZ = swipeRatio * 5.5f
                            rotationY = flipRotation
                            cameraDistance = 14f * density.density
                        }
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(enabled = !session.showAnswer) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.revealAnswer()
                        },
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(if (abs(swipeRatio) > 0.2f) 2.dp else 1.dp, borderTint),
                    tonalElevation = 3.dp
                ) {
                    if (flipRotation <= 90f) {
                        // FRONT FACE: English word + IPA + Context sentence
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            if (card.partOfSpeech.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                ) {
                                    Text(
                                        text = OfflineDictionary.normalizePosTag(card.partOfSpeech),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                            }
                            Text(
                                text = card.displayWord,
                                fontFamily = LiterataFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 32.sp,
                                lineHeight = 38.sp,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (card.ipa.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = card.ipa,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            IconButton(onClick = { viewModel.ttsSpeaker.speakEnglish(card.displayWord) }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = "Speak",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }

                            if (card.contextSentence.isNotBlank()) {
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = "\"${card.contextSentence}\"",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = LiterataFontFamily,
                                        fontStyle = FontStyle.Italic
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }

                            Spacer(Modifier.height(28.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.TouchApp,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Tap card to flip",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                )
                            }
                        }
                    } else {
                        // BACK FACE (counter-rotated 180 deg so text reads normally!)
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationY = 180f }
                                .verticalScroll(rememberScrollState())
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            // Swipe action visual pill when dragging
                            if (abs(swipeRatio) > 0.25f) {
                                val isRight = swipeRatio > 0f
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isRight) {
                                        MaterialTheme.colorScheme.tertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.errorContainer
                                    }
                                ) {
                                    Text(
                                        text = if (isRight) "Good ->" else "<- Again",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (isRight) {
                                            MaterialTheme.colorScheme.onTertiaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onErrorContainer
                                        },
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                                Spacer(Modifier.height(12.dp))
                            }

                            Text(
                                text = card.displayWord,
                                fontFamily = LiterataFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 22.sp,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (card.ipa.isNotBlank()) {
                                Text(
                                    text = card.ipa,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            HorizontalDivider(
                                modifier = Modifier.width(72.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Spacer(Modifier.height(16.dp))
                            if (card.contextualTranslation.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "In context",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = card.contextualTranslation,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center
                                )
                                if (card.contextualNuance.isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
                                    ) {
                                        Text(
                                            text = card.contextualNuance,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                                if (card.translation.isNotBlank() &&
                                    !card.translation.equals(card.contextualTranslation, ignoreCase = true)
                                ) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "Dict: ${card.translation}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            } else {
                                Text(
                                    text = card.translation,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center
                                )
                            }
                            if (card.contextSentence.isNotBlank()) {
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    text = "\"${card.contextSentence}\"",
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = LiterataFontFamily,
                                        fontStyle = FontStyle.Italic
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                            if (card.sentenceTranslation.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = card.sentenceTranslation,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                            if (card.bookTitle.isNotBlank()) {
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = card.bookTitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                )
                            }
                            Spacer(Modifier.height(18.dp))
                            Text(
                                text = "Swipe left: Again · Swipe right: Good",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            if (!session.showAnswer) {
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.revealAnswer()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 15.dp)
                ) {
                    Text("Show Answer", style = MaterialTheme.typography.titleMedium)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReviewGrade.entries.forEach { grade ->
                        val nextLabel = Sm2Scheduler.previewNextIntervalLabel(card, grade)
                        val containerColor = when (grade) {
                            ReviewGrade.AGAIN -> MaterialTheme.colorScheme.errorContainer
                            ReviewGrade.HARD -> MaterialTheme.colorScheme.secondaryContainer
                            ReviewGrade.GOOD -> MaterialTheme.colorScheme.primaryContainer
                            ReviewGrade.EASY -> MaterialTheme.colorScheme.tertiaryContainer
                        }
                        val contentColor = when (grade) {
                            ReviewGrade.AGAIN -> MaterialTheme.colorScheme.onErrorContainer
                            ReviewGrade.HARD -> MaterialTheme.colorScheme.onSecondaryContainer
                            ReviewGrade.GOOD -> MaterialTheme.colorScheme.onPrimaryContainer
                            ReviewGrade.EASY -> MaterialTheme.colorScheme.onTertiaryContainer
                        }
                        Button(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.submitGrade(grade)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = containerColor,
                                contentColor = contentColor
                            )
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = grade.label,
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = nextLabel,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}
