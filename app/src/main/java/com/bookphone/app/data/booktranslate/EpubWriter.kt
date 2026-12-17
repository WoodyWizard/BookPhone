package com.bookphone.app.data.booktranslate

import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.DocBlock
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object EpubWriter {

    fun writeEpub(
        outputFile: File,
        document: BookDocument,
        seriesName: String?,
        seriesIndex: Float?,
        annotation: String,
        coverBytes: ByteArray?,
        coverMimeType: String = "image/jpeg",
        sourceMap: Map<Int, Map<Int, String>> = emptyMap(),
        bilingualInline: Boolean = false
    ) {
        outputFile.parentFile?.mkdirs()
        val bookUuid = "urn:uuid:${UUID.randomUUID()}"
        val coverExt = when {
            coverMimeType.contains("png", true) -> "png"
            coverMimeType.contains("webp", true) -> "webp"
            else -> "jpg"
        }

        ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
            // 1. Uncompressed mimetype entry first (per EPUB specification)
            val mimeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val mimeEntry = ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimeBytes.size.toLong()
                compressedSize = mimeBytes.size.toLong()
                crc = CRC32().apply { update(mimeBytes) }.value
            }
            zos.putNextEntry(mimeEntry)
            zos.write(mimeBytes)
            zos.closeEntry()

            // 2. META-INF/container.xml
            writeUtf8Entry(
                zos,
                "META-INF/container.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
            )

            // 3. Optional cover image
            val hasCover = coverBytes != null && coverBytes.isNotEmpty()
            if (hasCover) {
                zos.putNextEntry(ZipEntry("OEBPS/cover.$coverExt"))
                zos.write(coverBytes)
                zos.closeEntry()
            }

            // 4. Chapters XHTML
            val manifestItems = StringBuilder()
            val spineItems = StringBuilder()
            val navPoints = StringBuilder()

            manifestItems.append("""    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""").append('\n')
            if (bilingualInline && sourceMap.isNotEmpty()) {
                val css = """
                    body { line-height: 1.55; }
                    p.bp-src { color: #6B645C; font-size: 0.88em; font-style: italic; margin: 0.15em 0 1.05em 0.6em; border-left: 2px solid #B5694B; padding-left: 0.65em; }
                """.trimIndent()
                writeUtf8Entry(zos, "OEBPS/bilingual.css", css)
                manifestItems.append("""    <item id="bilingual-css" href="bilingual.css" media-type="text/css"/>""").append('\n')
            }
            if (hasCover) {
                manifestItems.append(
                    """    <item id="cover-image" href="cover.$coverExt" media-type="$coverMimeType" properties="cover-image"/>"""
                ).append('\n')
            }

            document.chapters.forEachIndexed { idx, chapter ->
                val num = idx + 1
                val fileName = "ch%03d.xhtml".format(num)
                val itemId = "ch$num"

                manifestItems.append("""    <item id="$itemId" href="$fileName" media-type="application/xhtml+xml"/>""").append('\n')
                spineItems.append("""    <itemref idref="$itemId"/>""").append('\n')
                navPoints.append(
                    """    <navPoint id="navPoint-$num" playOrder="$num">
      <navLabel><text>${xmlEscape(chapter.title)}</text></navLabel>
      <content src="$fileName"/>
    </navPoint>"""
                ).append('\n')

                val bodyHtml = StringBuilder()
                val firstIsHeading = chapter.blocks.firstOrNull() is DocBlock.Heading
                if (!firstIsHeading && chapter.title.isNotBlank()) {
                    bodyHtml.append("  <h1>").append(xmlEscape(chapter.title)).append("</h1>\n")
                }
                val chSourceMap = sourceMap[idx].orEmpty()
                var paraCounter = 0
                for (block in chapter.blocks) {
                    when (block) {
                        is DocBlock.Heading -> {
                            val tag = if (block.level <= 1) "h1" else "h2"
                            bodyHtml.append("  <$tag>").append(xmlEscape(block.text)).append("</$tag>\n")
                        }
                        is DocBlock.Paragraph -> {
                            val srcForPara = block.sourceText ?: chSourceMap[paraCounter]
                            paraCounter++
                            bodyHtml.append("  <p>").append(xmlEscape(block.text)).append("</p>\n")
                            if (bilingualInline && !srcForPara.isNullOrBlank()) {
                                bodyHtml.append("  <p class=\"bp-src\" data-bp-src=\"1\">")
                                    .append(xmlEscape(srcForPara))
                                    .append("</p>\n")
                            }
                        }
                        is DocBlock.Quote -> {
                            bodyHtml.append("  <blockquote><p>").append(xmlEscape(block.text)).append("</p>")
                            if (!block.attribution.isNullOrBlank()) {
                                bodyHtml.append("<p>- ").append(xmlEscape(block.attribution)).append("</p>")
                            }
                            bodyHtml.append("</blockquote>\n")
                        }
                        is DocBlock.Poem -> {
                            bodyHtml.append("  <pre>").append(xmlEscape(block.lines.joinToString("\n"))).append("</pre>\n")
                        }
                        is DocBlock.Divider -> {
                            bodyHtml.append("  <hr/>\n")
                        }
                        is DocBlock.Image -> Unit
                    }
                }

                val cssLink = if (bilingualInline && sourceMap.isNotEmpty()) {
                    "\n  <link rel=\"stylesheet\" type=\"text/css\" href=\"bilingual.css\"/>"
                } else {
                    ""
                }
                val xhtml = """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="${xmlEscape(document.language)}">
<head>
  <title>${xmlEscape(chapter.title)}</title>
  <meta charset="UTF-8"/>$cssLink
</head>
<body>
$bodyHtml</body>
</html>"""
                writeUtf8Entry(zos, "OEBPS/$fileName", xhtml)
            }

            // 5. Optional 1:1 original paragraph alignment for offline "Peek Original"
            if (sourceMap.isNotEmpty()) {
                val rootJson = JSONObject()
                val chaptersJson = JSONObject()
                sourceMap.forEach { (chIdx, paras) ->
                    if (paras.isNotEmpty()) {
                        val pObj = JSONObject()
                        paras.forEach { (pIdx, origText) ->
                            pObj.put(pIdx.toString(), origText)
                        }
                        chaptersJson.put(chIdx.toString(), pObj)
                    }
                }
                rootJson.put("version", 1)
                rootJson.put("chapters", chaptersJson)
                writeUtf8Entry(zos, "OEBPS/bookphone-source-map.json", rootJson.toString())
            }

            // 6. OEBPS/toc.ncx
            val ncx = """<?xml version="1.0" encoding="UTF-8"?>
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
  <head>
    <meta name="dtb:uid" content="$bookUuid"/>
  </head>
  <docTitle><text>${xmlEscape(document.title)}</text></docTitle>
  <navMap>
$navPoints  </navMap>
</ncx>"""
            writeUtf8Entry(zos, "OEBPS/toc.ncx", ncx)

            // 6. OEBPS/content.opf
            val seriesMeta = StringBuilder()
            if (!seriesName.isNullOrBlank()) {
                seriesMeta.append("""    <meta name="calibre:series" content="${xmlEscape(seriesName)}"/>""").append('\n')
                if (seriesIndex != null) {
                    seriesMeta.append("""    <meta name="calibre:series_index" content="$seriesIndex"/>""").append('\n')
                }
            }
            val coverMeta = if (hasCover) """    <meta name="cover" content="cover-image"/>""" + "\n" else ""

            val opf = """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" unique-identifier="BookId" version="2.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">
    <dc:identifier id="BookId">$bookUuid</dc:identifier>
    <dc:title>${xmlEscape(document.title)}</dc:title>
    <dc:creator>${xmlEscape(document.author)}</dc:creator>
    <dc:language>${xmlEscape(document.language)}</dc:language>
    <dc:description>${xmlEscape(annotation)}</dc:description>
$coverMeta$seriesMeta  </metadata>
  <manifest>
$manifestItems  </manifest>
  <spine toc="ncx">
$spineItems  </spine>
</package>"""
            writeUtf8Entry(zos, "OEBPS/content.opf", opf)
        }
    }

    private fun writeUtf8Entry(zos: ZipOutputStream, name: String, text: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(text.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun xmlEscape(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch == '\n' || ch == '\r' || ch == '\t' || ch.code >= 0x20) sb.append(ch)
            }
        }
        return sb.toString()
    }
}
