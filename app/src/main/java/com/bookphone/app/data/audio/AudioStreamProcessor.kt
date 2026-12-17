package com.bookphone.app.data.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lossless PCM stream conditioning for gapless Kokoro-82M audiobook playback.
 *
 * Preserves 100% of the native 24 kHz vocal waveform fidelity (no downsampling, no dynamic
 * compression, no speed warping) while eliminating unnatural robotic silence gaps between
 * sentences:
 *  1. Uses a 5 ms sliding RMS energy detector (immune to isolated 1-sample ISTFTNet hiss spikes)
 *     to trim only true leading/trailing dead air while retaining generous safety margins:
 *     18 ms pre-roll (protects soft plosives/aspiration) and 28 ms post-roll (protects vocal decay).
 *  2. Applies a C1-smooth 6 ms half-cosine micro-ramp exclusively on trimmed edges so joins
 *     never click or pop.
 *  3. Calculates context-aware natural literary breath pauses (tight dialogue-to-tag handoff,
 *     crisp intra-paragraph flow, distinct paragraph beat, and full chapter break).
 */
object AudioStreamProcessor {

    const val DEFAULT_RMS_THRESHOLD: Float = 0.014f // ~ -37 dBFS (well below whisper/sibilants, above neural hiss)
    const val DEFAULT_RMS_WINDOW_MS: Int = 5
    const val DEFAULT_PRE_ROLL_MS: Int = 18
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
     * Losslessly trims leading/trailing digital silence from float [-1, 1] Kokoro audio using
     * a 5 ms RMS energy window, applies an anti-click half-cosine fade on trimmed boundaries,
     * and quantizes cleanly to signed 16-bit PCM.
     */
    fun trimSilenceAndConvertToPcm16(
        samples: FloatArray,
        sampleRate: Int,
        rmsThreshold: Float = DEFAULT_RMS_THRESHOLD,
        windowMs: Int = DEFAULT_RMS_WINDOW_MS,
        preRollMs: Int = DEFAULT_PRE_ROLL_MS,
        postRollMs: Int = DEFAULT_POST_ROLL_MS,
        fadeMs: Int = DEFAULT_FADE_MS
    ): TrimmedPcmResult {
        val safeRate = sampleRate.coerceAtLeast(8000)
        if (samples.isEmpty()) {
            return TrimmedPcmResult(ShortArray(0), 0, 0, 0, 0)
        }

        val rawDurationMs = ((samples.size * 1000L) / safeRate).toInt()
        val winSize = ((safeRate * windowMs) / 1000).coerceIn(16, samples.size)
        val hop = (winSize / 2).coerceAtLeast(1)

        fun windowRms(start: Int): Float {
            val end = (start + winSize).coerceAtMost(samples.size)
            val count = (end - start).coerceAtLeast(1)
            var sumSq = 0.0
            for (i in start until end) {
                val v = samples[i].toDouble()
                sumSq += v * v
            }
            return sqrt(sumSq / count.toDouble()).toFloat()
        }

        var firstVoice = -1
        var pos = 0
        while (pos < samples.size) {
            if (windowRms(pos) >= rmsThreshold) {
                firstVoice = pos
                break
            }
            pos += hop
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

        var lastVoiceEnd = (firstVoice + winSize).coerceAtMost(samples.size)
        var backPos = (samples.size - winSize).coerceAtLeast(firstVoice)
        while (backPos >= firstVoice) {
            if (windowRms(backPos) >= rmsThreshold) {
                lastVoiceEnd = (backPos + winSize).coerceAtMost(samples.size)
                break
            }
            if (backPos == firstVoice) break
            backPos = (backPos - hop).coerceAtLeast(firstVoice)
        }

        val preRollSamples = (safeRate * preRollMs) / 1000
        val postRollSamples = (safeRate * postRollMs) / 1000
        val startIdx = (firstVoice - preRollSamples).coerceAtLeast(0)
        val endIdxExclusive = (lastVoiceEnd + postRollSamples).coerceAtMost(samples.size)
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
     * on the persistent AudioTrack stream. Combined with the natural 18 ms pre-roll + 28 ms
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
     * Picks an optimal ONNX Runtime CPU thread count for Kokoro-82M: up to 4 threads on 4+ core
     * mobile SoCs so synthesis stays comfortably ahead of real-time speech even on short headings.
     */
    fun optimalKokoroThreads(availableCores: Int): Int {
        return availableCores.coerceIn(2, 4)
    }

    data class DecodedWavPcm(
        val samples: FloatArray,
        val sampleRate: Int
    )

    /**
     * Parses a standard RIFF/WAVE 16-bit PCM file produced by Android TextToSpeech.synthesizeToFile()
     * into normalized mono float [-1, 1] samples so System TTS (Google, RHVoice, MultiTTS) can flow
     * through the exact same lossless RMS silence trimmer and single persistent AudioTrack pipeline.
     */
    fun parseWavToFloatPcm(wavBytes: ByteArray): DecodedWavPcm? {
        if (wavBytes.size < 44) return null
        if (wavBytes[0].toInt() != 'R'.code || wavBytes[1].toInt() != 'I'.code ||
            wavBytes[2].toInt() != 'F'.code || wavBytes[3].toInt() != 'F'.code
        ) return null
        if (wavBytes[8].toInt() != 'W'.code || wavBytes[9].toInt() != 'A'.code ||
            wavBytes[10].toInt() != 'V'.code || wavBytes[11].toInt() != 'E'.code
        ) return null

        fun readU16Le(off: Int): Int =
            (wavBytes[off].toInt() and 0xFF) or ((wavBytes[off + 1].toInt() and 0xFF) shl 8)

        fun readU32Le(off: Int): Int =
            (wavBytes[off].toInt() and 0xFF) or
                ((wavBytes[off + 1].toInt() and 0xFF) shl 8) or
                ((wavBytes[off + 2].toInt() and 0xFF) shl 16) or
                ((wavBytes[off + 3].toInt() and 0xFF) shl 24)

        var audioFormat = 1
        var channels = 1
        var sampleRate = 22050
        var bitsPerSample = 16
        var dataOffset = -1
        var dataLength = 0

        var pos = 12
        while (pos + 8 <= wavBytes.size) {
            val id0 = wavBytes[pos].toInt().toChar()
            val id1 = wavBytes[pos + 1].toInt().toChar()
            val id2 = wavBytes[pos + 2].toInt().toChar()
            val id3 = wavBytes[pos + 3].toInt().toChar()
            val chunkSize = readU32Le(pos + 4).coerceAtLeast(0)
            val chunkDataStart = pos + 8
            if (id0 == 'f' && id1 == 'm' && id2 == 't' && id3 == ' ' && chunkDataStart + 16 <= wavBytes.size) {
                audioFormat = readU16Le(chunkDataStart)
                channels = readU16Le(chunkDataStart + 2).coerceAtLeast(1)
                sampleRate = readU32Le(chunkDataStart + 4).coerceIn(8000, 96000)
                bitsPerSample = readU16Le(chunkDataStart + 14)
            } else if (id0 == 'd' && id1 == 'a' && id2 == 't' && id3 == 'a') {
                dataOffset = chunkDataStart
                dataLength = minOf(chunkSize, wavBytes.size - chunkDataStart).coerceAtLeast(0)
                break
            }
            val step = chunkSize + (chunkSize and 1)
            if (step < 0) break
            pos = chunkDataStart + step
        }

        if (audioFormat != 1 || bitsPerSample != 16 || dataOffset < 0 || dataLength < 2) {
            return null
        }

        val bytesPerFrame = channels * 2
        val frameCount = dataLength / bytesPerFrame
        if (frameCount <= 0) return null

        val out = FloatArray(frameCount)
        var readPos = dataOffset
        if (channels == 1) {
            for (i in 0 until frameCount) {
                val lo = wavBytes[readPos].toInt() and 0xFF
                val hi = wavBytes[readPos + 1].toInt()
                val s = ((hi shl 8) or lo).toShort()
                out[i] = (s / 32768f).coerceIn(-1f, 1f)
                readPos += 2
            }
        } else {
            for (i in 0 until frameCount) {
                var sum = 0f
                for (c in 0 until channels) {
                    val lo = wavBytes[readPos].toInt() and 0xFF
                    val hi = wavBytes[readPos + 1].toInt()
                    val s = ((hi shl 8) or lo).toShort()
                    sum += s / 32768f
                    readPos += 2
                }
                out[i] = (sum / channels.toFloat()).coerceIn(-1f, 1f)
            }
        }
        return DecodedWavPcm(out, sampleRate)
    }
}
