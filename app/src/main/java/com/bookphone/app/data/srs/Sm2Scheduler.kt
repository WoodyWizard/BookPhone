package com.bookphone.app.data.srs

import com.bookphone.app.data.db.VocabCardEntity
import kotlin.math.max
import kotlin.math.roundToInt

enum class ReviewGrade(val quality: Int, val label: String) {
    AGAIN(1, "Again"),
    HARD(3, "Hard"),
    GOOD(4, "Good"),
    EASY(5, "Easy")
}

object Sm2Scheduler {

    private const val DAY_MS = 24L * 60L * 60L * 1000L
    private const val TEN_MINUTES_MS = 10L * 60L * 1000L

    fun schedule(
        card: VocabCardEntity,
        grade: ReviewGrade,
        nowMillis: Long = System.currentTimeMillis()
    ): VocabCardEntity {
        val q = grade.quality
        var ef = card.easeFactor
        var reps = card.repetitions
        var interval = card.intervalDays
        var lapses = card.lapses

        if (grade == ReviewGrade.AGAIN) {
            reps = 0
            interval = 0
            lapses += 1
            ef = max(1.3f, ef - 0.20f)
            return card.copy(
                repetitions = reps,
                intervalDays = interval,
                easeFactor = ef,
                lapses = lapses,
                lastReviewedAt = nowMillis,
                nextReviewAt = nowMillis + TEN_MINUTES_MS
            )
        }

        // Standard SM-2 ease factor adjustment
        val delta = 0.1f - (5 - q) * (0.08f + (5 - q) * 0.02f)
        ef = max(1.3f, ef + delta)

        interval = when (reps) {
            0 -> if (grade == ReviewGrade.EASY) 4 else 1
            1 -> if (grade == ReviewGrade.EASY) 8 else if (grade == ReviewGrade.HARD) 3 else 6
            else -> {
                val mult = when (grade) {
                    ReviewGrade.HARD -> 1.2f
                    ReviewGrade.GOOD -> ef
                    ReviewGrade.EASY -> ef * 1.3f
                    ReviewGrade.AGAIN -> 1f
                }
                max(interval + 1, (interval * mult).roundToInt())
            }
        }
        reps += 1

        return card.copy(
            repetitions = reps,
            intervalDays = interval,
            easeFactor = ef,
            lapses = lapses,
            lastReviewedAt = nowMillis,
            nextReviewAt = nowMillis + interval * DAY_MS
        )
    }

    fun previewNextIntervalLabel(card: VocabCardEntity, grade: ReviewGrade): String {
        val next = schedule(card, grade, nowMillis = 0L)
        if (grade == ReviewGrade.AGAIN || next.intervalDays == 0) return "10m"
        val days = next.intervalDays
        return when {
            days == 1 -> "1d"
            days < 30 -> "${days}d"
            days < 365 -> "${(days / 30.0).roundToInt()}mo"
            else -> "${(days / 365.0).roundToInt()}y"
        }
    }
}
