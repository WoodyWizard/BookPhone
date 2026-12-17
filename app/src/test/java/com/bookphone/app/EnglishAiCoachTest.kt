package com.bookphone.app

import com.bookphone.app.data.translate.EnglishAiCoach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishAiCoachTest {

    @Test
    fun parsesFencedGrammarJsonCleanly() {
        val raw = """
            ```json
            {
              "natural_translation": "Она почти сдалась в поисках пропавшей книги.",
              "literal_meaning": "Она имела почти отданным вверх поиск пропавшей книги.",
              "tense_name": "Past Perfect",
              "tense_explanation": "Действие произошло до другого момента в прошлом (когда она заметила блеск).",
              "clauses": [
                {"role": "Подлежащее", "text": "She", "note": "главный герой"},
                {"role": "Сказуемое", "text": "had almost given up", "note": "Past Perfect + фразовый глагол"},
                {"role": "Дополнение", "text": "searching for the missing ledger", "note": "герундий после give up"}
              ],
              "tricky_parts": [
                {"phrase": "give up + V-ing", "explanation": "После фразового глагола give up следующее действие ставится в форме с -ing."}
              ]
            }
            ```
        """.trimIndent()

        val parsed = EnglishAiCoach.parseGrammarJson(
            rawText = raw,
            hash = "abc123",
            sentence = "She had almost given up searching for the missing ledger.",
            bookTitle = "Lantern Over the Harbor",
            modelId = "deepseek-v4.1-flash"
        )

        assertEquals("Past Perfect", parsed.tenseName)
        assertEquals(3, parsed.clauses.size)
        assertEquals("Подлежащее", parsed.clauses[0].role)
        assertEquals(1, parsed.trickyParts.size)
        assertTrue(parsed.trickyParts[0].phrase.contains("give up"))
        assertTrue(parsed.naturalTranslation.contains("сдалась"))
    }

    @Test
    fun parsesContextualMeaningJsonAndHandlesPlainFallback() {
        val raw = """{"contextual_translation": "задержаться, витать", "nuance": "Здесь linger передаёт мягкое ощущение присутствия в воздухе."}"""
        val (tr, nuance) = EnglishAiCoach.parseContextMeaningJson(raw)
        assertEquals("задержаться, витать", tr)
        assertTrue(nuance.contains("присутствия"))

        val (fbTr, fbNuance) = EnglishAiCoach.parseContextMeaningJson("Plain fallback answer")
        assertEquals("Plain fallback answer", fbTr)
        assertEquals("Plain fallback answer", fbNuance)
    }
}
