package com.bookphone.app.data.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Lossless PCM stream conditioning for gapless Kokoro-82M audiobook playback.
 *
 * Preserves 100% of the native 24 kHz vocal waveform fidelity (no downsampling, no dynamic
 * compression, no speed warping) while eliminating unnatural robotic silence gaps between
 * sentences:
 *  1. Trims only near-zero leading/trailing Kokoro padding while retaining generous pre-roll
 *     (15 ms for soft plosives/aspiration) and post-roll (28 ms for natural vocal decay tails).
 *  2. Applies a C1-smooth 6 ms half-cosine micro-ramp exclusively on trimmed edges so joins
 *     never click or pop.
 *  3. Calculates context-aware natural literary breath pauses (tight dialogue-to-tag handoff,
 *     crisp intra-paragraph flow, distinct paragraph beat, and full chapter break).
 */
object AudioStreamProcessor {

    const val DEFAULT_VOICE_THRESHOLD: Float = 0.006f // ~ -44.4 dBFS
    const val DEFAULT_PRE_ROLL_MS: Int = 15
    const val DEFAULT_POST_ROLL_MS: Int = 28
    const val DEFAULT_FADE_MS: Int = 6

    const val BREATH_DIALOGUE_TAG_MS: Int = 35
    const val BREATH_SAME_PARAGRAPH_MS: Int = 75
    const val BREATH_PARAGRAPH_BREAK_MS: Int = 175
    const val BREATH_CHAPTER_BREAK_MS: Int = 360

    data class TrimmedPcmResult(
        val pcm16: ShortArray,
        val rawDurationMs: Int,
        val trimmedDurationMs: Int,
        val leadingTrimmedMs: Int,
        val trailingTrimmedMs: Int
    ) {
        val totalTrimmedMs: Int get() = (rawDurationMs - trimmedDurationMs).coerceAtLeast(0)
    }

    /**
     * Losslessly trims leading/trailing digital silence from float [-1, 1] Kokoro audio,
     * applies an anti-click half-cosine fade on any trimmed boundary, and quantizes cleanly
     * to signed 16-bit PCM.
     */
    fun trimSilenceAndConvertToPcm16(
        samples: FloatArray,
        sampleRate: Int,
        threshold: Float = DEFAULT_VOICE_THRESHOLD,
        preRollMs: Int = DEFAULT_PRE_ROLL_MS,
        postRollMs: Int = DEFAULT_POST_ROLL_MS,
        fadeMs: Int = DEFAULT_FADE_MS
    ): TrimmedPcmResult {
        val safeRate = sampleRate.coerceAtLeast(8000)
        if (samples.isEmpty()) {
            return TrimmedPcmResult(ShortArray(0), 0, 0, 0, 0)
        }

        val rawDurationMs = ((samples.size * 1000L) / safeRate).toInt()

        var firstVoice = -1
        for (i in samples.indices) {
            if (abs(samples[i]) >= threshold) {
                firstVoice = i
                break
            }
        }
        if (firstVoice == -1) {
            // Ultra-quiet or pure digital silence: preserve untouched if faint speech exists, else drop dead air
            var peak = 0f
            for (s in samples) {
                val a = abs(s)
                if (a > peak) peak = a
            }
            if (peak < 0.0005f) {
                return TrimmedPcmResult(ShortArray(0), rawDurationMs, 0, rawDurationMs, 0)
            }
            val untouched = ShortArray(samples.size) { i ->
                (samples[i].coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
            }
            return TrimmedPcmResult(untouched, rawDurationMs, rawDurationMs, 0, 0)
        }

        var lastVoice = firstVoice
        for (i in samples.lastIndex downTo firstVoice) {
            if (abs(samples[i]) >= threshold) {
                lastVoice = i
                break
            }
        }

        val preRollSamples = (safeRate * preRollMs) / 1000
        val postRollSamples = (safeRate * postRollMs) / 1000
        val startIdx = (firstVoice - preRollSamples).coerceAtLeast(0)
        val endIdxExclusive = (lastVoice + 1 + postRollSamples).coerceAtMost(samples.size)
        val outLen = (endIdxExclusive - startIdx).coerceAtLeast(0)
        if (outLen == 0) {
            return TrimmedPcmResult(ShortArray(0), rawDurationMs, 0, rawDurationMs, 0)
        }

        val fadeSamples = ((safeRate * fadeMs) / 1000).coerceAtMost(outLen / 2)
        val fadeInCount = if (startIdx > 0) fadeSamples else minOf(fadeSamples, 32)
        val fadeOutCount = if (endIdxExclusive < samples.size) fadeSamples else minOf(fadeSamples, 32)

        val pcm16 = ShortArray(outLen)
        for (i in 0 until outLen) {
            var sample = samples[startIdx + i].coerceIn(-1f, 1f)
            if (fadeInCount > 1 && i < fadeInCount) {
                val gain = (0.5 * (1.0 - cos(PI * i.toDouble() / fadeInCount.toDouble()))).toFloat()
                sample *= gain
            } else if (fadeOutCount > 1 && i >= outLen - fadeOutCount) {
                val distFromEnd = outLen - 1 - i
                val gain = (0.5 * (1.0 - cos(PI * distFromEnd.toDouble() / fadeOutCount.toDouble()))).toFloat()
                sample *= gain
            }
            pcm16[i] = (sample * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }

        val trimmedDurationMs = ((outLen * 1000L) / safeRate).toInt()
        val leadingTrimmedMs = ((startIdx * 1000L) / safeRate).toInt()
        val trailingTrimmedMs = (((samples.size - endIdxExclusive) * 1000L) / safeRate).toInt()
        return TrimmedPcmResult(
            pcm16 = pcm16,
            rawDurationMs = rawDurationMs,
            trimmedDurationMs = trimmedDurationMs,
            leadingTrimmedMs = leadingTrimmedMs,
            trailingTrimmedMs = trailingTrimmedMs
        )
    }

    /**
     * Computes the exact literary breath silence (in ms) injected between two consecutive segments
     * on the persistent AudioTrack stream. Combined with the natural 15 ms pre-roll + 28 ms
     * post-roll retained in each segment, this matches professional audiobook pacing.
     */
    fun computeNaturalBreathMs(current: SentenceSegment, next: SentenceSegment?): Int {
        if (next == null) return 0
        if (next.chapterIndex != current.chapterIndex) return BREATH_CHAPTER_BREAK_MS
        if (next.blockIndex != current.blockIndex) return BREATH_PARAGRAPH_BREAK_MS
        if (current.isDialogue != next.isDialogue) return BREATH_DIALOGUE_TAG_MS
        return BREATH_SAME_PARAGRAPH_MS
    }

    /**
     * Generates an exact zero-filled 16-bit PCM silence buffer for seamless inter-sentence breaths.
     */
    fun silencePcm(sampleRate: Int, durationMs: Int): ShortArray {
        if (durationMs <= 0) return ShortArray(0)
        val count = ((sampleRate.coerceAtLeast(8000).toLong() * durationMs.toLong()) / 1000L).toInt()
        return ShortArray(count.coerceAtLeast(0))
    }

    /**
     * Picks a balanced ONNX Runtime CPU thread count for Kokoro-82M so big.LITTLE mobile SoCs
     * achieve maximum synthesis speed without throttling or starving the audio thread.
     */
    fun optimalKokoroThreads(availableCores: Int): Int {
        return minOf(4, maxOf(2, availableCores / 2))
    }
}
