package com.bookphone.app

import com.bookphone.app.data.lexical.EnglishFrequencyLexicon
import com.bookphone.app.data.lexical.LexicalCompassEngine
import com.bookphone.app.data.lexical.PersonalVocabModel
import com.bookphone.app.data.parser.EpubParser
import com.bookphone.app.data.parser.FastTextExtractor
import com.bookphone.app.data.parser.Fb2Parser
import com.bookphone.app.ui.reader.computeJustifiedHorizontalShift
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BookPhoneV31PerfTest {

    @Test
    fun fastMarkupStripperSkipsNonProseAndDecodesEntities() {
        val html = """
            <html><head><title>Hidden</title><style>.a{color:red}</style></head>
            <body><script>var x=1;</script>
            <h1>Chapter One</h1>
            <p>Clara &amp; Rowan watched the &laquo;harbor&raquo; mist&#33;</p>
            <p class="bp-src">Клара и Роуэн смотрели на туман.</p>
            <p>Second paragraph with &nbsp; spaces.</p>
            </body></html>
        """.trimIndent()

        val stripped = FastTextExtractor.stripMarkupFast(html, 500)
        assertFalse(stripped.contains("Hidden"))
        assertFalse(stripped.contains("var x"))
        assertTrue(stripped.contains("Clara & Rowan"))
        assertTrue(stripped.contains("«harbor» mist!"))

        val (heading, chunks) = FastTextExtractor.extractHtmlChunksFast(html, chapterIndex = 0, chapterTitle = "Fallback")
        assertEquals("Chapter One", heading)
        assertEquals(1, chunks.size)
        assertTrue(chunks[0].text.contains("Clara & Rowan"))
        assertTrue(chunks[0].text.contains("Second paragraph with spaces."))
        assertFalse("Bilingual source span should not duplicate into FTS", chunks[0].text.contains("Клара"))
    }

    @Test
    fun fb2FastMetadataTailCoverAndZeroImageFtsExtraction() {
        val fakeCover = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4, 5, 6)
        val coverB64 = Base64.getEncoder().encodeToString(fakeCover)
        val fillerPara = "<p>The quiet harbor lantern glowed steadily through the northern winter storm while Captain Rowan traced old sea routes.</p>\n"

        val fb2Content = buildString {
            append("""<?xml version="1.0" encoding="utf-8"?><FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0">""")
            append("""<description><title-info><genre>det_classic</genre><author><first-name>Elena</first-name><last-name>Vance</last-name></author>""")
            append("""<book-title>Lantern Over the Harbor</book-title><lang>en</lang><sequence name="Saltwater" number="1"/>""")
            append("""<coverpage><image l:href="#cover.png"/></coverpage></title-info></description>""")
            append("<body><section><title><p>Chapter 1: Fog</p></title>")
            repeat(600) { append(fillerPara) }
            append("</section><section><title><p>Chapter 2: Beacon</p></title>")
            append("<p>Inside the watchtower, Ellis placed the iron key beside the salt-stained coastal map.</p>")
            append("</section></body>")
            append("""<binary id="cover.png" content-type="image/png">$coverB64</binary>""")
            append("</FictionBook>")
        }

        val tmpFb2 = File.createTempFile("bp_perf_", ".fb2")
        val tmpZip = File.createTempFile("bp_perf_", ".fb2.zip")
        try {
            tmpFb2.writeText(fb2Content, Charsets.UTF_8)
            ZipOutputStream(FileOutputStream(tmpZip)).use { zos ->
                zos.putNextEntry(ZipEntry("book.fb2"))
                zos.write(fb2Content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            // 1. Uncompressed FB2 metadata with tail-seek cover
            val metaFile = Fb2Parser.parseMetadata(tmpFb2, isZip = false)
            assertEquals("Lantern Over the Harbor", metaFile.title)
            assertEquals("Elena Vance", metaFile.authorRaw)
            assertEquals("Saltwater", metaFile.seriesName)
            assertNotNull("Tail-seek should extract cover bytes", metaFile.coverBytes)
            assertArrayEquals(fakeCover, metaFile.coverBytes)
            assertTrue(metaFile.openingSnippet.contains("quiet harbor lantern"))

            // 2. Compressed FB2.ZIP metadata with raw byte-stream cover scan
            val metaZip = Fb2Parser.parseMetadata(tmpZip, isZip = true)
            assertEquals("Lantern Over the Harbor", metaZip.title)
            assertNotNull("Byte-stream scanner should extract cover bytes from .fb2.zip", metaZip.coverBytes)
            assertArrayEquals(fakeCover, metaZip.coverBytes)

            // 3. Fast FTS extraction stops before <binary> and keeps both chapters
            val chunks = Fb2Parser.extractChaptersTextFast(tmpFb2, isZip = false, maxChunkChars = 1400)
            assertTrue(chunks.size >= 10)
            assertTrue(chunks.any { it.chapterIndex == 1 && it.text.contains("iron key") })
            assertFalse("Binary Base64 must never enter FTS chunks", chunks.any { it.text.contains(coverB64) })

            // 4. Fast random-access lexical sampler
            val sample = Fb2Parser.extractLexicalSampleFast(tmpFb2, isZip = false, targetChars = 9000)
            assertTrue(sample.length in 1000..9500)
            assertTrue(sample.contains("harbor lantern"))
        } finally {
            tmpFb2.delete()
            tmpZip.delete()
        }
    }

    @Test
    fun epubFastFtsAndLexicalSamplerAvoidJsoupAndImages() {
        val tmpEpub = File.createTempFile("bp_perf_", ".epub")
        try {
            ZipOutputStream(FileOutputStream(tmpEpub)).use { zos ->
                fun put(name: String, body: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(body.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                put("META-INF/container.xml", """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""")
                put(
                    "OEBPS/content.opf",
                    """
                    <package>
                      <metadata><dc:title>Harbor Signal</dc:title><dc:creator>Elena Vance</dc:creator><dc:language>en</dc:language></metadata>
                      <manifest>
                        <item id="c1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                        <item id="c2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
                        <item id="img1" href="big.jpg" media-type="image/jpeg"/>
                      </manifest>
                      <spine><itemref idref="c1"/><itemref idref="c2"/></spine>
                    </package>
                    """.trimIndent()
                )
                val para = "<p>The resilient helipad stood above the misty cliff while lanterns flickered below.</p>"
                put("OEBPS/ch1.xhtml", "<html><body><h1>Chapter 1</h1>${para.repeat(40)}<img src='big.jpg'/></body></html>")
                put("OEBPS/ch2.xhtml", "<html><body><h1>Chapter 2</h1>${para.repeat(40)}</body></html>")
                put("OEBPS/big.jpg", "NOT_EVEN_VALID_IMAGE_AND_NEVER_READ")
            }

            val meta = EpubParser.parseMetadata(tmpEpub)
            assertEquals("Harbor Signal", meta.title)
            assertTrue(meta.openingSnippet.contains("resilient helipad"))

            val chunks = EpubParser.extractChaptersTextFast(tmpEpub, maxChunkChars = 1400)
            assertTrue(chunks.size >= 4)
            assertEquals("Chapter 1", chunks.first().chapterTitle)
            assertTrue(chunks.any { it.chapterIndex == 1 && it.chapterTitle == "Chapter 2" })

            val sample = EpubParser.extractLexicalSampleFast(tmpEpub, targetChars = 6000)
            assertTrue(sample.length >= 1000)
            assertTrue(sample.contains("resilient helipad"))
        } finally {
            tmpEpub.delete()
        }
    }

    @Test
    fun optimizedLexicalCompassBuildsAndRescoresThreeThousandProfilesRapidly() {
        val lexicon = EnglishFrequencyLexicon.fromWordList(
            listOf("the", "and", "in", "to", "a", "of", "cold", "mist", "pier", "lantern", "harbor", "clockwork", "ephemeral")
        )
        val text = "The cold mist drifted across the pier while Clara carried a warm lantern toward the ephemeral clockwork harbor. ".repeat(30)
        val profile = LexicalCompassEngine.buildProfileFromText(1L, "sig", text, lexicon)
        assertTrue(profile.totalSampleTokens > 300)
        assertFalse("Mid-sentence proper noun Clara should be filtered out", profile.sampleFreqCompact.contains("clara:"))
        assertTrue(profile.sampleFreqCompact.contains("lantern:"))

        val model = PersonalVocabModel(
            baselineVocabSize = 3500,
            finishedEnglishBooks = 2,
            masteredLemmas = setOf("ephemeral"),
            learningOrLookedUpLemmas = setOf("clockwork")
        )
        val profiles = List(3000) { idx -> profile.copy(bookId = idx.toLong() + 1L) }
        val t0 = System.nanoTime()
        var lastPct = 0f
        for (p in profiles) {
            lastPct = LexicalCompassEngine.scoreProfilePure(p, model, lexicon).knownCoveragePercent
        }
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertTrue("Expected realistic coverage > 50%, got $lastPct", lastPct > 50f)
        assertTrue("Re-scoring 3,000 profiles should be blazing fast (< 1500 ms), took ${elapsedMs}ms", elapsedMs < 1500L)
    }

    @Test
    fun justifiedHorizontalShiftCompensatesStaticLayoutSlackAndSelfCalibrates() {
        // Simulates user screenshot: line width 960px, unjustified line ends at 885px (75px slack across 5 spaces = 15px/space)
        // Word "Slade" has 4 spaces before it -> shifts right by exactly 60px!
        val (l1, r1) = computeJustifiedHorizontalShift(
            rawLeft = 580f,
            rawRight = 690f,
            unjustifiedLineRight = 885f,
            layoutWidth = 960f,
            totalSpacesOnLine = 5,
            spacesBeforeStart = 4,
            spacesBeforeEnd = 4
        )
        assertEquals(640f, l1, 0.01f)
        assertEquals(750f, r1, 0.01f)

        // First word on justified line (0 spaces before it) -> 0px shift
        val (l0, r0) = computeJustifiedHorizontalShift(
            rawLeft = 60f,
            rawRight = 170f,
            unjustifiedLineRight = 885f,
            layoutWidth = 960f,
            totalSpacesOnLine = 5,
            spacesBeforeStart = 0,
            spacesBeforeEnd = 0
        )
        assertEquals(60f, l0, 0.01f)
        assertEquals(170f, r0, 0.01f)

        // Platform already includes justification (slack == 0) -> self-calibrates to 0px shift!
        val (lCal, rCal) = computeJustifiedHorizontalShift(
            rawLeft = 640f,
            rawRight = 750f,
            unjustifiedLineRight = 960f,
            layoutWidth = 960f,
            totalSpacesOnLine = 5,
            spacesBeforeStart = 4,
            spacesBeforeEnd = 4
        )
        assertEquals(640f, lCal, 0.01f)
        assertEquals(750f, rCal, 0.01f)
    }
}
