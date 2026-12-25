package com.bookphone.app.data.parser

import com.bookphone.app.data.search.FullTextChunk
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URLDecoder
import java.util.Locale
import java.util.zip.ZipFile

object EpubParser {

    private val parserFactory: XmlPullParserFactory? by lazy {
        try {
            XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        } catch (_: Throwable) {
            null
        }
    }
    private val fullPathRegex = Regex("full-path\\s*=\\s*[\"']([^\"']+)[\"']")
    private val yearRegex = Regex("\\b(1[5-9]\\d{2}|20\\d{2})\\b")

    private data class OpfManifestItem(
        val id: String,
        val href: String,
        val mediaType: String,
        val properties: String
    )

    private data class OpfData(
        val opfDir: String,
        val title: String?,
        val author: String?,
        val language: String?,
        val description: String?,
        val seriesName: String?,
        val seriesIndex: Float?,
        val coverHref: String?,
        val subjects: List<String>,
        val publicationYear: Int?,
        val manifest: Map<String, OpfManifestItem>,
        val spineIds: List<String>,
        val ncxId: String?,
        val navHref: String?
    )

    fun parseMetadata(file: File): BookMetadata {
        return ZipFile(file).use { zip ->
            val opf = parseOpf(zip)
            val coverBytes = opf?.coverHref?.let { href ->
                readZipEntryBytes(zip, resolveZipPath(opf.opfDir, href))
            }
            val (fbTitle, fbAuthor, fbSeries) = MetadataNormalizer.parseFallbackFromFileName(file.name)
            val title = MetadataNormalizer.normalizeTitle(opf?.title ?: fbTitle, file.name)
            val authorRaw = opf?.author?.takeIf { it.isNotBlank() } ?: fbAuthor ?: ""
            val series = MetadataNormalizer.normalizeSeries(opf?.seriesName ?: fbSeries.first)
            val seriesIdx = opf?.seriesIndex ?: fbSeries.second
            val annotation = opf?.description?.let { FastTextExtractor.stripMarkupFast(it, 2000) }?.trim() ?: ""
            val lang = MetadataNormalizer.detectLanguage(opf?.language, "$title $annotation")
            val genres = opf?.subjects
                ?.map { it.trim() }
                ?.filter { it.length in 2..32 }
                ?.distinct()
                ?.take(5)
                ?.joinToString(", ")
                .orEmpty()
            val openingSnippet = extractOpeningSnippet(zip, opf)

            BookMetadata(
                title = title,
                authorRaw = authorRaw,
                seriesName = series,
                seriesIndex = seriesIdx,
                language = lang,
                annotation = annotation,
                coverBytes = coverBytes,
                genres = genres,
                publicationYear = opf?.publicationYear,
                openingSnippet = openingSnippet
            )
        }
    }

    /**
     * Zero-DOM, zero-image streaming chapter text extractor for Full-Text Search (FTS5).
     * Avoids Jsoup DOM trees and never decompresses embedded images from the EPUB archive.
     */
    fun extractChaptersTextFast(file: File, maxChunkChars: Int = 1400): List<FullTextChunk> {
        return ZipFile(file).use { zip ->
            val opf = parseOpf(zip) ?: return emptyList()
            val tocTitles = parseTocTitlesFast(zip, opf)
            val allChunks = mutableListOf<FullTextChunk>()
            var chapterIdx = 0

            for (idRef in opf.spineIds) {
                val item = opf.manifest[idRef] ?: continue
                val resolvedPath = resolveZipPath(opf.opfDir, item.href)
                val htmlBytes = readZipEntryBytes(zip, resolvedPath) ?: continue
                if (htmlBytes.isEmpty()) continue
                val html = String(htmlBytes, Charsets.UTF_8)
                val normalizedHref = item.href.substringBefore('#').lowercase(Locale.ROOT)
                val fallbackTitle = tocTitles[normalizedHref] ?: "Chapter ${chapterIdx + 1}"
                val (detectedHeading, chunks) = FastTextExtractor.extractHtmlChunksFast(
                    html = html,
                    chapterIndex = chapterIdx,
                    chapterTitle = fallbackTitle,
                    maxChunkChars = maxChunkChars
                )
                if (chunks.isNotEmpty()) {
                    val resolvedTitle = tocTitles[normalizedHref] ?: detectedHeading ?: fallbackTitle
                    if (resolvedTitle != fallbackTitle) {
                        for (c in chunks) {
                            allChunks.add(c.copy(chapterTitle = resolvedTitle))
                        }
                    } else {
                        allChunks.addAll(chunks)
                    }
                    chapterIdx++
                }
            }
            allChunks
        }
    }

    /**
     * Ultra-fast lexical sampler for the i+1 Vocabulary Compass:
     * Reads ONLY 3 substantive spine entries (at start, middle, 3/4), reading at most 18 KB per entry,
     * with zero Jsoup DOM construction and zero image decompression!
     */
    fun extractLexicalSampleFast(file: File, targetChars: Int = 13_500): String {
        return ZipFile(file).use { zip ->
            val opf = parseOpf(zip) ?: return ""
            val substantivePaths = opf.spineIds.mapNotNull { idRef ->
                val item = opf.manifest[idRef] ?: return@mapNotNull null
                val path = resolveZipPath(opf.opfDir, item.href)
                val entry = findZipEntry(zip, path) ?: return@mapNotNull null
                if (entry.size in 0L..900L) null else entry
            }.ifEmpty {
                opf.spineIds.mapNotNull { idRef ->
                    val item = opf.manifest[idRef] ?: return@mapNotNull null
                    findZipEntry(zip, resolveZipPath(opf.opfDir, item.href))
                }
            }
            if (substantivePaths.isEmpty()) return ""
            val n = substantivePaths.size
            val picked = linkedSetOf(0, n / 2, (n * 3) / 4).filter { it in 0 until n }
            val perSlice = (targetChars / picked.size.coerceAtLeast(1)).coerceAtLeast(3500)
            val sb = StringBuilder(targetChars + 512)
            for (idx in picked) {
                val entry = substantivePaths[idx]
                val bytes = readZipEntryPrefix(zip, entry, 20 * 1024)
                if (bytes.isEmpty()) continue
                val clean = FastTextExtractor.stripMarkupFast(String(bytes, Charsets.UTF_8), perSlice)
                if (clean.length >= 60) {
                    sb.append(clean).append('\n')
                }
                if (sb.length >= targetChars) break
            }
            sb.toString()
        }
    }

    fun parseDocument(file: File): BookDocument {
        return ZipFile(file).use { zip ->
            val opf = parseOpf(zip)
                ?: return BookDocument(
                    title = MetadataNormalizer.normalizeTitle(null, file.name),
                    author = "Unknown Author",
                    language = "unknown",
                    chapters = listOf(BookChapter(0, file.name, listOf(DocBlock.Paragraph("Unable to read EPUB structure."))))
                )

            val tocTitles = parseTocTitles(zip, opf)
            val sourceMap = parseBookPhoneSourceMap(zip)
            val chapters = mutableListOf<BookChapter>()
            val footnotes = mutableMapOf<String, String>()

            opf.spineIds.forEach { idRef ->
                val item = opf.manifest[idRef] ?: return@forEach
                val resolvedPath = resolveZipPath(opf.opfDir, item.href)
                val htmlBytes = readZipEntryBytes(zip, resolvedPath) ?: return@forEach
                val html = String(htmlBytes, Charsets.UTF_8)
                val doc = Jsoup.parse(html)
                val itemDir = resolvedPath.substringBeforeLast('/', "")

                // Collect EPUB3 asides/footnotes
                doc.select("aside[epub|type=footnote], aside[type=footnote], div.footnote, li[id^=fn]").forEach { fn ->
                    val id = fn.id().trim()
                    val txt = fn.text().trim()
                    if (id.isNotEmpty() && txt.isNotEmpty()) {
                        footnotes[id] = txt
                        fn.remove()
                    }
                }

                val blocks = mutableListOf<DocBlock>()
                val body = doc.body()
                extractBlocksFromElement(body, zip, itemDir, blocks)

                if (blocks.isNotEmpty()) {
                    val chIdx = chapters.size
                    val chSources = sourceMap[chIdx]
                    val finalBlocks = if (chSources != null && chSources.isNotEmpty()) {
                        var paraIdx = 0
                        blocks.map { blk ->
                            if (blk is DocBlock.Paragraph) {
                                val src = chSources[paraIdx]
                                paraIdx++
                                if (!src.isNullOrBlank()) blk.copy(sourceText = src) else blk
                            } else {
                                blk
                            }
                        }
                    } else {
                        blocks
                    }
                    val normalizedHref = item.href.substringBefore('#').lowercase(Locale.ROOT)
                    val chapterTitle = tocTitles[normalizedHref]
                        ?: finalBlocks.firstOrNull { it is DocBlock.Heading }?.let { (it as DocBlock.Heading).text }
                        ?: doc.title().takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
                        ?: "Chapter ${chIdx + 1}"
                    chapters.add(BookChapter(chIdx, chapterTitle, finalBlocks))
                }
            }

            val finalTitle = MetadataNormalizer.normalizeTitle(opf.title, file.name)
            val finalAuthor = MetadataNormalizer.normalizeAuthor(opf.author).displayName
            val sampleText = chapters.asSequence()
                .flatMap { it.blocks.asSequence() }
                .filterIsInstance<DocBlock.Paragraph>()
                .take(5)
                .joinToString(" ") { it.text }
            val finalLang = MetadataNormalizer.detectLanguage(opf.language, "$finalTitle $sampleText")

            BookDocument(
                title = finalTitle,
                author = finalAuthor,
                language = finalLang,
                chapters = chapters.ifEmpty {
                    listOf(BookChapter(0, finalTitle, listOf(DocBlock.Paragraph("This book contains no readable text."))))
                },
                footnotes = footnotes
            )
        }
    }

    private fun parseOpf(zip: ZipFile): OpfData? {
        val opfPath = findOpfPath(zip) ?: return null
        val opfStream = zip.getEntry(opfPath)?.let { zip.getInputStream(it) } ?: return null
        val opfDir = opfPath.substringBeforeLast('/', "")

        val parser = try {
            parserFactory?.newPullParser()
                ?: Class.forName("org.kxml2.io.KXmlParser").getDeclaredConstructor().newInstance() as XmlPullParser
        } catch (_: Throwable) {
            Class.forName("org.kxml2.io.KXmlParser").getDeclaredConstructor().newInstance() as XmlPullParser
        }

        var title: String? = null
        var author: String? = null
        var language: String? = null
        var description: String? = null
        var calibreSeries: String? = null
        var calibreIndex: Float? = null
        var epub3Series: String? = null
        var epub3Index: Float? = null
        var metaCoverId: String? = null
        var ncxId: String? = null
        val subjects = mutableListOf<String>()
        var publicationYear: Int? = null

        val manifest = linkedMapOf<String, OpfManifestItem>()
        val spineIds = mutableListOf<String>()

        var currentTag = ""
        var currentMetaProperty = ""
        val textBuf = StringBuilder()

        opfStream.use { stream ->
            parser.setInput(InputStreamReader(stream, Charsets.UTF_8))
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val tag = localName(parser.name)
                        currentTag = tag
                        textBuf.clear()
                        when (tag) {
                            "meta" -> {
                                val name = parser.getAttributeValue(null, "name")?.lowercase(Locale.ROOT)
                                val content = parser.getAttributeValue(null, "content")?.trim()
                                currentMetaProperty = parser.getAttributeValue(null, "property")?.lowercase(Locale.ROOT) ?: ""
                                when (name) {
                                    "cover" -> if (!content.isNullOrBlank()) metaCoverId = content
                                    "calibre:series" -> if (!content.isNullOrBlank()) calibreSeries = content
                                    "calibre:series_index" -> calibreIndex = content?.replace(',', '.')?.toFloatOrNull()
                                }
                            }
                            "item" -> {
                                val id = parser.getAttributeValue(null, "id") ?: ""
                                val href = decodeHref(parser.getAttributeValue(null, "href") ?: "")
                                val mediaType = parser.getAttributeValue(null, "media-type") ?: ""
                                val props = parser.getAttributeValue(null, "properties") ?: ""
                                if (id.isNotBlank() && href.isNotBlank()) {
                                    manifest[id] = OpfManifestItem(id, href, mediaType, props)
                                }
                            }
                            "spine" -> {
                                ncxId = parser.getAttributeValue(null, "toc")
                            }
                            "itemref" -> {
                                val idRef = parser.getAttributeValue(null, "idref")
                                val linear = parser.getAttributeValue(null, "linear")
                                if (!idRef.isNullOrBlank() && linear != "no") {
                                    spineIds.add(idRef)
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        textBuf.append(parser.text ?: "")
                    }
                    XmlPullParser.END_TAG -> {
                        val tag = localName(parser.name)
                        val value = textBuf.toString().trim()
                        if (value.isNotEmpty()) {
                            when (tag) {
                                "title" -> if (title == null) title = value
                                "creator" -> if (author == null) author = value
                                "language" -> if (language == null) language = value
                                "description" -> if (description == null) description = value
                                "subject" -> subjects.add(value)
                                "date" -> if (publicationYear == null) {
                                    publicationYear = yearRegex
                                        .find(value)?.groupValues?.getOrNull(1)?.toIntOrNull()
                                }
                                "meta" -> {
                                    when (currentMetaProperty) {
                                        "belongs-to-collection" -> if (epub3Series == null) epub3Series = value
                                        "group-position" -> if (epub3Index == null) epub3Index = value.replace(',', '.').toFloatOrNull()
                                    }
                                }
                            }
                        }
                        currentTag = ""
                        currentMetaProperty = ""
                    }
                }
                event = try {
                    parser.next()
                } catch (_: Throwable) {
                    break
                }
            }
        }

        val coverHref = resolveCoverHref(manifest, metaCoverId)
        val navHref = manifest.values.firstOrNull { it.properties.contains("nav") }?.href

        return OpfData(
            opfDir = opfDir,
            title = title,
            author = author,
            language = language,
            description = description,
            seriesName = calibreSeries ?: epub3Series,
            seriesIndex = calibreIndex ?: epub3Index,
            coverHref = coverHref,
            subjects = subjects,
            publicationYear = publicationYear,
            manifest = manifest,
            spineIds = spineIds,
            ncxId = ncxId,
            navHref = navHref
        )
    }

    private fun resolveCoverHref(manifest: Map<String, OpfManifestItem>, metaCoverId: String?): String? {
        metaCoverId?.let { id ->
            manifest[id]?.let { item ->
                if (item.mediaType.startsWith("image/", ignoreCase = true)) return item.href
            }
        }
        manifest.values.firstOrNull { it.properties.contains("cover-image") }?.let { return it.href }
        manifest.values.firstOrNull {
            it.mediaType.startsWith("image/", ignoreCase = true) &&
                (it.id.contains("cover", ignoreCase = true) || it.href.contains("cover", ignoreCase = true))
        }?.let { return it.href }
        return null
    }

    private fun findOpfPath(zip: ZipFile): String? {
        zip.getEntry("META-INF/container.xml")?.let { entry ->
            try {
                val xml = zip.getInputStream(entry).bufferedReader().use { it.readText() }
                val match = fullPathRegex.find(xml)
                val path = match?.groupValues?.getOrNull(1)
                if (!path.isNullOrBlank() && zip.getEntry(path) != null) return path
            } catch (_: Throwable) {
            }
        }
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (!e.isDirectory && e.name.lowercase(Locale.ROOT).endsWith(".opf")) {
                return e.name
            }
        }
        return null
    }

    private fun parseTocTitles(zip: ZipFile, opf: OpfData): Map<String, String> {
        val map = mutableMapOf<String, String>()
        // Try EPUB3 nav first
        opf.navHref?.let { navHref ->
            val path = resolveZipPath(opf.opfDir, navHref)
            readZipEntryBytes(zip, path)?.let { bytes ->
                val doc = Jsoup.parse(String(bytes, Charsets.UTF_8))
                doc.select("nav a[href]").forEach { a ->
                    val href = decodeHref(a.attr("href")).substringBefore('#').lowercase(Locale.ROOT)
                    val label = a.text().trim()
                    if (href.isNotEmpty() && label.isNotEmpty() && !map.containsKey(href)) {
                        map[href] = label
                    }
                }
            }
        }
        // Fallback to EPUB2 NCX
        if (map.isEmpty()) {
            val ncxItem = opf.ncxId?.let { opf.manifest[it] }
                ?: opf.manifest.values.firstOrNull { it.mediaType.contains("dtbncx") || it.href.endsWith(".ncx", true) }
            ncxItem?.let { item ->
                val path = resolveZipPath(opf.opfDir, item.href)
                readZipEntryBytes(zip, path)?.let { bytes ->
                    val doc = Jsoup.parse(String(bytes, Charsets.UTF_8), "", org.jsoup.parser.Parser.xmlParser())
                    doc.select("navPoint").forEach { np ->
                        val label = np.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                        val src = decodeHref(np.selectFirst("content")?.attr("src").orEmpty())
                            .substringBefore('#').lowercase(Locale.ROOT)
                        if (src.isNotEmpty() && label.isNotEmpty() && !map.containsKey(src)) {
                            map[src] = label
                        }
                    }
                }
            }
        }
        return map
    }

    private fun extractBlocksFromElement(
        root: Element,
        zip: ZipFile,
        itemDir: String,
        out: MutableList<DocBlock>
    ) {
        var lastWasHeading = false
        fun walk(el: Element) {
            for (child in el.children()) {
                when (child.tagName().lowercase(Locale.ROOT)) {
                    "h1", "h2", "h3", "h4" -> {
                        val txt = child.text().trim()
                        if (txt.isNotEmpty()) {
                            val level = child.tagName().drop(1).toIntOrNull() ?: 2
                            out.add(DocBlock.Heading(txt, level))
                            lastWasHeading = true
                        }
                    }
                    "p", "li" -> {
                        // Bilingual EPUB source-curtain paragraphs attach directly to the preceding DocBlock.Paragraph
                        if (child.hasClass("bp-src") || child.attr("data-bp-src") == "1") {
                            val srcTxt = child.text().trim()
                            if (srcTxt.isNotEmpty()) {
                                val lastIdx = out.indexOfLast { it is DocBlock.Paragraph }
                                if (lastIdx >= 0) {
                                    val prev = out[lastIdx] as DocBlock.Paragraph
                                    out[lastIdx] = prev.copy(sourceText = srcTxt)
                                }
                            }
                            continue
                        }
                        // Extract inline images if paragraph only wraps an image
                        val imgs = child.select("img, image")
                        val (text, spans) = flattenInline(child)
                        if (text.isNotEmpty()) {
                            out.add(DocBlock.Paragraph(text, spans, isFirstAfterHeading = lastWasHeading))
                            lastWasHeading = false
                        }
                        imgs.forEach { img ->
                            val src = img.attr("src").ifBlank { img.attr("xlink:href") }
                            if (src.isNotBlank()) {
                                readZipEntryBytes(zip, resolveZipPath(itemDir, decodeHref(src)))?.let { bytes ->
                                    if (bytes.isNotEmpty()) out.add(DocBlock.Image(bytes))
                                }
                            }
                        }
                    }
                    "blockquote" -> {
                        val txt = child.text().trim()
                        if (txt.isNotEmpty()) {
                            out.add(DocBlock.Quote(txt))
                            lastWasHeading = false
                        }
                    }
                    "hr" -> {
                        if (out.lastOrNull() !is DocBlock.Divider) out.add(DocBlock.Divider)
                    }
                    "img", "image" -> {
                        val src = child.attr("src").ifBlank { child.attr("xlink:href") }
                        if (src.isNotBlank()) {
                            readZipEntryBytes(zip, resolveZipPath(itemDir, decodeHref(src)))?.let { bytes ->
                                if (bytes.isNotEmpty()) out.add(DocBlock.Image(bytes))
                            }
                        }
                    }
                    "pre" -> {
                        val lines = child.wholeText().lines().map { it.trimEnd() }.filter { it.isNotBlank() }
                        if (lines.isNotEmpty()) out.add(DocBlock.Poem(lines))
                    }
                    "script", "style", "nav" -> Unit
                    else -> {
                        // Container tags (div, section, article, ul, ol, etc.): recurse if they have block children, else treat as paragraph
                        val hasBlockChildren = child.children().any {
                            it.tagName().lowercase(Locale.ROOT) in setOf(
                                "p", "div", "section", "article", "h1", "h2", "h3", "h4",
                                "blockquote", "ul", "ol", "li", "hr", "figure", "img", "table"
                            )
                        }
                        if (hasBlockChildren) {
                            walk(child)
                        } else {
                            val (text, spans) = flattenInline(child)
                            if (text.isNotEmpty()) {
                                out.add(DocBlock.Paragraph(text, spans, isFirstAfterHeading = lastWasHeading))
                                lastWasHeading = false
                            }
                        }
                    }
                }
            }
        }
        walk(root)
    }

    private fun flattenInline(element: Element): Pair<String, List<InlineSpan>> {
        val sb = StringBuilder()
        val spans = mutableListOf<InlineSpan>()

        fun visit(node: Node) {
            when (node) {
                is TextNode -> {
                    val t = node.text()
                    if (t.isNotEmpty()) sb.append(t)
                }
                is Element -> {
                    val tag = node.tagName().lowercase(Locale.ROOT)
                    if (tag == "br") {
                        sb.append('\n')
                        return
                    }
                    val start = sb.length
                    for (c in node.childNodes()) visit(c)
                    val end = sb.length
                    if (end > start) {
                        when (tag) {
                            "b", "strong" -> spans.add(InlineSpan(start, end, InlineStyle.BOLD))
                            "i", "em", "cite" -> spans.add(InlineSpan(start, end, InlineStyle.ITALIC))
                            "code" -> spans.add(InlineSpan(start, end, InlineStyle.CODE))
                            "a" -> {
                                val href = node.attr("href")
                                val epubType = node.attr("epub:type")
                                if (epubType.contains("noteref") || href.contains("#")) {
                                    val refId = href.substringAfter('#', "").trim().takeIf { it.isNotEmpty() }
                                    if (refId != null && (end - start) <= 8) {
                                        spans.add(InlineSpan(start, end, InlineStyle.FOOTNOTE_REF, refId))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        for (c in element.childNodes()) visit(c)

        // Normalize runs of whitespace while preserving span offsets
        val raw = sb.toString()
        val out = StringBuilder(raw.length)
        val map = IntArray(raw.length + 1)
        var prevSpace = true
        for (i in raw.indices) {
            map[i] = out.length
            val ch = raw[i]
            if (ch == '\n') {
                if (out.isNotEmpty() && out[out.length - 1] != '\n') out.append('\n')
                prevSpace = true
            } else if (ch.isWhitespace()) {
                if (!prevSpace) {
                    out.append(' ')
                    prevSpace = true
                }
            } else {
                out.append(ch)
                prevSpace = false
            }
        }
        map[raw.length] = out.length
        while (out.isNotEmpty() && out[out.length - 1].isWhitespace()) out.setLength(out.length - 1)
        val len = out.length
        val mapped = spans.mapNotNull { sp ->
            val s = map[sp.start.coerceIn(0, raw.length)].coerceAtMost(len)
            val e = map[sp.end.coerceIn(0, raw.length)].coerceAtMost(len)
            if (e > s) sp.copy(start = s, end = e) else null
        }
        return out.toString() to mapped
    }

    private fun parseTocTitlesFast(zip: ZipFile, opf: OpfData): Map<String, String> {
        val map = HashMap<String, String>()
        val ncxItem = opf.ncxId?.let { opf.manifest[it] }
            ?: opf.manifest.values.firstOrNull { it.mediaType.contains("dtbncx") || it.href.endsWith(".ncx", true) }
        if (ncxItem != null) {
            val entry = findZipEntry(zip, resolveZipPath(opf.opfDir, ncxItem.href))
            if (entry != null) {
                try {
                    val parser = parserFactory?.newPullParser()
                        ?: Class.forName("org.kxml2.io.KXmlParser").getDeclaredConstructor().newInstance() as XmlPullParser
                    zip.getInputStream(entry).use { ins ->
                        parser.setInput(InputStreamReader(ins, Charsets.UTF_8))
                        var inNavLabel = false
                        var inText = false
                        var curLabel = ""
                        var event = parser.eventType
                        while (event != XmlPullParser.END_DOCUMENT) {
                            when (event) {
                                XmlPullParser.START_TAG -> when (localName(parser.name)) {
                                    "navlabel" -> { inNavLabel = true; curLabel = "" }
                                    "text" -> if (inNavLabel) inText = true
                                    "content" -> {
                                        val src = decodeHref(parser.getAttributeValue(null, "src") ?: "")
                                            .substringBefore('#').lowercase(Locale.ROOT)
                                        if (src.isNotEmpty() && curLabel.isNotBlank() && !map.containsKey(src)) {
                                            map[src] = curLabel.trim()
                                        }
                                    }
                                }
                                XmlPullParser.TEXT -> if (inText) {
                                    curLabel += parser.text.orEmpty()
                                }
                                XmlPullParser.END_TAG -> when (localName(parser.name)) {
                                    "text" -> inText = false
                                    "navlabel" -> inNavLabel = false
                                }
                            }
                            event = parser.next()
                        }
                    }
                } catch (_: Throwable) {
                }
            }
        }
        return map
    }

    private fun findZipEntry(zip: ZipFile, path: String): java.util.zip.ZipEntry? {
        return zip.getEntry(path)
            ?: zip.getEntry(path.removePrefix("/"))
            ?: run {
                val lower = path.lowercase(Locale.ROOT)
                val all = zip.entries()
                var found: java.util.zip.ZipEntry? = null
                while (all.hasMoreElements()) {
                    val e = all.nextElement()
                    if (e.name.lowercase(Locale.ROOT) == lower) {
                        found = e
                        break
                    }
                }
                found
            }
    }

    private fun readZipEntryPrefix(zip: ZipFile, entry: java.util.zip.ZipEntry, maxBytes: Int): ByteArray {
        val out = ByteArray(maxBytes)
        var total = 0
        zip.getInputStream(entry).use { ins ->
            while (total < maxBytes) {
                val n = ins.read(out, total, maxBytes - total)
                if (n <= 0) break
                total += n
            }
        }
        return if (total == maxBytes) out else out.copyOf(total)
    }

    private fun readZipEntryBytes(zip: ZipFile, path: String): ByteArray? {
        val entry = findZipEntry(zip, path) ?: return null
        return zip.getInputStream(entry).use(InputStream::readBytes)
    }

    private fun resolveZipPath(baseDir: String, relative: String): String {
        val cleanRel = relative.substringBefore('#').removePrefix("./")
        val combined = if (baseDir.isBlank() || cleanRel.startsWith("/")) cleanRel.removePrefix("/") else "$baseDir/$cleanRel"
        val parts = ArrayDeque<String>()
        for (seg in combined.split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun decodeHref(href: String): String {
        return try {
            URLDecoder.decode(href, "UTF-8")
        } catch (_: Throwable) {
            href
        }
    }

    private fun extractOpeningSnippet(zip: ZipFile, opf: OpfData?): String {
        if (opf == null) return ""
        return try {
            for (idRef in opf.spineIds.take(3)) {
                val item = opf.manifest[idRef] ?: continue
                val path = resolveZipPath(opf.opfDir, item.href)
                val entry = findZipEntry(zip, path) ?: continue
                val bytes = readZipEntryPrefix(zip, entry, 12 * 1024)
                if (bytes.isEmpty()) continue
                val text = FastTextExtractor.stripMarkupFast(String(bytes, Charsets.UTF_8), 420)
                if (text.length >= 60) return text.take(360)
            }
            ""
        } catch (_: Throwable) {
            ""
        }
    }

    /**
     * Reads optional 1:1 original-text alignment bundled by BookPhone's AI translator/adapter
     * inside OEBPS/bookphone-source-map.json for instant offline "Peek Original" in Reader.
     */
    private fun parseBookPhoneSourceMap(zip: ZipFile): Map<Int, Map<Int, String>> {
        val bytes = readZipEntryBytes(zip, "OEBPS/bookphone-source-map.json")
            ?: readZipEntryBytes(zip, "bookphone-source-map.json")
            ?: return emptyMap()
        return try {
            val root = org.json.JSONObject(String(bytes, Charsets.UTF_8))
            val chaptersObj = root.optJSONObject("chapters") ?: return emptyMap()
            val out = mutableMapOf<Int, Map<Int, String>>()
            val chKeys = chaptersObj.keys()
            while (chKeys.hasNext()) {
                val chKey = chKeys.next()
                val chIdx = chKey.toIntOrNull() ?: continue
                val paraObj = chaptersObj.optJSONObject(chKey) ?: continue
                val pMap = mutableMapOf<Int, String>()
                val pKeys = paraObj.keys()
                while (pKeys.hasNext()) {
                    val pk = pKeys.next()
                    val pIdx = pk.toIntOrNull() ?: continue
                    val src = paraObj.optString(pk).trim()
                    if (src.isNotEmpty()) pMap[pIdx] = src
                }
                if (pMap.isNotEmpty()) out[chIdx] = pMap
            }
            out
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun localName(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val idx = raw.indexOf(':')
        return (if (idx >= 0) raw.substring(idx + 1) else raw).lowercase(Locale.ROOT)
    }
}
