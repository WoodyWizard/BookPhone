package com.bookphone.app.data.parser

import java.util.Locale
import kotlin.math.abs

object MetadataNormalizer {

    private val whitespaceRegex = Regex("\\s+")
    private val seriesPrefixRegex = Regex("^(серия|цикл|series|book\\s+series)\\s*[:\\-]\\s*", RegexOption.IGNORE_CASE)
    private val fileSeriesRegex = Regex("^(.+?)\\s*-\\s*\\[(.+?)(?:\\s+#?(\\d+(?:\\.\\d+)?))?]\\s*-\\s*(.+)$")
    private val fileAuthorTitleRegex = Regex("^(.+?)\\s+-\\s+(.+)$")

    data class NormalizedAuthor(
        val displayName: String,
        val sortKey: String
    )

    fun normalizeAuthor(raw: String?): NormalizedAuthor {
        val cleaned = raw
            ?.replace('\u00A0', ' ')
            ?.replace(whitespaceRegex, " ")
            ?.trim()
            ?.trim(',', ';', '-', '|')
            ?: ""

        if (cleaned.isBlank() || cleaned.equals("unknown", ignoreCase = true) || cleaned.equals("неизвестен", ignoreCase = true)) {
            return NormalizedAuthor("Unknown Author", "ZZZ_Unknown Author")
        }

        // Take primary author if multiple are separated by semicolon or " / "
        val primary = cleaned
            .split(';', '/')
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?: cleaned

        // Handle "Lastname, Firstname Middle" -> "Firstname Middle Lastname"
        val normalized = if (primary.contains(',')) {
            val parts = primary.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size == 2 && parts[0].split(' ').size <= 2) {
                "${parts[1]} ${parts[0]}".replace(whitespaceRegex, " ").trim()
            } else {
                primary.replace(",", " ").replace(whitespaceRegex, " ").trim()
            }
        } else {
            primary
        }

        // Normalize initials spacing like "J.K. Rowling" -> "J. K. Rowling" or "Дж.К. Роулинг" -> "Дж. К. Роулинг"
        val spacedInitials = normalized
            .replace(Regex("([A-Za-zА-ЯЁа-яё])\\.([A-Za-zА-ЯЁа-яё])"), "$1. $2")
            .replace(whitespaceRegex, " ")
            .trim()

        val tokens = spacedInitials.split(' ').filter { it.isNotBlank() }
        val sortKey = if (tokens.size >= 2) {
            val last = tokens.last()
            val rest = tokens.dropLast(1).joinToString(" ")
            "$last $rest".lowercase(Locale.ROOT)
        } else {
            spacedInitials.lowercase(Locale.ROOT)
        }

        return NormalizedAuthor(
            displayName = spacedInitials,
            sortKey = sortKey
        )
    }

    fun normalizeSeries(raw: String?): String? {
        val cleaned = raw
            ?.replace('\u00A0', ' ')
            ?.replace(whitespaceRegex, " ")
            ?.trim()
            ?.replace(seriesPrefixRegex, "")
            ?.trim(' ', '.', ',', ';', '-', ':', '"', '«', '»')
            ?: return null
        return cleaned.takeIf { it.isNotBlank() && it.length <= 160 }
    }

    fun normalizeTitle(raw: String?, fallbackFileName: String): String {
        val cleaned = raw
            ?.replace('\u00A0', ' ')
            ?.replace(whitespaceRegex, " ")
            ?.trim()
        if (!cleaned.isNullOrBlank()) return cleaned
        return stripExtension(fallbackFileName)
            .replace('_', ' ')
            .replace(whitespaceRegex, " ")
            .trim()
            .ifBlank { fallbackFileName }
    }

    fun parseFallbackFromFileName(fileName: String): Triple<String?, String?, Pair<String?, Float?>> {
        val base = stripExtension(fileName).replace('_', ' ').trim()
        fileSeriesRegex.matchEntire(base)?.let { m ->
            val author = m.groupValues[1].trim().takeIf { it.isNotBlank() }
            val series = m.groupValues[2].trim().takeIf { it.isNotBlank() }
            val index = m.groupValues[3].toFloatOrNull()
            val title = m.groupValues[4].trim().takeIf { it.isNotBlank() }
            return Triple(title, author, series to index)
        }
        fileAuthorTitleRegex.matchEntire(base)?.let { m ->
            val left = m.groupValues[1].trim()
            val right = m.groupValues[2].trim()
            if (left.length in 3..50 && right.isNotBlank()) {
                return Triple(right, left, null to null)
            }
        }
        return Triple(base.ifBlank { fileName }, null, null to null)
    }

    fun detectLanguage(metadataLang: String?, sampleText: String): String {
        val meta = metadataLang?.trim()?.lowercase(Locale.ROOT)?.substringBefore('-')?.substringBefore('_')
        if (meta in setOf("en", "eng", "english")) return "en"
        if (meta in setOf("ru", "rus", "russian")) return "ru"
        if (!meta.isNullOrBlank() && meta.length == 2 && meta.all { it.isLetter() }) return meta

        var latin = 0
        var cyrillic = 0
        for (ch in sampleText) {
            when (ch) {
                in 'A'..'Z', in 'a'..'z' -> latin++
                in 'А'..'Я', in 'а'..'я', 'Ё', 'ё' -> cyrillic++
            }
        }
        val total = latin + cyrillic
        if (total < 12) return "unknown"
        return when {
            latin.toFloat() / total >= 0.65f -> "en"
            cyrillic.toFloat() / total >= 0.55f -> "ru"
            else -> "unknown"
        }
    }

    fun computeColorSeed(title: String, author: String, series: String?): Int {
        val key = (series?.takeIf { it.isNotBlank() } ?: "$author|$title").lowercase(Locale.ROOT)
        return abs(key.hashCode()) % 12
    }

    fun stripExtension(fileName: String): String {
        val lower = fileName.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(".fb2.zip") -> fileName.dropLast(8)
            else -> fileName.substringBeforeLast('.', fileName)
        }
    }

    fun buildFtsQuery(rawQuery: String): String {
        val tokens = rawQuery
            .trim()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return ""
        return tokens.joinToString(" ") { "$it*" }
    }
}
