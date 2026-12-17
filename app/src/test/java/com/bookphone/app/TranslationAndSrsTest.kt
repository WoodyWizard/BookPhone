package com.bookphone.app

import com.bookphone.app.data.db.VocabCardEntity
import com.bookphone.app.data.srs.AnkiExporter
import com.bookphone.app.data.srs.ReviewGrade
import com.bookphone.app.data.srs.Sm2Scheduler
import com.bookphone.app.data.translate.EnglishLemmatizer
import com.bookphone.app.ui.reader.TextSelectionHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationAndSrsTest {

    @Test
    fun englishLemmatizerHandlesIrregularsAndSuffixes() {
        assertTrue("go" in EnglishLemmatizer.candidates("went"))
        assertTrue("bring" in EnglishLemmatizer.candidates("brought"))
        assertTrue("child" in EnglishLemmatizer.candidates("children"))
        assertTrue("run" in EnglishLemmatizer.candidates("running"))
        assertTrue("make" in EnglishLemmatizer.candidates("making"))
        assertTrue("happy" in EnglishLemmatizer.candidates("happier"))
        assertTrue("wolf" in EnglishLemmatizer.candidates("wolves"))
        assertTrue("whisper" in EnglishLemmatizer.candidates("whispered"))
        assertTrue("give" in EnglishLemmatizer.candidates("gave"))
    }

    @Test
    fun wordTapAndMultiWordPhraseSelectionWorks() {
        val text = "The lantern flickered softly. She finally gave up waiting in the cold wind."
        val gaveOffset = text.indexOf("gave") + 1
        val sel = TextSelectionHelper.selectWordAtOffset("b1", text, gaveOffset)
        assertNotNull(sel)
        assertEquals("gave", sel!!.selectedText)
        assertEquals("She finally gave up waiting in the cold wind.", sel.contextSentence)

        val expandedRight = TextSelectionHelper.expandRight(sel)
        assertEquals("gave up", expandedRight.selectedText)
        assertTrue(expandedRight.isMultiWord)

        val waitingOffset = text.indexOf("waiting") + 2
        val tapExtended = TextSelectionHelper.extendSelectionToOffset(sel, "b1", waitingOffset)
        assertNotNull(tapExtended)
        assertEquals("gave up waiting", tapExtended!!.selectedText)
    }

    @Test
    fun sm2SchedulingIncreasesIntervalsAndResetsOnAgain() {
        val initial = VocabCardEntity(
            word = "ephemeral",
            displayWord = "ephemeral",
            translation = "эфемерный"
        )
        val afterFirstGood = Sm2Scheduler.schedule(initial, ReviewGrade.GOOD, nowMillis = 1_000_000L)
        assertEquals(1, afterFirstGood.repetitions)
        assertEquals(1, afterFirstGood.intervalDays)

        val afterSecondGood = Sm2Scheduler.schedule(afterFirstGood, ReviewGrade.GOOD, nowMillis = 2_000_000L)
        assertEquals(2, afterSecondGood.repetitions)
        assertEquals(6, afterSecondGood.intervalDays)

        val afterThirdGood = Sm2Scheduler.schedule(afterSecondGood, ReviewGrade.GOOD, nowMillis = 3_000_000L)
        assertEquals(3, afterThirdGood.repetitions)
        assertTrue(afterThirdGood.intervalDays >= 14)

        val afterAgain = Sm2Scheduler.schedule(afterThirdGood, ReviewGrade.AGAIN, nowMillis = 4_000_000L)
        assertEquals(0, afterAgain.repetitions)
        assertEquals(0, afterAgain.intervalDays)
        assertEquals(1, afterAgain.lapses)
    }

    @Test
    fun ankiTsvExportContainsHeadersAndBoldedWord() {
        val cards = listOf(
            VocabCardEntity(
                word = "lantern",
                displayWord = "lantern",
                ipa = "/ˈlæntən/",
                partOfSpeech = "сущ.",
                translation = "фонарь",
                contextSentence = "The old lantern guided them home.",
                sentenceTranslation = "Старый фонарь вёл их домой.",
                bookTitle = "Northern Harbor"
            )
        )
        val tsv = AnkiExporter.formatAnkiTsv(cards)
        assertTrue(tsv.contains("#separator:tab"))
        assertTrue(tsv.contains("#html:true"))
        assertTrue(tsv.contains("<b>lantern</b>"))
        assertTrue(tsv.contains("фонарь"))
        assertTrue(tsv.contains("Northern_Harbor"))
    }
}
