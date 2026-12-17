package com.bookphone.app

import com.bookphone.app.data.audio.ImmersionAudioController
import com.bookphone.app.data.booktranslate.AdaptiveCefrTier
import com.bookphone.app.data.booktranslate.BookTranslationManager
import com.bookphone.app.data.booktranslate.EpubWriter
import com.bookphone.app.data.companion.SpoilerFreeCompanion
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.parser.EpubParser
import com.bookphone.app.data.smartlib.BookFingerprint
import com.bookphone.app.data.smartlib.ConciergeScope
import com.bookphone.app.data.smartlib.LengthPreference
import com.bookphone.app.data.smartlib.LibraryIntelligence
import com.bookphone.app.data.smartlib.ReadingVibe
import com.bookphone.app.data.translate.PassageSimplifier
import com.bookphone.app.data.translate.WordMemoryLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BookPhoneV2Test {

    private fun sampleBook(
        id: Long,
        title: String,
        author: String,
        format: String = BookFormat.EPUB,
        lang: String = "en",
        fingerprint: String = "",
        genres: String = "",
        annotation: String = "",
        progress: Float = 0f,
        sourceBookId: Long? = null,
        originalTitle: String? = null,
        fileSize: Long = 300_000L
    ): BookEntity = BookEntity(
        id = id,
        filePath = "/books/$id.$format",
        fileName = "$title.$format",
        format = format,
        fileSize = fileSize,
        title = title,
        authorRaw = author,
        authorNormalized = author,
        authorSortKey = author.substringAfterLast(' '),
        language = lang,
        annotation = annotation,
        progressPercent = progress,
        readingStatus = if (progress > 0f) ReadingStatus.READING else ReadingStatus.UNREAD,
        sourceBookId = sourceBookId,
        bookFingerprint = fingerprint,
        genres = genres,
        originalTitle = originalTitle
    )

    @Test
    fun bookFingerprint_isDeterministicAndSensitiveToHeadAndTail() {
        val a = ByteArray(100_000) { (it % 251).toByte() }
        val b = a.copyOf()
        val c = a.copyOf().also { it[it.lastIndex - 5] = 99 }
        val d = a.copyOf().also { it[10] = 42 }

        val fpA = BookFingerprint.computeFromBytes(a)
        val fpB = BookFingerprint.computeFromBytes(b)
        val fpC = BookFingerprint.computeFromBytes(c)
        val fpD = BookFingerprint.computeFromBytes(d)

        assertEquals(24, fpA.length)
        assertEquals(fpA, fpB)
        assertNotEquals(fpA, fpC)
        assertNotEquals(fpA, fpD)
    }

    @Test
    fun libraryIntelligence_foldsEditionsAndPrefersActiveReadingOrEpub() {
        val fb2 = sampleBook(1, "Dune", "Frank Herbert", format = BookFormat.FB2, progress = 0f)
        val epub = sampleBook(2, "Dune", "Frank Herbert", format = BookFormat.EPUB, progress = 0.35f)
        val other = sampleBook(3, "Foundation", "Isaac Asimov", format = BookFormat.EPUB)

        val folded = LibraryIntelligence.foldEditions(listOf(fb2, epub, other))
        assertEquals(2, folded.size)
        val duneEntry = folded.first { it.primary.title == "Dune" }
        assertEquals(2, duneEntry.editionCount)
        assertEquals(2L, duneEntry.primary.id) // active reading EPUB wins
    }

    @Test
    fun libraryIntelligence_detectsCrossScriptAuthorAliasesAndExactDuplicates() {
        val b1 = sampleBook(1, "The Way of Kings", "Brandon Sanderson", fingerprint = "aaa111222333444555666777")
        val b2 = sampleBook(2, "The Way of Kings (Copy)", "Brandon Sanderson", fingerprint = "aaa111222333444555666777")
        val b3 = sampleBook(3, "Путь королей", "Брэндон Сандерсон", lang = "ru", fingerprint = "bbb111222333444555666777")
        val b4 = sampleBook(4, "Dune", "Frank Herbert", fingerprint = "ccc111222333444555666777")
        val b5 = sampleBook(5, "Дюна", "Фрэнк Герберт", lang = "ru", fingerprint = "ddd111222333444555666777")

        val report = LibraryIntelligence.analyzeLibraryHygiene(listOf(b1, b2, b3, b4, b5))
        assertEquals(1, report.exactDuplicates.size)
        assertEquals(1, report.totalDuplicateFiles)
        assertTrue(report.authorAliases.any { g ->
            (g.canonicalName.contains("Sanderson") && g.aliases.any { it.contains("Сандерсон") }) ||
                (g.canonicalName.contains("Сандерсон") && g.aliases.any { it.contains("Sanderson") })
        })
        assertTrue(report.authorAliases.any { g ->
            (g.canonicalName.contains("Herbert") && g.aliases.any { it.contains("Герберт") }) ||
                (g.canonicalName.contains("Герберт") && g.aliases.any { it.contains("Herbert") })
        })
    }

    @Test
    fun libraryIntelligence_bilingualVibeSearchMatchesRussianMoodToEnglishSciFi() {
        val dune = sampleBook(
            1,
            "Dune",
            "Frank Herbert",
            genres = "Sci-Fi, Space Opera",
            annotation = "A dark desert planet, political intrigue, empire, and interstellar spice."
        )
        val cozy = sampleBook(
            2,
            "Tea at the Village Garden",
            "Jane Reader",
            genres = "Cozy, Humor",
            annotation = "A warm gentle mystery with a clever cat and friendship."
        )

        val sciFiHits = LibraryIntelligence.scoreBooksForVibe(
            books = listOf(dune, cozy),
            query = "мрачный космос и интриги",
            vibe = ReadingVibe.ANY,
            lengthPreference = LengthPreference.ANY,
            scope = ConciergeScope.ALL
        )
        assertTrue(sciFiHits.isNotEmpty())
        assertEquals(dune.id, sciFiHits.first().book.id)

        val cozyHits = LibraryIntelligence.scoreBooksForVibe(
            books = listOf(dune, cozy),
            query = "уютный добрый вечер с чаем",
            vibe = ReadingVibe.ANY,
            lengthPreference = LengthPreference.ANY,
            scope = ConciergeScope.ALL
        )
        assertTrue(cozyHits.isNotEmpty())
        assertEquals(cozy.id, cozyHits.first().book.id)
    }

    @Test
    fun adaptiveCefrRamp_rampsB1ToC1AndRespectsLookupFriction() {
        assertEquals(AdaptiveCefrTier.B1, BookTranslationManager.computeAdaptiveCefrTier(0, 20, 0f))
        assertEquals(AdaptiveCefrTier.B1_PLUS, BookTranslationManager.computeAdaptiveCefrTier(5, 20, 0f))
        assertEquals(AdaptiveCefrTier.B2, BookTranslationManager.computeAdaptiveCefrTier(10, 20, 0f))
        assertEquals(AdaptiveCefrTier.B2_PLUS, BookTranslationManager.computeAdaptiveCefrTier(15, 20, 0f))
        assertEquals(AdaptiveCefrTier.C1, BookTranslationManager.computeAdaptiveCefrTier(19, 20, 0f))

        // High reader lookup friction (>22 lookups/1k words) eases difficulty down by 1 tier
        assertEquals(AdaptiveCefrTier.B2_PLUS, BookTranslationManager.computeAdaptiveCefrTier(19, 20, 28f))
    }

    @Test
    fun epubWriterAndParser_roundTripOfflineSourceMapAlignment() {
        val tempDir = Files.createTempDirectory("bp_epub_test").toFile()
        val epubFile = File(tempDir, "aligned.epub")
        try {
            val doc = BookDocument(
                title = "Aligned Story",
                author = "Test Author",
                language = "en",
                chapters = listOf(
                    BookChapter(
                        index = 0,
                        title = "Chapter One",
                        blocks = listOf(
                            DocBlock.Heading("Chapter One", 1),
                            DocBlock.Paragraph("The night was cold and clear."),
                            DocBlock.Paragraph("Paul stepped out onto the balcony.")
                        )
                    )
                )
            )
            val sourceMap = mapOf(
                0 to mapOf(
                    0 to "Ночь была холодной и ясной.",
                    1 to "Пол вышел на балкон."
                )
            )

            EpubWriter.writeEpub(
                outputFile = epubFile,
                document = doc,
                seriesName = "Chronicles",
                seriesIndex = 1f,
                annotation = "Test",
                coverBytes = null,
                sourceMap = sourceMap
            )

            val parsed = EpubParser.parseDocument(epubFile)
            val paras = parsed.chapters.first().blocks.filterIsInstance<DocBlock.Paragraph>()
            assertEquals(2, paras.size)
            assertEquals("Ночь была холодной и ясной.", paras[0].sourceText)
            assertEquals("Пол вышел на балкон.", paras[1].sourceText)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun passageSimplifier_parsesLabeledBlocksAccurately() {
        val raw = "[P1] The house was silent.\n[P2] She opened the wooden door slowly."
        val parsed = PassageSimplifier.parseLabeledBlocks(raw, 2)
        assertEquals(listOf("The house was silent.", "She opened the wooden door slowly."), parsed)
    }

    @Test
    fun spoilerFreeCompanion_enforcesHardWatermarkAndNeverLeaksFutureText() {
        val doc = BookDocument(
            title = "Mystery Manor",
            author = "A. Christie",
            language = "en",
            chapters = listOf(
                BookChapter(
                    0,
                    "Arrival",
                    listOf(
                        DocBlock.Paragraph("Inspector Holmes arrived at Green Manor before dinner. Lady Eleanor greeted Holmes warmly."),
                        DocBlock.Paragraph("Later that evening, a strange letter arrived at Green Manor. FUTURE_TWIST_IN_SAME_CHAPTER_SECRET.")
                    )
                ),
                BookChapter(
                    1,
                    "The Reveal",
                    listOf(
                        DocBlock.Paragraph("ULTIMATE_SPOILER_BUTLER_DID_IT_CHAPTER_TWO.")
                    )
                )
            )
        )

        val extracted = SpoilerFreeCompanion.extractTextUpToWatermark(
            document = doc,
            currentChapterIndex = 0,
            currentCharOffset = 95
        )
        assertTrue(extracted.contains("Inspector Holmes"))
        assertFalse("Must NOT leak text past charOffset in current chapter", extracted.contains("FUTURE_TWIST_IN_SAME_CHAPTER_SECRET"))
        assertFalse("Must NOT leak text from chapterIndex + 1", extracted.contains("ULTIMATE_SPOILER_BUTLER_DID_IT_CHAPTER_TWO"))

        val localCast = SpoilerFreeCompanion.extractLocalHeuristicEntitiesUpTo(
            bookId = 1L,
            document = doc,
            maxChapter = 0,
            currentCharOffset = 95
        )
        assertTrue(localCast.none { it.canonicalName.contains("ULTIMATE") })
    }

    @Test
    fun immersionAudio_vocabAwarePacingSlowsOnLearningWordsAndSegmentsSentences() {
        val memory = mapOf(
            "ephemeral" to WordMemoryLevel.LEARNING,
            "resilient" to WordMemoryLevel.LOOKED_UP,
            "house" to WordMemoryLevel.MASTERED
        )

        val hardSentence = "The ephemeral beauty of the resilient desert blooms faded before dawn."
        val hardRes = ImmersionAudioController.computeVocabAwarePacing(hardSentence, 1.0f, true, memory)
        assertTrue(hardRes.isSlowed)
        assertEquals(2, hardRes.learningWordCount)
        assertTrue(hardRes.effectiveSpeed < 0.90f)

        val easySentence = "The house stood quietly beside the calm blue river."
        val easyRes = ImmersionAudioController.computeVocabAwarePacing(easySentence, 1.0f, true, memory)
        assertFalse(easyRes.isSlowed)
        assertEquals(1.0f, easyRes.effectiveSpeed, 0.001f)

        val para = "Paul stepped into the wind. The sand hissed against the stone wall! Would the storm pass?"
        val segs = ImmersionAudioController.splitBlockIntoSentences(0, 3, para)
        assertEquals(3, segs.size)
        for (seg in segs) {
            assertEquals(seg.text, para.substring(seg.startInBlock, seg.endInBlock))
        }

        val timeline = ImmersionAudioController.computeWeightedWordTimeline(segs.first())
        assertTrue(timeline.size >= 4)
        for (i in 1 until timeline.size) {
            assertTrue(timeline[i].first > timeline[i - 1].first)
        }
    }
}
