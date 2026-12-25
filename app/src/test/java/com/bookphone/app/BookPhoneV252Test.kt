package com.bookphone.app

import com.bookphone.app.data.db.VocabCardEntity
import com.bookphone.app.data.srs.AnkiExporter
import com.bookphone.app.data.translate.EnglishAiCoach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPhoneV252Test {

    @Test
    fun cacheKeysNormalizeWhitespaceAndCase() {
        val h1 = EnglishAiCoach.sentenceCacheHash("  The  pitch   of the hull. ")
        val h2 = EnglishAiCoach.sentenceCacheHash("the pitch of the hull.")
        assertEquals(h1, h2)

        val c1 = EnglishAiCoach.contextMeaningCacheKey("  Pitch ", "The  pitch\nof the hull.")
        val c2 = EnglishAiCoach.contextMeaningCacheKey("pitch", "the pitch of the hull.")
        assertEquals(c1, c2)

        val cOther = EnglishAiCoach.contextMeaningCacheKey("pitch", "It was pitch dark inside.")
        assertNotEquals(c1, cOther)
    }

    @Test
    fun mergeContextualTranslationAppendsDistinctSensesAndDeduplicates() {
        assertEquals("килевая качка", EnglishAiCoach.mergeContextualTranslation("", "килевая качка"))

        val merged = EnglishAiCoach.mergeContextualTranslation("килевая качка", "кромешная (тьма)")
        assertEquals("кромешная (тьма) · килевая качка", merged)

        val deduped = EnglishAiCoach.mergeContextualTranslation(merged, "Килевая качка")
        assertEquals("Килевая качка · кромешная (тьма)", deduped)

        val replaced = EnglishAiCoach.mergeContextualTranslation(merged, "тон голоса", replaceExisting = true)
        assertEquals("тон голоса", replaced)
    }

    @Test
    fun ankiExporterIncludesContextualMeaningNuanceAndBaseDictionary() {
        val card = VocabCardEntity(
            id = 1L,
            word = "bearing",
            displayWord = "bearing",
            lemma = "bearing",
            ipa = "/ˈbɛərɪŋ/",
            partOfSpeech = "n.",
            translation = "подшипник, отношение",
            contextualTranslation = "осанка, выправка",
            contextualNuance = "Здесь речь о манере держаться и уверенной походке героя.",
            contextSentence = "His calm bearing quieted the crowded deck.",
            sentenceTranslation = "Его спокойная выправка успокоила переполненную палубу.",
            bookTitle = "Lantern Over the Harbor"
        )
        val tsv = AnkiExporter.formatAnkiTsv(listOf(card))
        assertTrue(tsv.contains("<b>осанка, выправка</b>"))
        assertTrue(tsv.contains("уверенной походке героя"))
        assertTrue(tsv.contains("Dict: подшипник, отношение"))
        assertTrue(tsv.contains("Его спокойная выправка успокоила"))
    }
}
