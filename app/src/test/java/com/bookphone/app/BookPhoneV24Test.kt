package com.bookphone.app

import com.bookphone.app.data.audio.AudioStreamProcessor
import com.bookphone.app.data.audio.SentenceSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class BookPhoneV24Test {

    @Test
    fun trimSilenceStripsDeadAirWhilePreservingCoreSpeechLosslessly() {
        val sampleRate = 24_000
        val leadSilenceSamples = (sampleRate * 220) / 1000 // 220 ms leading Kokoro padding
        val speechSamples = (sampleRate * 500) / 1000      // 500 ms vocal sine core
        val tailSilenceSamples = (sampleRate * 340) / 1000 // 340 ms trailing Kokoro padding
        val total = leadSilenceSamples + speechSamples + tailSilenceSamples

        val raw = FloatArray(total)
        for (i in 0 until speechSamples) {
            // 440 Hz vocal tone at 0.75 amplitude
            raw[leadSilenceSamples + i] = (0.75 * sin(2.0 * PI * 440.0 * i / sampleRate)).toFloat()
        }

        // Inject isolated 1-sample neural hiss spikes inside leading/trailing silence to verify RMS immunity
        raw[leadSilenceSamples / 2] = 0.025f
        raw[total - tailSilenceSamples / 2] = -0.025f

        val result = AudioStreamProcessor.trimSilenceAndConvertToPcm16(raw, sampleRate)

        // Expected trimmed duration: 500 ms speech + 18 ms pre-roll + 28 ms post-roll = ~546 ms
        assertEquals(1060, result.rawDurationMs)
        assertTrue(
            "Expected trimmed duration around 546 ms (ignoring isolated hiss spikes), got ${result.trimmedDurationMs} ms",
            result.trimmedDurationMs in 538..556
        )
        assertTrue(
            "Expected > 500 ms of dead air trimmed, got ${result.totalTrimmedMs} ms",
            result.totalTrimmedMs >= 500
        )

        // Verify zero-click cosine ramp at trimmed edges
        assertEquals("First sample must start at 0 to guarantee zero click", 0, result.pcm16.first().toInt())
        assertEquals("Last sample must end at 0 to guarantee zero click", 0, result.pcm16.last().toInt())

        // Verify core speech amplitude is 100% preserved (no compression, no attenuation)
        val peakPcm = result.pcm16.maxOf { abs(it.toInt()) }
        val expectedPeak = (0.75f * 32767f).toInt()
        assertTrue(
            "Core speech amplitude must remain lossless (~$expectedPeak), got $peakPcm",
            abs(peakPcm - expectedPeak) <= 25
        )
    }

    @Test
    fun trimSilenceHandlesEdgeCasesWithoutCrashingOrDroppingQuietSpeech() {
        val sampleRate = 24_000

        // Empty input
        val emptyRes = AudioStreamProcessor.trimSilenceAndConvertToPcm16(FloatArray(0), sampleRate)
        assertEquals(0, emptyRes.pcm16.size)

        // Pure digital silence is dropped cleanly
        val silenceRes = AudioStreamProcessor.trimSilenceAndConvertToPcm16(FloatArray(4800), sampleRate)
        assertEquals(0, silenceRes.pcm16.size)

        // Ultra-quiet whisper below 0.006f threshold but above 0.0005f is preserved untouched
        val whisper = FloatArray(2400) { i -> (0.002 * sin(2.0 * PI * 220.0 * i / sampleRate)).toFloat() }
        val whisperRes = AudioStreamProcessor.trimSilenceAndConvertToPcm16(whisper, sampleRate)
        assertEquals(whisper.size, whisperRes.pcm16.size)

        // Immediate plosive starting at sample 0 is never truncated
        val immediate = FloatArray(4800) { i -> (0.6 * sin(2.0 * PI * 300.0 * i / sampleRate)).toFloat() }
        val immediateRes = AudioStreamProcessor.trimSilenceAndConvertToPcm16(immediate, sampleRate)
        assertEquals(immediate.size, immediateRes.pcm16.size)
        assertEquals(0, immediateRes.leadingTrimmedMs)
        assertEquals(0, immediateRes.trailingTrimmedMs)
    }

    @Test
    fun naturalLiteraryBreathFollowsAudiobookCadenceHierarchy() {
        val dialogue = SentenceSegment(0, 2, 0, 20, "\"Stay behind the wall,\"", isDialogue = true)
        val tagSameBlock = SentenceSegment(0, 2, 21, 45, "Captain Barry murmured.", isDialogue = false)
        val narrationNextSameBlock = SentenceSegment(0, 2, 46, 80, "The rain hammered the stone.", isDialogue = false)
        val nextParagraph = SentenceSegment(0, 3, 0, 30, "Elena gripped the lantern.", isDialogue = false)
        val nextChapter = SentenceSegment(1, 0, 0, 20, "Chapter Two", isDialogue = false)

        val breathDialogueTag = AudioStreamProcessor.computeNaturalBreathMs(dialogue, tagSameBlock)
        val breathSamePara = AudioStreamProcessor.computeNaturalBreathMs(tagSameBlock, narrationNextSameBlock)
        val breathParaBreak = AudioStreamProcessor.computeNaturalBreathMs(narrationNextSameBlock, nextParagraph)
        val breathChapterBreak = AudioStreamProcessor.computeNaturalBreathMs(nextParagraph, nextChapter)
        val breathBookEnd = AudioStreamProcessor.computeNaturalBreathMs(nextChapter, null)

        assertEquals(AudioStreamProcessor.BREATH_DIALOGUE_TAG_MS, breathDialogueTag)
        assertEquals(AudioStreamProcessor.BREATH_SAME_PARAGRAPH_MS, breathSamePara)
        assertEquals(AudioStreamProcessor.BREATH_PARAGRAPH_BREAK_MS, breathParaBreak)
        assertEquals(AudioStreamProcessor.BREATH_CHAPTER_BREAK_MS, breathChapterBreak)
        assertEquals(0, breathBookEnd)
        assertTrue(breathDialogueTag < breathSamePara)
        assertTrue(breathSamePara < breathParaBreak)
        assertTrue(breathParaBreak < breathChapterBreak)
    }

    @Test
    fun silencePcmAndThreadCountSelectionAreExact() {
        val silence100ms = AudioStreamProcessor.silencePcm(24_000, 100)
        assertEquals(2400, silence100ms.size)
        assertTrue(silence100ms.all { it == 0.toShort() })
        assertEquals(0, AudioStreamProcessor.silencePcm(24_000, 0).size)

        assertEquals(2, AudioStreamProcessor.optimalKokoroThreads(1))
        assertEquals(4, AudioStreamProcessor.optimalKokoroThreads(4))
        assertEquals(4, AudioStreamProcessor.optimalKokoroThreads(8))
        assertEquals(4, AudioStreamProcessor.optimalKokoroThreads(16))
    }
}
