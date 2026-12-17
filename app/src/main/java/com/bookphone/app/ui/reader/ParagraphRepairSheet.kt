package com.bookphone.app.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bookphone.app.data.translate.ParagraphRepairPreset
import com.bookphone.app.ui.theme.LiterataFontFamily
import com.bookphone.app.ui.theme.ReaderPalette

data class ParagraphRepairTarget(
    val chapterIndex: Int,
    val blockIndex: Int,
    val originalBeforeEdit: String,
    val currentText: String,
    val sourceText: String?,
    val hasSavedEdit: Boolean
)

@Composable
fun ParagraphRepairSheet(
    target: ParagraphRepairTarget,
    palette: ReaderPalette,
    isAiRepairing: Boolean,
    errorMessage: String?,
    onRepairWithAi: (ParagraphRepairPreset, String) -> Unit,
    onSaveManual: (String) -> Unit,
    onRestoreOriginal: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedPreset by remember(target.blockIndex) { mutableStateOf(ParagraphRepairPreset.NATURAL) }
    var customNote by remember(target.blockIndex) { mutableStateOf("") }
    var editableText by remember(target.chapterIndex, target.blockIndex, target.currentText) {
        mutableStateOf(target.currentText)
    }

    LaunchedEffect(target.currentText) {
        editableText = target.currentText
    }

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
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Refine Single Paragraph",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.text
                    )
                    Text(
                        text = "Re-translate with AI or hand-edit just this paragraph",
                        fontSize = 11.5.sp,
                        color = palette.secondaryText
                    )
                }
            }

            if (!target.sourceText.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.background.copy(alpha = 0.72f),
                    border = BorderStroke(0.75.dp, palette.accent.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "ORIGINAL SOURCE PARAGRAPH",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = target.sourceText,
                            fontFamily = LiterataFontFamily,
                            fontStyle = FontStyle.Italic,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            color = palette.text
                        )
                    }
                }
            }

            // AI Re-translate / Refine controls (2x2 clean grid so all 4 presets are visible without clipping)
            Text(
                text = "Quick AI Refine",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.text
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ParagraphRepairPreset.entries.chunked(2).forEach { rowPresets ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowPresets.forEach { preset ->
                            val selected = selectedPreset == preset
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { selectedPreset = preset },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) palette.accent.copy(alpha = 0.16f) else palette.background.copy(alpha = 0.55f),
                                border = BorderStroke(
                                    width = if (selected) 1.25.dp else 0.75.dp,
                                    color = if (selected) palette.accent else palette.cardBorder
                                )
                            ) {
                                Text(
                                    text = preset.label,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) palette.accent else palette.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = customNote,
                onValueChange = { customNote = it },
                label = { Text("Optional instruction (e.g. fix idiom, softer tone)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = { onRepairWithAi(selectedPreset, customNote) },
                enabled = !isAiRepairing,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                if (isAiRepairing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Refining this paragraph...")
                } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Re-generate This Paragraph (AI)")
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }

            HorizontalDivider(color = palette.cardBorder.copy(alpha = 0.6f))

            // Manual Edit section (works 100% offline!)
            Text(
                text = "Edit Paragraph Text Directly (Offline)",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.text
            )

            OutlinedTextField(
                value = editableText,
                onValueChange = { editableText = it },
                minLines = 3,
                maxLines = 8,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (target.hasSavedEdit) {
                    OutlinedButton(
                        onClick = onRestoreOriginal,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Restore", fontSize = 13.sp)
                    }
                }
                Button(
                    onClick = {
                        if (editableText.isNotBlank()) onSaveManual(editableText)
                    },
                    enabled = editableText.isNotBlank() && editableText.trim() != target.currentText.trim(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Save Edit", fontSize = 13.sp)
                }
            }
        }
    }
}
