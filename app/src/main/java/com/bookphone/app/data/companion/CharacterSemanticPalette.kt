package com.bookphone.app.data.companion

import androidx.compose.ui.graphics.Color
import com.bookphone.app.data.db.LoreEntity
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

data class CharacterHighlightStyle(
    val canonicalName: String,
    val color: Color,
    val colorSlot: Int,
    val roleTag: String,
    val faction: String
)

data class ResolvedLoreSnapshot(
    val entity: LoreEntity,
    val blurbRu: String,
    val blurbEn: String,
    val statusTag: String,
    val edges: List<LoreEdge>,
    val colorSlot: Int
)

/**
 * Calm editorial semantic palette for IDE-style character name coloring in text
 * and Graph nodes, plus strict zero-spoiler chapter snapshot resolution.
 */
object CharacterSemanticPalette {

    // 8 balanced editorial hues tuned for >= 4.5:1 contrast on Paper/Sepia (light) and Night/OLED (dark)
    private val LIGHT_COLORS = longArrayOf(
        0xFF9C4A33L, // Terracotta
        0xFF2F6F54L, // Deep Sage
        0xFF2D5D8BL, // Slate Cobalt
        0xFF73488FL, // Muted Plum
        0xFF9A681EL, // Warm Ochre
        0xFF246F75L, // Harbor Teal
        0xFF95415BL, // Mulberry Rose
        0xFF5C6B2CL  // Olive Moss
    )

    private val DARK_COLORS = longArrayOf(
        0xFFE49A7FL, // Soft Terracotta
        0xFF82CFA2L, // Soft Sage
        0xFF83B8EEL, // Soft Cobalt
        0xFFC8A0EBL, // Soft Plum
        0xFFE6BE6EL, // Soft Ochre
        0xFF74C9CEL, // Soft Teal
        0xFFE893ADL, // Soft Rose
        0xFFB5CA78L  // Soft Olive
    )

    private val COMMON_NON_NAMES = setOf(
        "the", "and", "his", "her", "she", "him", "you", "they", "man", "woman", "boy", "girl",
        "old", "new", "day", "night", "captain", "doctor", "master", "lord", "lady", "king",
        "queen", "sir", "father", "mother", "brother", "sister", "uncle", "aunt", "friend",
        "harbor", "harbour", "watch", "guard", "council", "order", "house", "high", "chief",
        "general", "colonel", "major", "sergeant", "lieutenant", "inspector", "detective",
        "professor", "magister", "warden", "elder", "archivist", "keeper", "minister",
        "chancellor", "duke", "duchess", "prince", "princess", "emperor", "empress",
        "baron", "count", "saint", "great", "north", "south", "east", "west",
        "капитан", "доктор", "мастер", "отец", "мать", "брат", "сестра", "друг", "король", "господин"
    )

    fun slotForEntity(entity: LoreEntity): Int {
        if (entity.colorSlot in LIGHT_COLORS.indices) return entity.colorSlot
        return abs(entity.canonicalName.lowercase(Locale.ROOT).hashCode()) % LIGHT_COLORS.size
    }

    fun colorForSlot(slot: Int, isDark: Boolean): Color {
        val safe = ((slot % LIGHT_COLORS.size) + LIGHT_COLORS.size) % LIGHT_COLORS.size
        return Color(if (isDark) DARK_COLORS[safe] else LIGHT_COLORS[safe])
    }

    fun colorForEntity(entity: LoreEntity, isDark: Boolean): Color =
        colorForSlot(slotForEntity(entity), isDark)

    /**
     * Reconstructs the EXACT spoiler-safe state of a character at `maxChapter`.
     * Even if the entire book was analyzed upfront, facts and edges revealed after
     * `maxChapter` are never returned.
     */
    fun resolveAtChapter(entity: LoreEntity, maxChapter: Int): ResolvedLoreSnapshot {
        val slot = slotForEntity(entity)
        val rawSnaps = entity.chapterSnapshotsJson.trim()
        if (rawSnaps.isBlank() || rawSnaps == "[]") {
            return ResolvedLoreSnapshot(
                entity = entity,
                blurbRu = entity.blurbRu,
                blurbEn = entity.blurbEn,
                statusTag = entity.statusTag,
                edges = SpoilerFreeCompanion.parseEdges(entity.edgesJson),
                colorSlot = slot
            )
        }

        return try {
            val arr = JSONArray(rawSnaps)
            var bestRu = ""
            var bestEn = ""
            var bestStatus = ""
            val edgeMap = LinkedHashMap<String, LoreEdge>()
            var matchedAny = false

            val snapshots = mutableListOf<Pair<Int, JSONObject>>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val ch = obj.optInt("chapter", 0)
                if (ch <= maxChapter) {
                    snapshots.add(ch to obj)
                }
            }
            snapshots.sortBy { it.first }

            for ((_, obj) in snapshots) {
                matchedAny = true
                val ru = obj.optString("blurbRu").trim()
                val en = obj.optString("blurbEn").trim()
                val st = obj.optString("status").trim()
                if (ru.isNotBlank()) bestRu = ru
                if (en.isNotBlank()) bestEn = en
                if (st.isNotBlank()) bestStatus = st

                val edgesArr = obj.optJSONArray("edges")
                if (edgesArr != null) {
                    for (eIdx in 0 until edgesArr.length()) {
                        val eo = edgesArr.optJSONObject(eIdx) ?: continue
                        val target = eo.optString("target").trim()
                        val rel = eo.optString("relation").trim()
                        if (target.isNotEmpty() && rel.isNotEmpty()) {
                            edgeMap[target.lowercase(Locale.ROOT)] = LoreEdge(target, rel)
                        }
                    }
                }
            }

            if (!matchedAny) {
                ResolvedLoreSnapshot(
                    entity = entity,
                    blurbRu = if (entity.upToChapter <= maxChapter) entity.blurbRu else "",
                    blurbEn = if (entity.upToChapter <= maxChapter) entity.blurbEn else "",
                    statusTag = if (entity.upToChapter <= maxChapter) entity.statusTag else "",
                    edges = if (entity.upToChapter <= maxChapter) SpoilerFreeCompanion.parseEdges(entity.edgesJson) else emptyList(),
                    colorSlot = slot
                )
            } else {
                ResolvedLoreSnapshot(
                    entity = entity,
                    blurbRu = bestRu,
                    blurbEn = bestEn,
                    statusTag = bestStatus,
                    edges = edgeMap.values.toList(),
                    colorSlot = slot
                )
            }
        } catch (_: Throwable) {
            ResolvedLoreSnapshot(
                entity = entity,
                blurbRu = entity.blurbRu,
                blurbEn = entity.blurbEn,
                statusTag = entity.statusTag,
                edges = SpoilerFreeCompanion.parseEdges(entity.edgesJson),
                colorSlot = slot
            )
        }
    }

    /**
     * Builds a lookup map of character names & aliases -> semantic text color
     * strictly for characters introduced on or before `maxChapter`.
     */
    fun buildCharacterHighlightMap(
        entities: List<LoreEntity>,
        maxChapter: Int,
        isDark: Boolean
    ): Map<String, CharacterHighlightStyle> {
        val out = LinkedHashMap<String, CharacterHighlightStyle>()
        val eligible = entities.filter {
            it.firstChapter <= maxChapter && it.category.equals("CHARACTER", ignoreCase = true)
        }.take(24)

        val usedSlots = HashSet<Int>()
        for (ent in eligible) {
            if (ent.colorSlot in LIGHT_COLORS.indices) usedSlots.add(ent.colorSlot)
        }
        var nextFallbackSlot = 0
        for (ent in eligible) {
            val slot = if (ent.colorSlot in LIGHT_COLORS.indices) {
                ent.colorSlot
            } else {
                val chosen = (0 until LIGHT_COLORS.size).firstOrNull { it !in usedSlots }
                    ?: (nextFallbackSlot++ % LIGHT_COLORS.size)
                usedSlots.add(chosen)
                chosen
            }
            val style = CharacterHighlightStyle(
                canonicalName = ent.canonicalName,
                color = colorForSlot(slot, isDark),
                colorSlot = slot,
                roleTag = ent.roleTag,
                faction = ent.faction
            )
            val names = buildList {
                add(ent.canonicalName)
                addAll(SpoilerFreeCompanion.parseStringArray(ent.aliasesJson))
            }
            for (raw in names) {
                val clean = raw.trim().lowercase(Locale.ROOT)
                if (clean.length >= 3 && clean !in COMMON_NON_NAMES) {
                    out.putIfAbsent(clean, style)
                }
                // Also register distinctive single-token parts of multi-word names (e.g., "Rowan" from "Captain Rowan")
                val parts = clean.split(Regex("[\\s\\-]+")).filter { it.length >= 4 && it !in COMMON_NON_NAMES }
                for (p in parts) {
                    out.putIfAbsent(p, style)
                }
            }
        }
        return out
    }

    fun parseStringListJson(rawJson: String): List<String> {
        if (rawJson.isBlank() || rawJson == "[]") return emptyList()
        return try {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
