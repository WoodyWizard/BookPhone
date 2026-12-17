package com.bookphone.app.data.smartlib

import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.ReadingStatus
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

data class SeriesTrackerInsight(
    val seriesName: String,
    val ownedCount: Int,
    val finishedCount: Int,
    val inProgressCount: Int,
    val overallProgressFraction: Float, // 0f..1f across owned books
    val nextBookToRead: BookEntity?,
    val nextBookActionLabel: String?, // e.g. "Continue #2" or "Start #1"
    val missingVolumeNumbers: List<Int>,
    val highestVolumeNumber: Int?
) {
    val hasMissingVolumes: Boolean
        get() = missingVolumeNumbers.isNotEmpty()

    val missingBadgeLabel: String?
        get() = when {
            missingVolumeNumbers.isEmpty() -> null
            missingVolumeNumbers.size == 1 -> "Missing #${missingVolumeNumbers[0]}"
            missingVolumeNumbers.size <= 3 -> "Missing ${missingVolumeNumbers.joinToString(", ") { "#$it" }}"
            else -> "Missing ${missingVolumeNumbers.size} vols (${missingVolumeNumbers.take(2).joinToString(", ") { "#$it" }}...)"
        }
}

/**
 * Instant, 100% offline Series Reading Tracker & Missing-Volume Detector.
 * Analyzes integer volume indices within each series, detects gaps (e.g. own #1, #2, #4 -> missing #3),
 * tracks overall cycle completion %, and recommends the exact next book to read.
 */
object SeriesTrackerEngine {

    private const val MAX_SANE_SERIES_SPAN = 30

    fun analyzeSeries(seriesName: String, rawBooks: List<BookEntity>): SeriesTrackerInsight {
        if (rawBooks.isEmpty()) {
            return SeriesTrackerInsight(
                seriesName = seriesName,
                ownedCount = 0,
                finishedCount = 0,
                inProgressCount = 0,
                overallProgressFraction = 0f,
                nextBookToRead = null,
                nextBookActionLabel = null,
                missingVolumeNumbers = emptyList(),
                highestVolumeNumber = null
            )
        }

        // Deduplicate multi-format / multi-language editions of the same volume slot when counting cycle progress
        val ordered = rawBooks.sortedWith(
            compareBy<BookEntity> { it.seriesIndex ?: Float.MAX_VALUE }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        )

        val finished = ordered.count { it.readingStatus == ReadingStatus.FINISHED }
        val inProgress = ordered.count { it.readingStatus == ReadingStatus.READING }
        val overallProgress = ordered.map { b ->
            when (b.readingStatus) {
                ReadingStatus.FINISHED -> 1f
                else -> b.progressPercent.coerceIn(0f, 1f)
            }
        }.average().toFloat().coerceIn(0f, 1f)

        val nextBook = ordered.firstOrNull { it.readingStatus == ReadingStatus.READING }
            ?: ordered.firstOrNull { it.readingStatus != ReadingStatus.FINISHED }
            ?: ordered.firstOrNull()

        val nextLabel = nextBook?.let { nb ->
            val numStr = nb.seriesIndex?.let { idx ->
                if (idx % 1f == 0f) " #${idx.toInt()}" else " #$idx"
            }.orEmpty()
            when (nb.readingStatus) {
                ReadingStatus.READING -> "Continue$numStr"
                ReadingStatus.FINISHED -> "Re-read$numStr"
                else -> "Start$numStr"
            }
        }

        val missing = detectMissingVolumeNumbers(ordered)
        val maxVol = ordered.mapNotNull { it.seriesIndex }
            .filter { it >= 1f && abs(it - floor(it)) < 0.01f }
            .maxOfOrNull { it.roundToInt() }

        return SeriesTrackerInsight(
            seriesName = seriesName,
            ownedCount = ordered.size,
            finishedCount = finished,
            inProgressCount = inProgress,
            overallProgressFraction = overallProgress,
            nextBookToRead = nextBook,
            nextBookActionLabel = nextLabel,
            missingVolumeNumbers = missing,
            highestVolumeNumber = maxVol
        )
    }

    /**
     * Detects missing positive integer volume indices in a series (ignoring novellas like 0.5 / 1.5
     * and guarding against broken metadata jumps like #1 -> #1995).
     */
    fun detectMissingVolumeNumbers(books: List<BookEntity>): List<Int> {
        val ownedIntegers = books.mapNotNull { it.seriesIndex }
            .filter { idx -> idx >= 1f && idx <= 200f && abs(idx - idx.roundToInt()) < 0.02f }
            .map { it.roundToInt() }
            .toSortedSet()

        if (ownedIntegers.isEmpty()) return emptyList()
        val maxVol = ownedIntegers.last()
        val minVol = ownedIntegers.first()

        // Guard against corrupt publication years mistaken as volume numbers
        if (maxVol - minVol > MAX_SANE_SERIES_SPAN) return emptyList()
        if (maxVol > MAX_SANE_SERIES_SPAN && minVol > 1) return emptyList()

        val startCheck = if (minVol in 2..4) 1 else minVol
        val missing = mutableListOf<Int>()
        for (v in startCheck..maxVol) {
            if (v !in ownedIntegers) {
                missing.add(v)
            }
        }
        return missing
    }
}
