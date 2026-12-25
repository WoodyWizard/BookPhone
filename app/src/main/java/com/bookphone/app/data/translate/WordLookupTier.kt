package com.bookphone.app.data.translate

import androidx.compose.ui.graphics.Color

/**
 * RPG-inspired rarity tiers for repeated word lookups (1..50+ taps),
 * carefully tuned with calm editorial hues so repeated words stand out
 * without fatiguing the eyes during long reading sessions.
 */
enum class WordLookupTier(
    val label: String,
    val minTaps: Int,
    val lightInkHex: Long,
    val darkInkHex: Long,
    val tintAlphaLight: Float,
    val tintAlphaDark: Float
) {
    COMMON(
        label = "Common",
        minTaps = 1,
        lightInkHex = 0xFF8E8276L,
        darkInkHex = 0xFF9A9288L,
        tintAlphaLight = 0.04f,
        tintAlphaDark = 0.05f
    ),
    UNCOMMON(
        label = "Uncommon",
        minTaps = 2,
        lightInkHex = 0xFF3E7B56L,
        darkInkHex = 0xFF77C192L,
        tintAlphaLight = 0.07f,
        tintAlphaDark = 0.09f
    ),
    RARE(
        label = "Rare",
        minTaps = 4,
        lightInkHex = 0xFF34689EL,
        darkInkHex = 0xFF72A9E8L,
        tintAlphaLight = 0.09f,
        tintAlphaDark = 0.11f
    ),
    EPIC(
        label = "Epic",
        minTaps = 7,
        lightInkHex = 0xFF764D9CL,
        darkInkHex = 0xFFB88EE6L,
        tintAlphaLight = 0.10f,
        tintAlphaDark = 0.13f
    ),
    LEGENDARY(
        label = "Legendary",
        minTaps = 12,
        lightInkHex = 0xFFB37618L,
        darkInkHex = 0xFFE8B554L,
        tintAlphaLight = 0.12f,
        tintAlphaDark = 0.15f
    ),
    MYTHIC(
        label = "Mythic",
        minTaps = 25,
        lightInkHex = 0xFFA84049L,
        darkInkHex = 0xFFEA7A83L,
        tintAlphaLight = 0.13f,
        tintAlphaDark = 0.16f
    );

    fun accentColor(isDark: Boolean): Color = Color(if (isDark) darkInkHex else lightInkHex)

    fun softTintColor(isDark: Boolean): Color {
        val alpha = if (isDark) tintAlphaDark else tintAlphaLight
        return accentColor(isDark).copy(alpha = alpha)
    }

    companion object {
        fun fromLookupCount(lookupCount: Int): WordLookupTier {
            return when {
                lookupCount >= MYTHIC.minTaps -> MYTHIC
                lookupCount >= LEGENDARY.minTaps -> LEGENDARY
                lookupCount >= EPIC.minTaps -> EPIC
                lookupCount >= RARE.minTaps -> RARE
                lookupCount >= UNCOMMON.minTaps -> UNCOMMON
                else -> COMMON
            }
        }
    }
}

data class WordMemoryEntry(
    val level: WordMemoryLevel,
    val lookupCount: Int = 1
) {
    val tier: WordLookupTier
        get() = WordLookupTier.fromLookupCount(lookupCount.coerceAtLeast(1))
}
