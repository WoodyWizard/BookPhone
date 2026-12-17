package com.bookphone.app

import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.parser.EpubParser
import com.bookphone.app.data.parser.Fb2Parser
import com.bookphone.app.data.parser.MetadataNormalizer
import com.bookphone.app.data.parser.PlainTextParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BookParsersAndNormalizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun authorAndSeriesNormalization() {
        val a1 = MetadataNormalizer.normalizeAuthor("Kovalenko, Elena")
        val a2 = MetadataNormalizer.normalizeAuthor("Elena Kovalenko")
        assertEquals("Elena Kovalenko", a1.displayName)
        assertEquals(a1.displayName, a2.displayName)
        assertEquals(a1.sortKey, a2.sortKey)

        val initials = MetadataNormalizer.normalizeAuthor("M.A. Orlov")
        assertEquals("M. A. Orlov", initials.displayName)

        assertEquals("Northern Chronicles", MetadataNormalizer.normalizeSeries("Series: Northern Chronicles."))
        assertEquals("Северный цикл", MetadataNormalizer.normalizeSeries("Серия: Северный цикл"))

        assertEquals("en", MetadataNormalizer.detectLanguage(null, "The silent lantern burned through the cold northern evening."))
        assertEquals("ru", MetadataNormalizer.detectLanguage(null, "Тихий фонарь горел всю холодную северную ночь у старой пристани."))
    }

    @Test
    fun fb2PlainAndZipParsingWithWindows1251AndCover() {
        val fakePng = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10, 1, 2, 3, 4)
        val b64 = Base64.getEncoder().encodeToString(fakePng)
        val fb2Xml = """
            <?xml version="1.0" encoding="windows-1251"?>
            <FictionBook xmlns="http://www.gribuser.ru/xml/fictionbook/2.0" xmlns:l="http://www.w3.org/1999/xlink">
              <description>
                <title-info>
                  <author><first-name>Анна</first-name><last-name>Соколова</last-name></author>
                  <book-title>Дорога через туман</book-title>
                  <annotation><p>Первая книга о путешествии через северные перевалы.</p></annotation>
                  <lang>ru</lang>
                  <coverpage><image l:href="#cover.png"/></coverpage>
                  <sequence name="Хроники перевала" number="2"/>
                </title-info>
              </description>
              <body>
                <section>
                  <title><p>Глава первая</p></title>
                  <p>Ветер стих перед рассветом<a l:href="#n1" type="note">[1]</a>, оставив <strong>чистое</strong> небо.</p>
                </section>
              </body>
              <body name="notes">
                <section id="n1"><p>Редкое явление в горных долинах.</p></section>
              </body>
              <binary id="cover.png" content-type="image/png">$b64</binary>
            </FictionBook>
        """.trimIndent()

        val cp1251 = Charset.forName("windows-1251")
        val fb2File = File(tempFolder.root, "fog_road.fb2")
        fb2File.writeBytes(fb2Xml.toByteArray(cp1251))

        val meta = Fb2Parser.parseMetadata(fb2File, isZip = false)
        assertEquals("Дорога через туман", meta.title)
        assertEquals("Анна Соколова", meta.authorRaw)
        assertEquals("Хроники перевала", meta.seriesName)
        assertEquals(2f, meta.seriesIndex)
        assertEquals("ru", meta.language)
        assertNotNull(meta.coverBytes)
        assertEquals(fakePng.size, meta.coverBytes!!.size)

        val doc = Fb2Parser.parseDocument(fb2File, isZip = false)
        assertEquals(1, doc.chapters.size)
        assertEquals("Глава первая", doc.chapters.first().title)
        assertTrue(doc.footnotes["n1"]?.contains("горных долинах") == true)

        // Wrap inside .fb2.zip and verify identical parsing
        val zipFile = File(tempFolder.root, "fog_road.fb2.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("fog_road.fb2"))
            zos.write(fb2File.readBytes())
            zos.closeEntry()
        }
        val zipMeta = Fb2Parser.parseMetadata(zipFile, isZip = true)
        assertEquals("Дорога через туман", zipMeta.title)
        assertEquals("Хроники перевала", zipMeta.seriesName)
    }

    @Test
    fun epubMetadataSeriesAndChapterParsing() {
        val epubFile = File(tempFolder.root, "clockwork_bay.epub")
        ZipOutputStream(FileOutputStream(epubFile)).use { zos ->
            fun add(name: String, content: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            add("mimetype", "application/epub+zip")
            add(
                "META-INF/container.xml",
                """<container version="1.0"><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"""
            )
            add(
                "OEBPS/content.opf",
                """
                <package xmlns:dc="http://purl.org/dc/elements/1.1/">
                  <metadata>
                    <dc:title>Clockwork Bay</dc:title>
                    <dc:creator>Carter, Martin</dc:creator>
                    <dc:language>en</dc:language>
                    <meta name="calibre:series" content="Harbor Tales"/>
                    <meta name="calibre:series_index" content="3.0"/>
                  </metadata>
                  <manifest>
                    <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine><itemref idref="ch1"/></spine>
                </package>
                """.trimIndent()
            )
            add(
                "OEBPS/ch1.xhtml",
                """
                <html><body>
                  <h1>Arrival at Dawn</h1>
                  <p>He gave up trying to repair the <em>old</em> brass compass before sunrise.</p>
                </body></html>
                """.trimIndent()
            )
        }

        val meta = EpubParser.parseMetadata(epubFile)
        assertEquals("Clockwork Bay", meta.title)
        assertEquals("Harbor Tales", meta.seriesName)
        assertEquals(3f, meta.seriesIndex)
        assertEquals("en", meta.language)
        assertEquals("Martin Carter", MetadataNormalizer.normalizeAuthor(meta.authorRaw).displayName)

        val doc = EpubParser.parseDocument(epubFile)
        assertEquals(1, doc.chapters.size)
        assertEquals("Arrival at Dawn", doc.chapters.first().title)
        val para = doc.chapters.first().blocks.filterIsInstance<DocBlock.Paragraph>().first()
        assertTrue(para.text.contains("brass compass"))
    }

    @Test
    fun plainTextAndRtfDecoding() {
        val rtfFile = File(tempFolder.root, "Author Name - Sample Notes.rtf")
        val rtfContent = """{\rtf1\ansi\ansicpg1251 {\fonttbl{\f0 Times;}} Hello world!\par Second line.}"""
        rtfFile.writeText(rtfContent, Charsets.US_ASCII)

        val doc = PlainTextParser.parseDocument(rtfFile, "RTF")
        val combined = doc.chapters.flatMap { it.blocks }.filterIsInstance<DocBlock.Paragraph>().joinToString(" ") { it.text }
        assertTrue(combined.contains("Hello world!"))
        assertTrue(combined.contains("Second line."))
    }

    @Test
    fun stressTest3000BooksMetadataParsingSpeed() {
        val dir = tempFolder.newFolder("library_3000")
        val sampleFb2Template = """
            <?xml version="1.0" encoding="utf-8"?>
            <FictionBook>
              <description>
                <title-info>
                  <author><first-name>Author</first-name><last-name>Number%d</last-name></author>
                  <book-title>Synthetic Book %d</book-title>
                  <lang>en</lang>
                  <sequence name="Series %d" number="%d"/>
                </title-info>
              </description>
              <body><section><p>Short sample paragraph for testing high speed indexing.</p></section></body>
            </FictionBook>
        """.trimIndent()

        val files = ArrayList<File>(3000)
        for (i in 1..3000) {
            val f = File(dir, "book_$i.fb2")
            f.writeText(sampleFb2Template.format(i % 120, i, i % 250, (i % 8) + 1), Charsets.UTF_8)
            files.add(f)
        }

        val startMs = System.currentTimeMillis()
        var parsed = 0
        for (f in files) {
            val m = Fb2Parser.parseMetadata(f, isZip = false)
            if (m.title.startsWith("Synthetic Book") && m.seriesName != null) parsed++
        }
        val elapsedMs = System.currentTimeMillis() - startMs

        assertEquals(3000, parsed)
        // Single-threaded parse of 3,000 FB2 metadata headers should finish well under 15 seconds
        assertTrue("Expected < 15000ms for 3000 FB2 metadata parses, took ${elapsedMs}ms", elapsedMs < 15_000L)
    }
}
