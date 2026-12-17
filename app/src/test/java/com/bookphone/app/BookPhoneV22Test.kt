package com.bookphone.app

import com.bookphone.app.data.audio.DialogueVoiceCaster
import com.bookphone.app.data.audio.KokoroVoice
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.CharacterVoiceCastEntity
import com.bookphone.app.data.db.LoreEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.search.FullTextSearchEngine
import com.bookphone.app.data.smartlib.SeriesTrackerEngine
import com.bookphone.app.data.sync.BackupSyncManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPhoneV22Test {

    private fun sampleBook(
        id: Long,
        title: String,
        seriesIndex: Float? = null,
        status: String = ReadingStatus.UNREAD,
        progress: Float = 0f,
        fingerprint: String = ""
    ): BookEntity = BookEntity(
        id = id,
        filePath = "file:///books/$id.epub",
        isContentUri = false,
        fileName = "$id.epub",
        fileSize = 10_000L,
        lastModified = 1_700_000_000L,
        format = "EPUB",
        title = title,
        authorRaw = "Clara Mercer",
        authorNormalized = "Clara Mercer",
        authorSortKey = "Mercer, Clara",
        seriesName = "Lantern Chronicles",
        seriesIndex = seriesIndex,
        language = "en",
        readingStatus = status,
        progressPercent = progress,
        bookFingerprint = fingerprint
    )

    // ---- 1. Instant Full-Text Search (FTS5) ----

    @Test
    fun fullTextSearch_buildsSafeFtsQueriesForEnglishRussianAndPhrases() {
        assertEquals("lantern* harbor*", FullTextSearchEngine.buildFtsQuery("Lantern, Harbor!"))
        assertEquals("маяк* бухт*", FullTextSearchEngine.buildFtsQuery("Маяк бухт"))
        assertEquals("\"northern lighthouse\"", FullTextSearchEngine.buildFtsQuery("\"Northern Lighthouse\""))
        assertEquals("", FullTextSearchEngine.buildFtsQuery("   !@#  "))
    }

    @Test
    fun fullTextSearch_chunksChapterPreservingCharOffsetsAndExtractsSnippet() {
        val chapter = BookChapter(
            index = 2,
            title = "Chapter 3: The Clockwork Key",
            blocks = listOf(
                DocBlock.Heading("Chapter 3: The Clockwork Key", level = 1),
                DocBlock.Paragraph("Rain drummed steadily against the tall slate roof while the apprentice counted every brass pendulum inside the archive."),
                DocBlock.Paragraph("At midnight she unlocked the obsidian drawer and discovered the secret lighthouse cipher tucked beneath a torn map.")
            )
        )
        val chunks = FullTextSearchEngine.chunkChapterBlocks(chapter, maxChunkChars = 140)
        assertTrue("Expected at least 2 chunks", chunks.size >= 2)
        assertEquals(2, chunks[0].chapterIndex)
        assertTrue("Second chunk offset should advance past first", chunks[1].charOffset > chunks[0].charOffset)

        val targetChunk = chunks.first { it.text.contains("lighthouse cipher") }
        val (snippet, localOff) = FullTextSearchEngine.extractHighlightedSnippet(
            targetChunk.text,
            listOf("lighthouse", "cipher"),
            radius = 32
        )
        assertTrue("Snippet should contain match: $snippet", snippet.contains("lighthouse cipher"))
        assertTrue("Offset should point to match location", localOff > 0)
    }

    // ---- 2. Multi-Voice Kokoro-82M Casting ----

    @Test
    fun dialogueCaster_separatesQuotedDialogueFromNarrationAndAttributesSpeakers() {
        val line = "Barry stepped forward. \"I smell your cologne,\" Elena murmured softly. \"Wait right there,\" Barry asked."
        val (utterances, _) = DialogueVoiceCaster.splitBlockIntoCastUtterances(
            chapterIndex = 0,
            blockIndex = 4,
            rawText = line,
            knownCharacterNames = listOf("Elena", "Barry")
        )
        val dialogueUtts = utterances.filter { it.isDialogue }
        val narratorUtts = utterances.filter { !it.isDialogue }
        assertEquals(2, dialogueUtts.size)
        assertTrue("Narration chunks should be preserved", narratorUtts.isNotEmpty())
        assertEquals("Elena", dialogueUtts[0].speakerDisplayName)
        assertEquals("Barry", dialogueUtts[1].speakerDisplayName)

        val narratorVoice = KokoroVoice.AF_BELLA
        val elenaVoice = DialogueVoiceCaster.resolveVoice(
            dialogueUtts[0].speakerKey,
            dialogueUtts[0].speakerDisplayName,
            narratorVoice,
            emptyMap()
        )
        val barryVoice = DialogueVoiceCaster.resolveVoice(
            dialogueUtts[1].speakerKey,
            dialogueUtts[1].speakerDisplayName,
            narratorVoice,
            emptyMap()
        )
        assertNotEquals("Dialogue speaker must differ from narrator", narratorVoice, elenaVoice)
        assertEquals("Female", elenaVoice.gender)
        assertEquals("Male", barryVoice.gender)
    }

    @Test
    fun dialogueCaster_honorsManualCastOverrideAndBuildsAutoLoreCast() {
        val lore = listOf(
            LoreEntity(bookId = 7L, canonicalName = "Elena Vance", category = "CHARACTER", firstChapter = 0, blurbEn = "A sharp archivist."),
            LoreEntity(bookId = 7L, canonicalName = "Captain Barry", category = "CHARACTER", firstChapter = 0, blurbEn = "He guards the gate.")
        )
        val manual = mapOf(
            "elena_vance" to CharacterVoiceCastEntity(
                bookId = 7L,
                speakerKey = "elena_vance",
                displayName = "Elena Vance",
                voiceSid = KokoroVoice.BF_EMMA.sid,
                isManual = true
            )
        )
        val cast = DialogueVoiceCaster.buildAutoCastForLore(7L, lore, KokoroVoice.AF_BELLA, manual)
        assertEquals(2, cast.size)
        assertEquals(KokoroVoice.BF_EMMA.sid, cast.first { it.speakerKey == "elena_vance" }.voiceSid)
        val barryCast = cast.first { it.speakerKey == "captain_barry" }
        assertEquals("Male", KokoroVoice.fromSid(barryCast.voiceSid).gender)
    }

    // ---- 3. Series Tracker & Missing-Volume Detector ----

    @Test
    fun seriesTracker_detectsMissingGapsAndIgnoresNovellasAndCorruptYears() {
        val booksWithGap = listOf(
            sampleBook(1, "The First Lantern", seriesIndex = 1f, status = ReadingStatus.FINISHED, progress = 1f),
            sampleBook(2, "The Second Lantern", seriesIndex = 2f, status = ReadingStatus.READING, progress = 0.40f),
            sampleBook(3, "Interlude", seriesIndex = 2.5f, status = ReadingStatus.UNREAD, progress = 0f),
            sampleBook(4, "The Fourth Lantern", seriesIndex = 4f, status = ReadingStatus.UNREAD, progress = 0f)
        )
        val insight = SeriesTrackerEngine.analyzeSeries("Lantern Chronicles", booksWithGap)
        assertEquals(listOf(3), insight.missingVolumeNumbers)
        assertEquals("Missing #3", insight.missingBadgeLabel)
        assertEquals(1, insight.finishedCount)
        assertEquals("Continue #2", insight.nextBookActionLabel)
        assertEquals(0.35f, insight.overallProgressFraction, 0.01f)

        // Leading gap (#2, #3 owned -> #1 missing)
        val leadingGap = listOf(
            sampleBook(10, "Book Two", seriesIndex = 2f),
            sampleBook(11, "Book Three", seriesIndex = 3f)
        )
        assertEquals(listOf(1), SeriesTrackerEngine.detectMissingVolumeNumbers(leadingGap))

        // Corrupt year metadata (#1 and #1999) should NOT create 1,997 fake ghosts
        val corruptMeta = listOf(
            sampleBook(20, "Book One", seriesIndex = 1f),
            sampleBook(21, "Anthology 1999", seriesIndex = 1999f)
        )
        assertTrue(SeriesTrackerEngine.detectMissingVolumeNumbers(corruptMeta).isEmpty())

        // Complete trilogy
        val complete = listOf(
            sampleBook(30, "Vol 1", seriesIndex = 1f),
            sampleBook(31, "Vol 2", seriesIndex = 2f),
            sampleBook(32, "Vol 3", seriesIndex = 3f)
        )
        val completeInsight = SeriesTrackerEngine.analyzeSeries("Complete", complete)
        assertNull(completeInsight.missingBadgeLabel)
    }

    // ---- 4. Backup & Syncthing Merge Sync ----

    @Test
    fun backupSync_usesFingerprintKeyAndNewestWinsMergeLogic() {
        val withFp = sampleBook(1, "The Lantern", fingerprint = "abc123")
        val withoutFp = sampleBook(2, "  The   Lantern ", fingerprint = "")
        assertEquals("fp:abc123", BackupSyncManager.portableBookKey(withFp))
        assertEquals("ta:the lantern|clara mercer", BackupSyncManager.portableBookKey(withoutFp))

        // Newer timestamp always wins
        assertTrue(
            BackupSyncManager.shouldIncomingProgressWin(
                localLastReadAt = 1000L, localProgress = 0.8f, localStatus = ReadingStatus.READING,
                incomingLastReadAt = 2000L, incomingProgress = 0.2f, incomingStatus = ReadingStatus.READING
            )
        )
        // Older timestamp never clobbers newer progress
        assertFalse(
            BackupSyncManager.shouldIncomingProgressWin(
                localLastReadAt = 5000L, localProgress = 0.3f, localStatus = ReadingStatus.READING,
                incomingLastReadAt = 1000L, incomingProgress = 0.9f, incomingStatus = ReadingStatus.FINISHED
            )
        )
        // Same timestamp prefers FINISHED or deeper progress
        assertTrue(
            BackupSyncManager.shouldIncomingProgressWin(
                localLastReadAt = 3000L, localProgress = 0.95f, localStatus = ReadingStatus.READING,
                incomingLastReadAt = 3000L, incomingProgress = 0.95f, incomingStatus = ReadingStatus.FINISHED
            )
        )
    }
}
