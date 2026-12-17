package com.bookphone.app

import com.bookphone.app.data.audio.ImmersionAudioController
import com.bookphone.app.data.booktranslate.EpubWriter
import com.bookphone.app.data.lexical.EnglishFrequencyLexicon
import com.bookphone.app.data.lexical.LexicalBucket
import com.bookphone.app.data.lexical.LexicalCompassEngine
import com.bookphone.app.data.lexical.PersonalVocabModel
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.parser.EpubParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile

class BookPhoneV21Test {

    private fun loadProjectLexicon(): EnglishFrequencyLexicon {
        val candidates = listOf(
            File("src/main/assets/en_freq_20k.txt"),
            File("app/src/main/assets/en_freq_20k.txt")
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Could not locate en_freq_20k.txt asset for unit test")
        val words = file.readLines(Charsets.UTF_8)
        assertTrue("Expected 15k+ frequency words, found ${words.size}", words.size >= 15_000)
        return EnglishFrequencyLexicon.fromWordList(words)
    }

    @Test
    fun lexicalCompass_excludesMidSentenceProperNounsFromDifficulty() {
        val lexicon = loadProjectLexicon()
        val sample = """
            The young captain walked through the quiet streets of Kaldorei with Elena Vance and Captain Atreides.
            Every morning Elena Vance watched the harbor near Greenhaven while Lord Atreides checked the bright lantern.
            They spoke about the old road, the cold rain, and the small ship waiting by the stone wall.
        """.trimIndent()

        val profile = LexicalCompassEngine.buildProfileFromText(
            bookId = 1L,
            fileSignature = "sig1",
            sampleText = sample,
            lexicon = lexicon
        )

        assertFalse("Proper noun 'kaldorei' should be excluded", profile.sampleFreqCompact.contains("kaldorei:"))
        assertFalse("Proper noun 'atreides' should be excluded", profile.sampleFreqCompact.contains("atreides:"))
        assertFalse("Proper noun 'greenhaven' should be excluded", profile.sampleFreqCompact.contains("greenhaven:"))

        val b1Model = PersonalVocabModel(
            baselineVocabSize = 3000,
            finishedEnglishBooks = 0,
            masteredLemmas = emptySet(),
            learningOrLookedUpLemmas = emptySet()
        )
        val score = LexicalCompassEngine.scoreProfilePure(profile, b1Model, lexicon)
        assertTrue("Expected >= 94% known after excluding fantasy names, got ${score.knownCoveragePercent}", score.knownCoveragePercent >= 94f)
    }

    @Test
    fun lexicalCompass_personalVocabModelShiftsCoverageAndBucketsDynamically() {
        val lexicon = loadProjectLexicon()
        val easyText = """
            The morning was warm and quiet. She opened the wooden door, looked down the small street,
            and carried a blue bag to the market. Her friend waited near the bread shop with hot tea
            and a fresh book about horses, rivers, and summer nights in the green hills.
        """.trimIndent()
        val denseText = """
            The lugubrious, pusillanimous magistrate offered an obfuscatory, sesquipedalian disquisition,
            replete with perspicacious circumlocutions, ephemeral phantasmagoria, and ineffable melancholy,
            while the recalcitrant sycophants whispered vitriolic calumnies beneath crepuscular colonnades.
        """.trimIndent()

        val easyProfile = LexicalCompassEngine.buildProfileFromText(10L, "e1", easyText, lexicon)
        val denseProfile = LexicalCompassEngine.buildProfileFromText(20L, "d1", denseText, lexicon)

        val b1Model = PersonalVocabModel(
            baselineVocabSize = 3000,
            finishedEnglishBooks = 0,
            masteredLemmas = emptySet(),
            learningOrLookedUpLemmas = emptySet()
        )

        val easyScore = LexicalCompassEngine.scoreProfilePure(easyProfile, b1Model, lexicon)
        val denseScore = LexicalCompassEngine.scoreProfilePure(denseProfile, b1Model, lexicon)

        assertTrue("Easy text (${easyScore.knownCoveragePercent}%) must beat dense text (${denseScore.knownCoveragePercent}%)",
            easyScore.knownCoveragePercent > denseScore.knownCoveragePercent + 20f)
        assertEquals(LexicalBucket.DEEP_END, denseScore.bucket)
        assertTrue("Dense text should surface preview unknown words", denseScore.topNewWords.isNotEmpty())

        // Mastering unknown words from denseText must raise coverage and drop them from topNewWords
        val masteredWords = denseScore.topNewWords.toSet()
        val upgradedModel = b1Model.copy(masteredLemmas = masteredWords)
        val upgradedScore = LexicalCompassEngine.scoreProfilePure(denseProfile, upgradedModel, lexicon)
        assertTrue("Mastering words must increase knownCoveragePercent",
            upgradedScore.knownCoveragePercent > denseScore.knownCoveragePercent)
        assertTrue("Mastered words should not remain in topNewWords",
            upgradedScore.topNewWords.none { it in masteredWords })

        // Looking up common words in easyText must lower coverage and surface them
        val lookupModel = b1Model.copy(learningOrLookedUpLemmas = setOf("morning", "wooden", "market", "friend"))
        val afterLookup = LexicalCompassEngine.scoreProfilePure(easyProfile, lookupModel, lexicon)
        assertTrue("Looked-up words must reduce coverage",
            afterLookup.knownCoveragePercent < easyScore.knownCoveragePercent)
    }

    @Test
    fun bilingualEpub_roundTripsInlineOriginalsWithoutDuplicatingParagraphs() {
        val tempDir = Files.createTempDirectory("bp_bilingual_test").toFile()
        try {
            val outEpub = File(tempDir, "bilingual.epub")
            val doc = BookDocument(
                title = "The Lantern in the Fog",
                author = "Elena Vance",
                language = "en",
                chapters = listOf(
                    BookChapter(
                        index = 0,
                        title = "Chapter 1: The Harbor",
                        blocks = listOf(
                            DocBlock.Heading("Chapter 1: The Harbor", 1),
                            DocBlock.Paragraph(
                                text = "The brass lantern swung softly above the wet cobblestones.",
                                isFirstAfterHeading = true
                            ),
                            DocBlock.Paragraph(
                                text = "Elena listened to the distant bells ringing across the mist."
                            )
                        )
                    )
                )
            )
            val sourceMap = mapOf(
                0 to mapOf(
                    0 to "Латунный фонарь тихо покачивался над мокрой брусчаткой.",
                    1 to "Елена прислушалась к далёкому звону колоколов сквозь туман."
                )
            )

            EpubWriter.writeEpub(
                outputFile = outEpub,
                document = doc,
                seriesName = "Lantern Chronicles",
                seriesIndex = 1f,
                annotation = "Bilingual edition.",
                coverBytes = null,
                sourceMap = sourceMap,
                bilingualInline = true
            )

            // Verify OEBPS/bilingual.css and data-bp-src exist in the generated EPUB archive
            ZipFile(outEpub).use { zip ->
                assertTrue("Expected OEBPS/bilingual.css", zip.getEntry("OEBPS/bilingual.css") != null)
                assertTrue("Expected OEBPS/bookphone-source-map.json", zip.getEntry("OEBPS/bookphone-source-map.json") != null)
                val chHtml = zip.getInputStream(zip.getEntry("OEBPS/ch001.xhtml")).bufferedReader().readText()
                assertTrue("Expected inline bp-src paragraph", chHtml.contains("class=\"bp-src\""))
                assertTrue("Expected Russian source inline", chHtml.contains("Латунный фонарь"))
            }

            // Parse back via EpubParser and ensure exact 2 English paragraphs (no duplicate bp-src blocks) with sourceText attached!
            val parsed = EpubParser.parseDocument(outEpub)
            assertEquals(1, parsed.chapters.size)
            val paras = parsed.chapters[0].blocks.filterIsInstance<DocBlock.Paragraph>()
            assertEquals("Inline bp-src tags must attach to parent paragraphs, not create duplicates", 2, paras.size)
            assertEquals("The brass lantern swung softly above the wet cobblestones.", paras[0].text)
            assertEquals("Латунный фонарь тихо покачивался над мокрой брусчаткой.", paras[0].sourceText)
            assertEquals("Elena listened to the distant bells ringing across the mist.", paras[1].text)
            assertEquals("Елена прислушалась к далёкому звону колоколов сквозь туман.", paras[1].sourceText)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun kokoroTextNormalization_splitsEmDashesAndBundledLexiconIsValid() {
        val norm = ImmersionAudioController.normalizeTextForKokoro(
            "Chapter 2 in 1984: The noise of the city is loud and close\u2014car horns\u2026 \u201CI smell your cologne,\u201D she says."
        )
        assertEquals(
            "Chapter two in nineteen eighty four: The noise of the city is loud and close, car horns. \"I smell your cologne,\" she says.",
            norm
        )
        assertEquals("", ImmersionAudioController.normalizeTextForKokoro("— * * * —"))

        val lexFile = listOf(
            File("src/main/assets/kokoro_lexicon_en_us.txt"),
            File("app/src/main/assets/kokoro_lexicon_en_us.txt")
        ).firstOrNull { it.exists() } ?: error("Missing bundled kokoro_lexicon_en_us.txt asset")
        val lines = lexFile.bufferedReader().useLines { seq ->
            seq.count { it.contains("||") }
        }
        assertTrue("Expected >150,000 Kokoro lexicon entries, found $lines", lines > 150_000)
    }
}
