package com.bookphone.app

import com.bookphone.app.data.audio.AudioStreamProcessor
import com.bookphone.app.data.audio.DialogueVoiceCaster
import com.bookphone.app.data.audio.RussianIpaG2p
import com.bookphone.app.data.audio.RussianTextNormalizer
import com.bookphone.app.data.translate.RussianLemmatizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class BookPhoneV25Test {

    @Test
    fun russianLemmatizerResolvesInflectedNounsAdjectivesAndVerbs() {
        assertTrue(RussianLemmatizer.isCyrillicWord("эфемерного"))
        assertFalse(RussianLemmatizer.isCyrillicWord("ephemeral"))

        val inflectedAdj = RussianLemmatizer.candidates("эфемерного")
        assertTrue("Expected 'эфемерный' in $inflectedAdj", "эфемерный" in inflectedAdj)

        val inflectedNoun = RussianLemmatizer.candidates("инсинуациями")
        assertTrue("Expected 'инсинуация' in $inflectedNoun", "инсинуация" in inflectedNoun)

        val inflectedShort = RussianLemmatizer.candidates("эфемерен")
        assertTrue("Expected 'эфемерный' in $inflectedShort", "эфемерный" in inflectedShort)

        val yoWord = RussianLemmatizer.candidates("чёрными")
        assertTrue("Expected normalized 'черный' in $yoWord", "черный" in yoWord)

        val verbPast = RussianLemmatizer.candidates("прошептала")
        assertTrue("Expected 'прошептать' in $verbPast", "прошептать" in verbPast)
    }

    @Test
    fun russianTextNormalizerRestoresYoAndExpandsNumbersAndAbbreviations() {
        val raw = "Глава IV. Черный самолет шел вперед в 1994 г., т. е. на 15% быстрее."
        val norm = RussianTextNormalizer.normalizeForSpeech(raw)

        assertTrue("Expected Roman chapter expanded: $norm", norm.contains("Глава четыре"))
        assertTrue("Expected 'Чёрный' restored with original case: $norm", norm.contains("Чёрный"))
        assertTrue("Expected 'самолёт' restored: $norm", norm.contains("самолёт"))
        assertTrue("Expected 'шёл' restored: $norm", norm.contains("шёл"))
        assertTrue("Expected 'вперёд' restored: $norm", norm.contains("вперёд"))
        assertTrue("Expected 'то есть' expanded: $norm", norm.contains("то есть"))
        assertTrue("Expected year expanded: $norm", norm.contains("тысяча девятьсот девяносто четыре года"))
        assertTrue("Expected percent expanded: $norm", norm.contains("пятнадцать процентов"))
    }

    @Test
    fun russianDashDialogueSplitsSpeakerAndAttributionCleanly() {
        val line = "\u2014 Вы слышали этот звон? \u2014 тихо спросила Елена. \u2014 Кто-то отвечает с маяка."
        val (utts, lastSpeaker) = DialogueVoiceCaster.splitBlockIntoCastUtterances(
            chapterIndex = 0,
            blockIndex = 1,
            rawText = line,
            knownCharacterNames = listOf("Елена")
        )
        assertEquals(3, utts.size)
        assertTrue("First turn must be dialogue", utts[0].isDialogue)
        assertFalse("Middle attribution must be Narrator", utts[1].isDialogue)
        assertTrue("Third turn must be dialogue", utts[2].isDialogue)
        assertEquals("Елена", utts[0].speakerDisplayName)
        assertEquals("Елена", utts[2].speakerDisplayName)
        assertEquals("Елена", lastSpeaker?.second)
        assertEquals("F", DialogueVoiceCaster.inferGender(utts[0].speakerKey, utts[0].speakerDisplayName))
    }

    @Test
    fun wavParserDecodesMonoAndStereo16BitPcmCleanly() {
        val sampleRate = 22_050
        val pcmSamples = shortArrayOf(0, 16384, -16384, 32767)
        val wav = buildTestWav(sampleRate, channels = 1, samples = pcmSamples)

        val decoded = AudioStreamProcessor.parseWavToFloatPcm(wav)
        assertNotNull(decoded)
        assertEquals(sampleRate, decoded!!.sampleRate)
        assertEquals(pcmSamples.size, decoded.samples.size)
        assertTrue(abs(decoded.samples[1] - 0.5f) < 0.01f)
        assertTrue(abs(decoded.samples[2] + 0.5f) < 0.01f)

        // Stereo downmix test: L=+16384 (+0.5), R=0.0 -> mono=+0.25
        val stereoWav = buildTestWav(24_000, channels = 2, samples = shortArrayOf(16384, 0, -16384, 0))
        val stereoDecoded = AudioStreamProcessor.parseWavToFloatPcm(stereoWav)
        assertNotNull(stereoDecoded)
        assertEquals(24_000, stereoDecoded!!.sampleRate)
        assertEquals(2, stereoDecoded.samples.size)
        assertTrue(abs(stereoDecoded.samples[0] - 0.25f) < 0.01f)
        assertTrue(abs(stereoDecoded.samples[1] + 0.25f) < 0.01f)
    }

    @Test
    fun russianIpaG2pProducesExactEspeakPiperPhonemesWithOrthoepy() {
        val sentenceIpa = RussianIpaG2p.textToPiperIpa("Глава один: Орбита. Корабль шёл вперёд.")
        assertTrue("Expected retroflex l and stress in 'глава': $sentenceIpa", sentenceIpa.contains("ɡɭʌvˈɑ"))
        assertTrue("Expected soft d and stress in 'один': $sentenceIpa", sentenceIpa.contains("ʌdʲˈin"))
        assertTrue("Expected 'орбита' stressed on i: $sentenceIpa", sentenceIpa.contains("ʌrbʲˈita"))
        assertTrue("Expected 'корабль' stressed on a: $sentenceIpa", sentenceIpa.contains("kʌrˈɑbɭʲ"))
        assertTrue("Expected 'шёл' -> ʃˈoɭ: $sentenceIpa", sentenceIpa.contains("ʃˈoɭ"))
        assertTrue("Expected 'вперёд' devoiced & palatalized: $sentenceIpa", sentenceIpa.contains("fpʲɪrʲˈɵt"))

        assertEquals("ʃtˈo", RussianIpaG2p.wordToIpa("что"))
        assertEquals("jɪvˈo", RussianIpaG2p.wordToIpa("его"))
        assertEquals("kʌnʲˈeʃnʌ", RussianIpaG2p.wordToIpa("конечно"))
        assertEquals("dˈup", RussianIpaG2p.wordToIpa("дуб"))

        val codepoints = RussianIpaG2p.toCodepointsArray(sentenceIpa)
        assertEquals(1, codepoints.size)
        assertTrue(codepoints[0].size > 20)
    }

    private fun buildTestWav(sampleRate: Int, channels: Int, samples: ShortArray): ByteArray {
        val dataSize = samples.size * 2
        val baos = ByteArrayOutputStream()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataSize)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * channels * 2)
            putShort((channels * 2).toShort())
            putShort(16)
            put("data".toByteArray())
            putInt(dataSize)
        }
        baos.write(header.array())
        val body = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (s in samples) body.putShort(s)
        baos.write(body.array())
        return baos.toByteArray()
    }
}
