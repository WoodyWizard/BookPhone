package com.bookphone.app

import com.bookphone.app.data.translate.EnglishAiCoach
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPhoneV251Test {

    @Test
    fun collectLookupKeysCoversEnglishSurfaceAndLemmaForms() {
        val keys = EnglishAiCoach.collectLookupKeys("  Shrouds, ", "shroud")
        assertTrue("Expected lemma 'shroud' in $keys", "shroud" in keys)
        assertTrue("Expected cleaned surface 'shrouds' in $keys", "shrouds" in keys)
        assertFalse("Keys must not contain blanks", keys.any { it.isBlank() })
    }

    @Test
    fun collectLookupKeysCoversIrregularEnglishVerbs() {
        val keys = EnglishAiCoach.collectLookupKeys("Ran", "run")
        assertTrue("Expected 'run' in $keys", "run" in keys)
        assertTrue("Expected 'ran' in $keys", "ran" in keys)
    }

    @Test
    fun collectLookupKeysCoversRussianInflectedFormsAndYoNormalization() {
        val keys = EnglishAiCoach.collectLookupKeys("ёжиками", "ежик")
        assertTrue("Expected normalized lemma 'ежик' in $keys", "ежик" in keys)
        assertTrue("Expected normalized surface 'ежиками' in $keys", "ежиками" in keys)
        assertTrue("Expected raw lowercase 'ёжиками' in $keys", "ёжиками" in keys)
    }

    @Test
    fun passiveUnderlineStopwordsContainCommonGlueWords() {
        assertTrue("and" in EnglishAiCoach.PASSIVE_UNDERLINE_STOPWORDS)
        assertTrue("the" in EnglishAiCoach.PASSIVE_UNDERLINE_STOPWORDS)
        assertTrue("what" in EnglishAiCoach.PASSIVE_UNDERLINE_STOPWORDS)
        assertFalse("granite" in EnglishAiCoach.PASSIVE_UNDERLINE_STOPWORDS)
        assertFalse("shroud" in EnglishAiCoach.PASSIVE_UNDERLINE_STOPWORDS)
    }
}
