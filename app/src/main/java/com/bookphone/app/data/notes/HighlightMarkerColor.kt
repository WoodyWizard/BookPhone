package com.bookphone.app.data.notes

import androidx.compose.ui.graphics.Color

/**
 * 4 soft editorial highlighter markers tuned for both Warm Paper / Sepia light themes
 * and Night / OLED dark themes without eye fatigue.
 */
enum class HighlightMarkerColor(
    val key: String,
    val label: String,
    val shortLabel: String,
    val swatchHex: Long,
    val ribbonHex: Long,
    val lightFillHex: Long,
    val darkFillHex: Long,
    val markdownTag: String
) {
    AMBER(
        key = "amber",
        label = "Warm Amber",
        shortLabel = "Amber",
        swatchHex = 0xFFE2A83B,
        ribbonHex = 0xFFD08C1E,
        lightFillHex = 0x2AE2A83B,
        darkFillHex = 0x2EE2A83B,
        markdownTag = "Amber"
    ),
    SAGE(
        key = "sage",
        label = "Soft Sage",
        shortLabel = "Sage",
        swatchHex = 0xFF6BA681,
        ribbonHex = 0xFF4A8C64,
        lightFillHex = 0x266BA681,
        darkFillHex = 0x2C6BA681,
        markdownTag = "Sage"
    ),
    SKY(
        key = "sky",
        label = "Slate Sky",
        shortLabel = "Sky",
        swatchHex = 0xFF6092C8,
        ribbonHex = 0xFF4577B0,
        lightFillHex = 0x266092C8,
        darkFillHex = 0x2C6092C8,
        markdownTag = "Sky"
    ),
    ROSE(
        key = "rose",
        label = "Dusty Rose",
        shortLabel = "Rose",
        swatchHex = 0xFFD47A8A,
        ribbonHex = 0xFFBC5C6E,
        lightFillHex = 0x26D47A8A,
        darkFillHex = 0x2CD47A8A,
        markdownTag = "Rose"
    );

    val swatchColor: Color get() = Color(swatchHex)
    val ribbonColor: Color get() = Color(ribbonHex)
    fun fillColor(isDark: Boolean): Color = Color(if (isDark) darkFillHex else lightFillHex)

    companion object {
        fun fromKey(key: String?): HighlightMarkerColor =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: AMBER
    }
}
