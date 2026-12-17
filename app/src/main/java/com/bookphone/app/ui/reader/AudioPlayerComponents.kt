package com.bookphone.app.ui.reader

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.audio.AudioPlaybackState
import com.bookphone.app.data.audio.ImmersionEngineMode
import com.bookphone.app.data.audio.KokoroModelManager
import com.bookphone.app.data.audio.KokoroModelState
import com.bookphone.app.data.audio.KokoroVoice
import com.bookphone.app.data.audio.RussianPiperPackState
import com.bookphone.app.data.audio.RussianPiperVoice
import com.bookphone.app.data.audio.RussianVoiceDownloadState
import com.bookphone.app.ui.theme.ReaderPalette
import java.util.Locale

@Composable
fun ImmersionAudioMiniBar(
    audioState: AudioPlaybackState,
    palette: ReaderPalette,
    onTogglePlayPause: () -> Unit,
    onPrevSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onCycleSpeed: () -> Unit,
    onOpenVoiceSheet: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .shadow(12.dp, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        color = palette.cardBg.copy(alpha = 0.97f),
        border = BorderStroke(1.dp, palette.cardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Top compact status line (full width so voice + speaker + vocab pills never wrap vertically!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = audioState.activeEngineLabel,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (audioState.isDialogueTurn && audioState.activeSpeakerName.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = palette.accent.copy(alpha = 0.22f)
                    ) {
                        Text(
                            text = audioState.activeSpeakerName,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                        )
                    }
                }
                if (audioState.isVocabSlowed) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = palette.accent.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = String.format(Locale.US, "Slow %.2fx", audioState.effectiveSpeed),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onCycleSpeed),
                    shape = RoundedCornerShape(8.dp),
                    color = palette.background.copy(alpha = 0.8f),
                    border = BorderStroke(0.75.dp, palette.cardBorder)
                ) {
                    Text(
                        text = String.format(Locale.US, "%.2gx", audioState.baseSpeed),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.text,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.5.dp)
                    )
                }
            }

            // Bottom row: sentence preview + transport & settings controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = audioState.sentencePreview.ifBlank { "Ready to narrate..." },
                    fontSize = 11.5.sp,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                IconButton(onClick = onPrevSentence, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous sentence", tint = palette.text, modifier = Modifier.size(19.dp))
                }

                Surface(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onTogglePlayPause),
                    shape = CircleShape,
                    color = palette.accent
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (audioState.isSynthesizing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(15.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(
                                imageVector = if (audioState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (audioState.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                IconButton(onClick = onNextSentence, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next sentence", tint = palette.text, modifier = Modifier.size(19.dp))
                }

                IconButton(onClick = onOpenVoiceSheet, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Tune, contentDescription = "Voices & audio settings", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                }

                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Stop immersion audio", tint = palette.secondaryText, modifier = Modifier.size(17.dp))
                }
            }
            if (!audioState.statusError.isNullOrBlank()) {
                Text(
                    text = audioState.statusError,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImmersionVoiceSettingsSheet(
    audioState: AudioPlaybackState,
    kokoroState: KokoroModelState,
    russianPiperState: RussianPiperPackState,
    palette: ReaderPalette,
    onSelectEngine: (ImmersionEngineMode) -> Unit,
    onSelectVoice: (KokoroVoice) -> Unit,
    onSelectRussianVoice: (RussianPiperVoice) -> Unit,
    onChangeSpeed: (Float) -> Unit,
    onToggleVocabPacing: (Boolean) -> Unit,
    onToggleMultiVoice: (Boolean) -> Unit,
    onCycleCharacterVoice: (speakerKey: String, displayName: String) -> Unit,
    onResetCharacterCast: () -> Unit,
    onDownloadKokoro: () -> Unit,
    onCancelKokoroDownload: () -> Unit,
    onDeleteKokoro: () -> Unit,
    onDownloadRussianVoice: (RussianPiperVoice) -> Unit,
    onCancelRussianDownload: () -> Unit,
    onDeleteRussianVoice: (RussianPiperVoice) -> Unit,
    onDismiss: () -> Unit
) {
    val isRussianBook = audioState.bookLanguage.equals("ru", ignoreCase = true)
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Headphones, contentDescription = null, tint = palette.accent, modifier = Modifier.size(21.dp))
                Column {
                    Text(
                        text = "Neural Immersion Reading",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.text
                    )
                    Text(
                        text = "Gapless offline stream · Lock-screen playback · EN & RU",
                        fontSize = 11.5.sp,
                        color = palette.secondaryText
                    )
                }
            }

            if (isRussianBook) {
                // Russian books: show Russian Piper VITS FP16 voices front and center
                RussianPiperVoicePackCard(
                    packState = russianPiperState,
                    selectedVoice = audioState.russianPiperVoice,
                    palette = palette,
                    onSelectVoice = onSelectRussianVoice,
                    onDownloadVoice = onDownloadRussianVoice,
                    onCancelDownload = onCancelRussianDownload,
                    onDeleteVoice = onDeleteRussianVoice
                )
            } else {
                // English books: show Kokoro-82M pack front and center
                KokoroVoicePackCard(
                    kokoroState = kokoroState,
                    palette = palette,
                    onDownload = onDownloadKokoro,
                    onCancel = onCancelKokoroDownload,
                    onDelete = onDeleteKokoro
                )
            }

            // Engine Mode Selector
            Text(text = "Narration Engine", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ImmersionEngineMode.entries.forEach { mode ->
                    FilterChip(
                        selected = audioState.engineMode == mode,
                        onClick = { onSelectEngine(mode) },
                        label = { Text(mode.label, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }

            if (!isRussianBook) {
                // English Voice Picker (11 Kokoro US/UK Neural Voices, also sets US/UK accent for System TTS)
                Text(
                    text = "English Voice & Accent (US / UK)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.text
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    KokoroVoice.entries.forEach { voice ->
                        FilterChip(
                            selected = audioState.kokoroVoice == voice,
                            onClick = { onSelectVoice(voice) },
                            label = { Text(voice.shortTag, fontSize = 11.5.sp) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.6f))

            // Speed Slider
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Narration Speed", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
                    Text(
                        text = String.format(Locale.US, "%.2fx", audioState.baseSpeed),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent
                    )
                }
                Slider(
                    value = audioState.baseSpeed,
                    onValueChange = onChangeSpeed,
                    valueRange = 0.70f..1.55f,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Vocab-Aware Pacing Switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Vocab-Aware Pacing",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.text
                    )
                    Text(
                        text = "Gently slows to 0.86x on sentences containing your saved or looked-up words so you absorb them naturally.",
                        fontSize = 12.sp,
                        color = palette.secondaryText
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = audioState.vocabAwarePacing,
                    onCheckedChange = onToggleVocabPacing
                )
            }

            HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.6f))

            // Multi-Voice Audiobook Casting (Kokoro-82M)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Multi-Voice Dialogue Casting",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.text
                        )
                    }
                    Text(
                        text = "Separates quoted dialogue from narration and assigns distinct Kokoro voices to characters automatically.",
                        fontSize = 12.sp,
                        color = palette.secondaryText
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = audioState.multiVoiceCasting,
                    onCheckedChange = onToggleMultiVoice
                )
            }

            if (audioState.multiVoiceCasting && !isRussianBook) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = palette.background.copy(alpha = 0.65f),
                    border = BorderStroke(0.75.dp, palette.cardBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Detected Cast (tap to switch voice)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.text
                            )
                            if (audioState.characterCast.any { it.isManual }) {
                                TextButton(
                                    onClick = onResetCharacterCast,
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text("Reset", fontSize = 11.5.sp)
                                }
                            }
                        }
                        if (audioState.characterCast.isEmpty()) {
                            Text(
                                text = "Narrator reads with ${audioState.kokoroVoice.shortTag}. Quoted dialogue auto-casts contrasting male/female voices, and Co-Reader characters appear here once detected.",
                                fontSize = 11.5.sp,
                                color = palette.secondaryText
                            )
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                audioState.characterCast.forEach { cast ->
                                    val v = KokoroVoice.fromSid(cast.voiceSid)
                                    Surface(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onCycleCharacterVoice(cast.speakerKey, cast.displayName) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (cast.isManual) palette.accent.copy(alpha = 0.16f) else palette.cardBg,
                                        border = BorderStroke(
                                            0.75.dp,
                                            if (cast.isManual) palette.accent else palette.cardBorder
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text(
                                                text = cast.displayName,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = palette.text
                                            )
                                            Text(
                                                text = "· ${v.displayName} (${v.accent})",
                                                fontSize = 11.sp,
                                                color = palette.accent
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun KokoroVoicePackCard(
    kokoroState: KokoroModelState,
    palette: ReaderPalette?,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val cardBg = palette?.background?.copy(alpha = 0.7f) ?: MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    val borderColor = palette?.cardBorder ?: MaterialTheme.colorScheme.outlineVariant
    val primaryText = palette?.text ?: MaterialTheme.colorScheme.onSurface
    val secondaryText = palette?.secondaryText ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accent = palette?.accent ?: MaterialTheme.colorScheme.primary

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        border = BorderStroke(0.75.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (kokoroState is KokoroModelState.Ready) Icons.Rounded.CheckCircle else Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = if (kokoroState is KokoroModelState.Ready) Color(0xFF4C9A6A) else accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Kokoro-82M Neural Voices (11 US/UK)",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryText
                    )
                    val subtitle = when (kokoroState) {
                        is KokoroModelState.Ready -> "Installed locally · 100% offline ONNX engine ready"
                        is KokoroModelState.Downloading -> kokoroState.detail
                        is KokoroModelState.Extracting -> kokoroState.detail
                        is KokoroModelState.Error -> kokoroState.message
                        KokoroModelState.NotDownloaded -> "One-time ${KokoroModelManager.APPROX_SIZE_LABEL} download · Natural studio voices on-device"
                    }
                    Text(
                        text = subtitle,
                        fontSize = 11.5.sp,
                        color = if (kokoroState is KokoroModelState.Error) MaterialTheme.colorScheme.error else secondaryText
                    )
                }
                Spacer(Modifier.width(10.dp))
                when (kokoroState) {
                    is KokoroModelState.Ready -> IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove voice pack",
                            tint = secondaryText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    is KokoroModelState.Downloading, is KokoroModelState.Extracting -> OutlinedButton(
                        onClick = onCancel,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(9.dp)
                    ) {
                        Text("Cancel", fontSize = 11.5.sp)
                    }
                    else -> Button(
                        onClick = onDownload,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Download", fontSize = 12.sp)
                    }
                }
            }

            val progressVal = when (kokoroState) {
                is KokoroModelState.Downloading -> kokoroState.progress
                is KokoroModelState.Extracting -> kokoroState.progress
                else -> null
            }
            if (progressVal != null) {
                LinearProgressIndicator(
                    progress = { progressVal.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = accent
                )
            }
        }
    }
}

@Composable
fun RussianPiperVoicePackCard(
    packState: RussianPiperPackState,
    selectedVoice: RussianPiperVoice?,
    palette: ReaderPalette?,
    onSelectVoice: (RussianPiperVoice) -> Unit,
    onDownloadVoice: (RussianPiperVoice) -> Unit,
    onCancelDownload: () -> Unit,
    onDeleteVoice: (RussianPiperVoice) -> Unit
) {
    val cardBg = palette?.background?.copy(alpha = 0.7f) ?: MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
    val borderColor = palette?.cardBorder ?: MaterialTheme.colorScheme.outlineVariant
    val primaryText = palette?.text ?: MaterialTheme.colorScheme.onSurface
    val secondaryText = palette?.secondaryText ?: MaterialTheme.colorScheme.onSurfaceVariant
    val accent = palette?.accent ?: MaterialTheme.colorScheme.primary

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        border = BorderStroke(0.75.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (packState.anyReady) Icons.Rounded.CheckCircle else Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = if (packState.anyReady) Color(0xFF4C9A6A) else accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Russian Offline Neural Voices (Piper FP32)",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryText
                    )
                    Text(
                        text = if (packState.readyVoices.size >= 2) {
                            "${packState.readyVoices.size} voices ready · Multi-Voice Russian dialogues active"
                        } else if (packState.anyReady) {
                            "100% offline with 97k 'ё' stress restoration · Add a 2nd voice for Multi-Voice dialogues"
                        } else {
                            "~64 MB per voice (full precision) · Gapless 22 kHz Russian narration with 'ё' restoration"
                        },
                        fontSize = 11.5.sp,
                        color = secondaryText
                    )
                }
            }

            RussianPiperVoice.entries.forEach { voice ->
                val vState = packState.voiceStates[voice] ?: RussianVoiceDownloadState.NotDownloaded
                val isSelected = selectedVoice == voice && vState is RussianVoiceDownloadState.Ready
                val isBusyOther = packState.activeDownloadVoice != null && packState.activeDownloadVoice != voice

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = vState is RussianVoiceDownloadState.Ready) {
                            onSelectVoice(voice)
                        },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) accent.copy(alpha = 0.14f) else (palette?.cardBg ?: MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        width = if (isSelected) 1.2.dp else 0.75.dp,
                        color = if (isSelected) accent else borderColor.copy(alpha = 0.7f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${voice.displayName} · ${voice.gender}",
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isSelected) accent else primaryText
                                    )
                                    if (isSelected) {
                                        Text(
                                            text = "Active",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = accent
                                        )
                                    }
                                }
                                val statusLine = when (vState) {
                                    is RussianVoiceDownloadState.Ready -> "${voice.styleLabel} · Installed offline"
                                    is RussianVoiceDownloadState.Downloading -> vState.detail
                                    is RussianVoiceDownloadState.Extracting -> vState.detail
                                    is RussianVoiceDownloadState.Error -> vState.message
                                    RussianVoiceDownloadState.NotDownloaded -> "${voice.styleLabel} · ${voice.approxSizeLabel}"
                                }
                                Text(
                                    text = statusLine,
                                    fontSize = 11.sp,
                                    color = if (vState is RussianVoiceDownloadState.Error) MaterialTheme.colorScheme.error else secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            when (vState) {
                                is RussianVoiceDownloadState.Ready -> IconButton(
                                    onClick = { onDeleteVoice(voice) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete ${voice.displayName}",
                                        tint = secondaryText,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                                is RussianVoiceDownloadState.Downloading, is RussianVoiceDownloadState.Extracting -> OutlinedButton(
                                    onClick = onCancelDownload,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text("Cancel", fontSize = 11.sp)
                                }
                                else -> Button(
                                    onClick = { onDownloadVoice(voice) },
                                    enabled = !isBusyOther,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(9.dp)
                                ) {
                                    Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Get", fontSize = 11.5.sp)
                                }
                            }
                        }

                        val prog = when (vState) {
                            is RussianVoiceDownloadState.Downloading -> vState.progress
                            is RussianVoiceDownloadState.Extracting -> vState.progress
                            else -> null
                        }
                        if (prog != null) {
                            LinearProgressIndicator(
                                progress = { prog.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = accent
                            )
                        }
                    }
                }
            }
        }
    }
}
