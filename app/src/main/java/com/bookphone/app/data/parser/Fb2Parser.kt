package com.bookphone.app.data.parser

import com.bookphone.app.data.search.FullTextChunk
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.Base64
import java.util.Locale
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

object Fb2Parser {

    private val parserFactory: XmlPullParserFactory? by lazy {
        try {
            XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
        } catch (_: Throwable) {
            null
        }
    }

    fun parseMetadata(file: File, isZip: Boolean): BookMetadata {
        if (!isZip) {
            val (meta, coverId) = FileInputStream(file).use { fis ->
                parseMetadataHeaderOnly(BufferedInputStream(fis, 32 * 1024), file.name)
            }
            if (meta.coverBytes == null && !coverId.isNullOrBlank()) {
                val tailCover = FastTextExtractor.extractFb2CoverBytesFromFileTail(file, coverId)
                if (tailCover != null) return meta.copy(coverBytes = tailCover)
            }
            return meta
        }
        return try {
            ZipFile(file).use { zip ->
                val fb2Entry = findFb2ZipEntry(zip) ?: return fallbackMetadata(file.name)
                zip.getInputStream(fb2Entry).use { ins ->
                    parseMetadataFromFb2Stream(ins, file.name)
                }
            }
        } catch (_: Throwable) {
            openFb2Stream(file, isZip = true) { stream ->
                parseMetadataFromFb2Stream(stream, file.name)
            }
        }
    }

    fun parseMetadataFromStream(rawStream: InputStream, fileName: String, isZip: Boolean = false): BookMetadata {
        if (isZip) {
            ZipInputStream(BufferedInputStream(rawStream, 64 * 1024)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(".fb2")) {
                        return parseMetadataFromFb2Stream(zis, fileName)
                    }
                    entry = zis.nextEntry
                }
            }
            return fallbackMetadata(fileName)
        }
        return parseMetadataFromFb2Stream(rawStream, fileName)
    }

    /**
     * Zero-image, zero-span streaming chapter chunk extractor for Full-Text Search (FTS5).
     * Stops immediately at `</body>`, completely skipping Base64 `<binary>` image blocks!
     */
    fun extractChaptersTextFast(
        file: File,
        isZip: Boolean,
        maxChunkChars: Int = 1400
    ): List<FullTextChunk> {
        if (isZip) {
            return try {
                ZipFile(file).use { zip ->
                    val entry = findFb2ZipEntry(zip) ?: return emptyList()
                    zip.getInputStream(entry).use { ins ->
                        extractChaptersTextFastFromFb2Stream(ins, maxChunkChars)
                    }
                }
            } catch (_: Throwable) {
                openFb2Stream(file, isZip = true) { stream ->
                    extractChaptersTextFastFromFb2Stream(stream, maxChunkChars)
                }
            }
        }
        return FileInputStream(file).use { fis ->
            extractChaptersTextFastFromFb2Stream(BufferedInputStream(fis, 64 * 1024), maxChunkChars)
        }
    }

    fun extractChaptersTextFastFromStream(
        rawStream: InputStream,
        isZip: Boolean,
        maxChunkChars: Int = 1400
    ): List<FullTextChunk> {
        if (isZip) {
            ZipInputStream(BufferedInputStream(rawStream, 64 * 1024)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(".fb2")) {
                        return extractChaptersTextFastFromFb2Stream(zis, maxChunkChars)
                    }
                    entry = zis.nextEntry
                }
            }
            return emptyList()
        }
        return extractChaptersTextFastFromFb2Stream(rawStream, maxChunkChars)
    }

    /**
     * Ultra-fast lexical text sampler for the i+1 Vocabulary Compass:
     * - Uncompressed `.fb2`: samples 3 x 12 KB windows via RandomAccessFile (< 0.5 ms!).
     * - `.fb2.zip` / Stream: stops reading as soon as [targetChars] of body prose are extracted.
     */
    fun extractLexicalSampleFast(file: File, isZip: Boolean, targetChars: Int = 13_500): String {
        if (!isZip && file.isFile) {
            val len = file.length()
            if (len > 48_000L) {
                try {
                    RandomAccessFile(file, "r").use { raf ->
                        val head = ByteArray(512)
                        val headN = raf.read(head)
                        val charset = FastTextExtractor.detectXmlCharset(head, headN.coerceAtLeast(0))
                        // Estimate where <binary> images begin (most FB2 files have text in first 60-85%)
                        val textCap = (len * 75L / 100L).coerceAtLeast(24_000L)
                        val positions = longArrayOf(
                            minOf(8192L, textCap / 6L),
                            textCap / 2L,
                            (textCap * 3L) / 4L
                        )
                        val winBuf = ByteArray(14 * 1024)
                        val sb = StringBuilder(targetChars + 512)
                        val perSlice = targetChars / 3
                        for (pos in positions) {
                            if (pos >= len) continue
                            raf.seek(pos)
                            val n = raf.read(winBuf)
                            if (n <= 0) continue
                            val raw = String(winBuf, 0, n, charset)
                            // Trim partial opening/closing XML tags at window boundaries
                            val safeStart = raw.indexOf('>').let { if (it in 0..200) it + 1 else 0 }
                            val safeEnd = raw.lastIndexOf('<').let { if (it > safeStart) it else raw.length }
                            val clean = FastTextExtractor.stripMarkupFast(raw.substring(safeStart, safeEnd), perSlice)
                            if (clean.length >= 80) {
                                sb.append(clean).append('\n')
                            }
                            if (sb.length >= targetChars) break
                        }
                        if (sb.length >= 600) return sb.toString()
                    }
                } catch (_: Throwable) {
                }
            }
        }
        return if (isZip) {
            try {
                ZipFile(file).use { zip ->
                    val entry = findFb2ZipEntry(zip) ?: return ""
                    zip.getInputStream(entry).use { ins ->
                        extractLexicalSampleFromFb2Stream(ins, targetChars)
                    }
                }
            } catch (_: Throwable) {
                ""
            }
        } else {
            FileInputStream(file).use { fis ->
                extractLexicalSampleFromFb2Stream(BufferedInputStream(fis, 32 * 1024), targetChars)
            }
        }
    }

    fun extractLexicalSampleFastFromStream(
        rawStream: InputStream,
        isZip: Boolean,
        targetChars: Int = 13_500
    ): String {
        if (isZip) {
            ZipInputStream(BufferedInputStream(rawStream, 32 * 1024)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(".fb2")) {
                        return extractLexicalSampleFromFb2Stream(zis, targetChars)
                    }
                    entry = zis.nextEntry
                }
            }
            return ""
        }
        return extractLexicalSampleFromFb2Stream(rawStream, targetChars)
    }

    private fun findFb2ZipEntry(zip: ZipFile): java.util.zip.ZipEntry? {
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val e = entries.nextElement()
            if (!e.isDirectory && e.name.lowercase(Locale.ROOT).endsWith(".fb2")) {
                return e
            }
        }
        return null
    }

    fun parseDocument(file: File, isZip: Boolean): BookDocument {
        return openFb2Stream(file, isZip) { stream ->
            parseDocumentFromStream(stream, file.name)
        }
    }

    fun parseDocumentFromStream(rawStream: InputStream, fileName: String, isZip: Boolean = false): BookDocument {
        if (isZip) {
            ZipInputStream(BufferedInputStream(rawStream)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(".fb2")) {
                        return parseDocumentFromFb2Stream(zis, fileName)
                    }
                    entry = zis.nextEntry
                }
            }
            return BookDocument(
                title = MetadataNormalizer.normalizeTitle(null, fileName),
                author = "Unknown Author",
                language = "unknown",
                chapters = emptyList()
            )
        }
        return parseDocumentFromFb2Stream(rawStream, fileName)
    }

    private inline fun <T> openFb2Stream(file: File, isZip: Boolean, block: (InputStream) -> T): T {
        if (isZip) {
            FileInputStream(file).use { fis ->
                ZipInputStream(BufferedInputStream(fis)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(".fb2")) {
                            return block(zis)
                        }
                        entry = zis.nextEntry
                    }
                }
            }
            throw IllegalArgumentException("No .fb2 entry found inside ${file.name}")
        }
        return FileInputStream(file).use { fis -> block(BufferedInputStream(fis)) }
    }

    private fun detectCharset(buffered: BufferedInputStream): Charset {
        buffered.mark(512)
        val header = ByteArray(512)
        val read = buffered.read(header)
        buffered.reset()
        if (read <= 0) return Charsets.UTF_8
        return FastTextExtractor.detectXmlCharset(header, read)
    }

    private fun parseMetadataFromFb2Stream(rawStream: InputStream, fileName: String): BookMetadata {
        val buffered = if (rawStream is BufferedInputStream) rawStream else BufferedInputStream(rawStream, 64 * 1024)
        // Mark up to 96 KB so if the cover appears after opening snippet we can drop out of XmlPullParser
        // and scan the raw byte stream directly without XML-parsing the entire novel body!
        val (meta, coverId) = parseMetadataHeaderOnly(buffered, fileName)
        if (meta.coverBytes != null || coverId.isNullOrBlank()) {
            return meta
        }
        val coverBytes = FastTextExtractor.extractFb2CoverBytesFromStream(buffered, coverId)
        return if (coverBytes != null) meta.copy(coverBytes = coverBytes) else meta
    }

    /**
     * Parses ONLY `<description>` + first 360 chars of `<body>` and stops immediately.
     * Never XML-parses the rest of the novel!
     */
    private fun parseMetadataHeaderOnly(
        buffered: BufferedInputStream,
        fileName: String
    ): Pair<BookMetadata, String?> {
        val charset = detectCharset(buffered)

        val parser = createPullParser()
        // Use a small 4 KB reader buffer so we don't over-consume bytes ahead of raw stream fallback!
        val reader = BufferedReader(InputStreamReader(buffered, charset), 4 * 1024)
        parser.setInput(reader)

        var inTitleInfo = false
        var inSrcTitleInfo = false
        var inAuthor = false
        var inAnnotation = false
        var inCoverpage = false
        var inBody = false
        var inBodyParagraph = false
        var currentTag = ""

        var bookTitle: String? = null
        var originalTitle: String? = null
        val genres = linkedSetOf<String>()
        var publicationYear: Int? = null
        val authors = mutableListOf<String>()
        var firstName = ""
        var middleName = ""
        var lastName = ""
        var nickname = ""
        var seriesName: String? = null
        var seriesIndex: Float? = null
        var lang: String? = null
        val annotationBuilder = StringBuilder()
        val openingBuilder = StringBuilder()
        var coverId: String? = null
        var coverBytes: ByteArray? = null
        var pastDescription = false

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = localName(parser.name)
                    if (pastDescription) {
                        when (tag) {
                            "body" -> if (!inBody) inBody = true
                            "p" -> if (inBody && openingBuilder.length < 360) inBodyParagraph = true
                            "binary" -> if (!coverId.isNullOrBlank()) {
                                val binId = parser.getAttributeValue(null, "id")?.trim()
                                if (binId.equals(coverId, ignoreCase = true)) {
                                    val rawB64 = try {
                                        parser.nextText()
                                    } catch (_: Throwable) {
                                        ""
                                    }
                                    coverBytes = decodeBase64Safe(rawB64)
                                    break
                                }
                            }
                        }
                    } else {
                        currentTag = tag
                        when {
                            tag == "title-info" -> inTitleInfo = true
                            tag == "src-title-info" -> inSrcTitleInfo = true
                            inTitleInfo && tag == "author" -> {
                                inAuthor = true
                                firstName = ""; middleName = ""; lastName = ""; nickname = ""
                            }
                            inTitleInfo && tag == "annotation" -> inAnnotation = true
                            inTitleInfo && tag == "coverpage" -> inCoverpage = true
                            inTitleInfo && tag == "date" && publicationYear == null -> {
                                val valAttr = parser.getAttributeValue(null, "value")
                                publicationYear = extractYear(valAttr)
                            }
                            inTitleInfo && tag == "sequence" && seriesName == null -> {
                                val nameAttr = parser.getAttributeValue(null, "name")
                                val numAttr = parser.getAttributeValue(null, "number")
                                seriesName = MetadataNormalizer.normalizeSeries(nameAttr)
                                seriesIndex = numAttr?.replace(',', '.')?.toFloatOrNull()
                            }
                            inCoverpage && tag == "image" && coverId == null -> {
                                val href = findHrefAttribute(parser)
                                if (!href.isNullOrBlank()) {
                                    coverId = href.removePrefix("#").trim()
                                }
                            }
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (pastDescription) {
                        if (inBodyParagraph && openingBuilder.length < 360) {
                            val text = parser.text?.trim() ?: ""
                            if (text.isNotEmpty()) {
                                if (openingBuilder.isNotEmpty()) openingBuilder.append(' ')
                                openingBuilder.append(text)
                            }
                        }
                    } else if (inTitleInfo) {
                        val text = parser.text?.trim() ?: ""
                        if (text.isNotEmpty()) {
                            when {
                                inAuthor && currentTag == "first-name" -> firstName = appendSpaced(firstName, text)
                                inAuthor && currentTag == "middle-name" -> middleName = appendSpaced(middleName, text)
                                inAuthor && currentTag == "last-name" -> lastName = appendSpaced(lastName, text)
                                inAuthor && currentTag == "nickname" -> nickname = appendSpaced(nickname, text)
                                !inAuthor && !inAnnotation && currentTag == "book-title" -> {
                                    bookTitle = appendSpaced(bookTitle ?: "", text)
                                }
                                !inAuthor && currentTag == "genre" -> {
                                    val mapped = mapFb2Genre(text)
                                    if (mapped.isNotBlank()) genres.add(mapped)
                                }
                                !inAuthor && currentTag == "date" && publicationYear == null -> {
                                    publicationYear = extractYear(text)
                                }
                                !inAuthor && currentTag == "lang" && lang == null -> lang = text
                                inAnnotation -> {
                                    if (annotationBuilder.isNotEmpty()) annotationBuilder.append(' ')
                                    annotationBuilder.append(text)
                                }
                            }
                        }
                    } else if (inSrcTitleInfo) {
                        val text = parser.text?.trim() ?: ""
                        if (text.isNotEmpty() && currentTag == "book-title") {
                            originalTitle = appendSpaced(originalTitle ?: "", text)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = localName(parser.name)
                    if (pastDescription) {
                        if (tag == "p") {
                            inBodyParagraph = false
                            if (openingBuilder.length >= 260) break
                        } else if (tag == "body") {
                            inBody = false
                            break
                        }
                    } else {
                        when {
                            inTitleInfo && tag == "author" -> {
                                val full = listOf(firstName, middleName, lastName)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" ")
                                    .ifBlank { nickname }
                                if (full.isNotBlank()) authors.add(full)
                                inAuthor = false
                            }
                            inTitleInfo && tag == "annotation" -> inAnnotation = false
                            inTitleInfo && tag == "coverpage" -> inCoverpage = false
                            tag == "title-info" -> inTitleInfo = false
                            tag == "src-title-info" -> inSrcTitleInfo = false
                            tag == "description" -> {
                                pastDescription = true
                            }
                        }
                        currentTag = ""
                    }
                }
            }
            event = try {
                parser.next()
            } catch (_: Throwable) {
                break
            }
        }

        val (fbTitle, fbAuthor, fbSeries) = MetadataNormalizer.parseFallbackFromFileName(fileName)
        val finalTitle = MetadataNormalizer.normalizeTitle(bookTitle ?: fbTitle, fileName)
        val finalAuthorRaw = authors.firstOrNull()?.takeIf { it.isNotBlank() } ?: fbAuthor ?: ""
        val finalSeries = seriesName ?: MetadataNormalizer.normalizeSeries(fbSeries.first)
        val finalSeriesIdx = seriesIndex ?: fbSeries.second
        val finalAnnotation = annotationBuilder.toString().trim().take(2000)
        val detectedLang = MetadataNormalizer.detectLanguage(lang, "$finalTitle $finalAnnotation")

        return BookMetadata(
            title = finalTitle,
            authorRaw = finalAuthorRaw,
            seriesName = finalSeries,
            seriesIndex = finalSeriesIdx,
            language = detectedLang,
            annotation = finalAnnotation,
            coverBytes = coverBytes,
            genres = genres.take(5).joinToString(", "),
            publicationYear = publicationYear,
            originalTitle = originalTitle?.trim()?.takeIf { it.isNotBlank() && !it.equals(finalTitle, ignoreCase = true) },
            openingSnippet = openingBuilder.toString().trim().take(360)
        ) to coverId
    }

    private fun extractChaptersTextFastFromFb2Stream(
        rawStream: InputStream,
        maxChunkChars: Int
    ): List<FullTextChunk> {
        val buffered = if (rawStream is BufferedInputStream) rawStream else BufferedInputStream(rawStream, 64 * 1024)
        val charset = detectCharset(buffered)
        val parser = createPullParser()
        parser.setInput(BufferedReader(InputStreamReader(buffered, charset), 64 * 1024))

        val out = mutableListOf<FullTextChunk>()
        val chunkBuf = StringBuilder(maxChunkChars + 256)
        val paraBuf = StringBuilder(512)
        val titleBuf = StringBuilder(128)
        var chapterIdx = 0
        var chapterTitle = "Chapter 1"
        var chunkStartOffset = 0
        var charCursor = 0
        var blocksInChapter = 0

        var inMainBody = false
        var bodyCount = 0
        var sectionDepth = 0
        var inTitle = false
        var inPara = false
        var inSubtitle = false

        fun flushChunk() {
            val s = chunkBuf.toString().trim()
            if (s.isNotEmpty()) {
                out.add(
                    FullTextChunk(
                        chapterIndex = chapterIdx,
                        chapterTitle = chapterTitle,
                        charOffset = chunkStartOffset,
                        text = s
                    )
                )
            }
            chunkBuf.setLength(0)
        }

        fun finishChapter() {
            flushChunk()
            if (blocksInChapter > 0) {
                chapterIdx++
                chapterTitle = "Chapter ${chapterIdx + 1}"
                charCursor = 0
                chunkStartOffset = 0
                blocksInChapter = 0
                titleBuf.setLength(0)
            }
        }

        fun emitBlock(text: String, advance: Int) {
            val trimmed = text.trim()
            if (trimmed.isNotEmpty()) {
                if (chunkBuf.isNotEmpty() && chunkBuf.length + trimmed.length + 1 > maxChunkChars) {
                    flushChunk()
                }
                if (chunkBuf.isEmpty()) {
                    chunkStartOffset = charCursor
                } else {
                    chunkBuf.append(' ')
                }
                chunkBuf.append(trimmed)
                blocksInChapter++
            }
            charCursor += advance
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localName(parser.name)) {
                        "body" -> {
                            val nameAttr = parser.getAttributeValue(null, "name")?.lowercase(Locale.ROOT)
                            if (nameAttr == "notes" || nameAttr == "comments") {
                                if (bodyCount > 0) break
                                inMainBody = false
                            } else {
                                inMainBody = true
                                bodyCount++
                            }
                        }
                        "binary" -> {
                            // Never parse Base64 images during FTS5 extraction!
                            break
                        }
                        "section" -> if (inMainBody) {
                            if (sectionDepth == 0) {
                                finishChapter()
                            } else if (blocksInChapter > 40) {
                                finishChapter()
                            }
                            sectionDepth++
                        }
                        "title" -> if (inMainBody) {
                            inTitle = true
                            if (sectionDepth <= 1) titleBuf.setLength(0)
                        }
                        "subtitle" -> if (inMainBody) {
                            inSubtitle = true
                            paraBuf.setLength(0)
                        }
                        "p", "v" -> if (inMainBody && !inTitle) {
                            inPara = true
                            paraBuf.setLength(0)
                        }
                        "empty-line" -> if (inMainBody && !inTitle) {
                            charCursor += 20
                        }
                        "image" -> if (inMainBody) {
                            charCursor += 200
                        }
                    }
                }
                XmlPullParser.TEXT -> if (inMainBody) {
                    val raw = parser.text
                    if (!raw.isNullOrEmpty()) {
                        when {
                            inTitle -> {
                                val t = raw.trim()
                                if (t.isNotEmpty()) {
                                    if (titleBuf.isNotEmpty()) titleBuf.append(' ')
                                    titleBuf.append(t)
                                }
                            }
                            inPara || inSubtitle -> paraBuf.append(raw)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localName(parser.name)) {
                        "body" -> {
                            if (inMainBody) {
                                finishChapter()
                                inMainBody = false
                                // First main body done; avoid scanning trailing <binary> megabytes!
                                if (out.isNotEmpty()) break
                            }
                        }
                        "section" -> if (inMainBody) {
                            sectionDepth = (sectionDepth - 1).coerceAtLeast(0)
                            if (sectionDepth == 0) finishChapter()
                        }
                        "title" -> if (inMainBody && inTitle) {
                            inTitle = false
                            val h = titleBuf.toString().trim()
                            if (h.isNotEmpty()) {
                                chapterTitle = h
                                emitBlock(h, h.length + 2)
                            }
                        }
                        "subtitle" -> if (inMainBody && inSubtitle) {
                            inSubtitle = false
                            val t = collapseSpacesFast(paraBuf)
                            if (t.isNotEmpty()) emitBlock(t, t.length + 2)
                            paraBuf.setLength(0)
                        }
                        "p", "v" -> if (inMainBody && inPara) {
                            inPara = false
                            val t = collapseSpacesFast(paraBuf)
                            if (t.isNotEmpty()) emitBlock(t, t.length + 1)
                            paraBuf.setLength(0)
                        }
                    }
                }
            }
            event = try {
                parser.next()
            } catch (_: Throwable) {
                break
            }
        }
        flushChunk()
        return out
    }

    private fun extractLexicalSampleFromFb2Stream(rawStream: InputStream, targetChars: Int): String {
        val buffered = if (rawStream is BufferedInputStream) rawStream else BufferedInputStream(rawStream, 32 * 1024)
        val charset = detectCharset(buffered)
        val reader = BufferedReader(InputStreamReader(buffered, charset), 32 * 1024)
        val rawBuf = StringBuilder(targetChars * 2)
        val cbuf = CharArray(16 * 1024)
        var sawBody = false
        val maxReadChars = (targetChars * 4).coerceAtMost(96_000)
        var totalRead = 0
        try {
            while (totalRead < maxReadChars) {
                val n = reader.read(cbuf)
                if (n <= 0) break
                totalRead += n
                val chunk = String(cbuf, 0, n)
                if (!sawBody) {
                    val idx = chunk.indexOf("<body", ignoreCase = true)
                    if (idx >= 0) {
                        sawBody = true
                        rawBuf.append(chunk, idx, chunk.length)
                    }
                } else {
                    val binIdx = chunk.indexOf("<binary", ignoreCase = true)
                    if (binIdx >= 0) {
                        rawBuf.append(chunk, 0, binIdx)
                        break
                    }
                    rawBuf.append(chunk)
                    if (rawBuf.length >= targetChars * 2) break
                }
            }
        } catch (_: Throwable) {
        }
        return FastTextExtractor.stripMarkupFast(rawBuf, targetChars)
    }

    private fun collapseSpacesFast(sb: StringBuilder): String {
        val len = sb.length
        if (len == 0) return ""
        val out = StringBuilder(len)
        var prevSpace = true
        for (i in 0 until len) {
            val ch = sb[i]
            if (ch <= ' ') {
                if (!prevSpace) {
                    out.append(' ')
                    prevSpace = true
                }
            } else {
                out.append(ch)
                prevSpace = false
            }
        }
        while (out.isNotEmpty() && out[out.length - 1] == ' ') out.setLength(out.length - 1)
        return out.toString()
    }

    private fun extractBinaryById(reader: BufferedReader, coverId: String): ByteArray? {
        return try {
            val targetIdLower = coverId.lowercase(Locale.ROOT)
            val sb = StringBuilder()
            var capturing = false
            val buf = CharArray(16 * 1024)
            var carry = ""
            while (true) {
                val n = reader.read(buf)
                if (n <= 0) break
                val chunk = carry + String(buf, 0, n)
                if (!capturing) {
                    val lower = chunk.lowercase(Locale.ROOT)
                    var idx = lower.indexOf("<binary")
                    while (idx >= 0) {
                        val tagEnd = chunk.indexOf('>', idx)
                        if (tagEnd < 0) {
                            carry = chunk.substring(idx)
                            break
                        }
                        val openTag = chunk.substring(idx, tagEnd + 1)
                        if (openTag.lowercase(Locale.ROOT).contains("id=\"$targetIdLower\"") ||
                            openTag.lowercase(Locale.ROOT).contains("id='$targetIdLower'")
                        ) {
                            capturing = true
                            val afterTag = chunk.substring(tagEnd + 1)
                            val closeIdx = afterTag.lowercase(Locale.ROOT).indexOf("</binary>")
                            if (closeIdx >= 0) {
                                sb.append(afterTag, 0, closeIdx)
                                return decodeBase64Safe(sb.toString())
                            } else {
                                sb.append(afterTag)
                                carry = ""
                            }
                            break
                        }
                        idx = lower.indexOf("<binary", tagEnd + 1)
                    }
                    if (!capturing && carry.isEmpty()) {
                        carry = if (chunk.length > 256) chunk.takeLast(256) else chunk
                    }
                } else {
                    val closeIdx = chunk.lowercase(Locale.ROOT).indexOf("</binary>")
                    if (closeIdx >= 0) {
                        sb.append(chunk, 0, closeIdx)
                        return decodeBase64Safe(sb.toString())
                    } else {
                        sb.append(chunk)
                        carry = ""
                        if (sb.length > 6_000_000) return null // Guard against giant corrupted binary
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun parseDocumentFromFb2Stream(rawStream: InputStream, fileName: String): BookDocument {
        val buffered = if (rawStream is BufferedInputStream) rawStream else BufferedInputStream(rawStream, 64 * 1024)
        val charset = detectCharset(buffered)

        val parser = createPullParser()
        parser.setInput(BufferedReader(InputStreamReader(buffered, charset), 64 * 1024))

        var title = ""
        val authorParts = mutableListOf<String>()
        var lang: String? = null
        var inTitleInfo = false
        var inAuthor = false
        var authorFirst = ""
        var authorMid = ""
        var authorLast = ""

        val chapters = mutableListOf<BookChapter>()
        val footnotes = mutableMapOf<String, String>()
        val binaries = mutableMapOf<String, ByteArray>()
        val rawImagePlaceholders = mutableListOf<Triple<Int, Int, String>>() // chapterIdx, blockIdx, binaryId

        var inMainBody = false
        var inNotesBody = false
        var bodyCount = 0

        var sectionDepth = 0
        var currentChapterTitle = StringBuilder()
        var currentBlocks = mutableListOf<DocBlock>()
        var inTitle = false
        var inEpigraph = false
        var inCite = false
        var inPoem = false
        val poemLines = mutableListOf<String>()
        var epigraphBuf = StringBuilder()
        var epigraphAuthor = StringBuilder()
        var inTextAuthor = false

        var inParagraph = false
        val paraText = StringBuilder()
        val paraSpans = mutableListOf<InlineSpan>()
        val styleStack = ArrayDeque<Triple<InlineStyle, Int, String?>>()
        var lastWasHeading = false

        var currentNoteId: String? = null
        val currentNoteBuf = StringBuilder()

        var currentBinaryId: String? = null
        val currentBinaryBuf = StringBuilder()

        var currentTag = ""

        fun flushChapterIfNeeded(fallbackTitle: String) {
            if (currentBlocks.isNotEmpty()) {
                val chTitle = currentChapterTitle.toString().trim().ifBlank { fallbackTitle }
                chapters.add(BookChapter(chapters.size, chTitle, currentBlocks.toList()))
                currentBlocks = mutableListOf()
                currentChapterTitle = StringBuilder()
            }
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = localName(parser.name)
                    currentTag = tag
                    when (tag) {
                        "title-info" -> inTitleInfo = true
                        "author" -> if (inTitleInfo) {
                            inAuthor = true; authorFirst = ""; authorMid = ""; authorLast = ""
                        }
                        "body" -> {
                            val nameAttr = parser.getAttributeValue(null, "name")?.lowercase(Locale.ROOT)
                            if (nameAttr == "notes" || nameAttr == "comments") {
                                inNotesBody = true
                                inMainBody = false
                            } else if (bodyCount == 0) {
                                inMainBody = true
                                inNotesBody = false
                            } else {
                                inMainBody = true
                            }
                            bodyCount++
                        }
                        "section" -> {
                            if (inMainBody) {
                                if (sectionDepth == 0) {
                                    flushChapterIfNeeded("Chapter ${chapters.size + 1}")
                                } else if (currentBlocks.size > 40) {
                                    flushChapterIfNeeded("Chapter ${chapters.size + 1}")
                                }
                                sectionDepth++
                            } else if (inNotesBody) {
                                currentNoteId = parser.getAttributeValue(null, "id")?.trim()
                                currentNoteBuf.clear()
                            }
                        }
                        "title" -> if (inMainBody) {
                            inTitle = true
                            if (sectionDepth <= 1) currentChapterTitle.clear()
                        }
                        "subtitle" -> if (inMainBody) {
                            inParagraph = true
                            paraText.clear()
                            paraSpans.clear()
                            styleStack.clear()
                        }
                        "epigraph" -> if (inMainBody) {
                            inEpigraph = true
                            epigraphBuf.clear()
                            epigraphAuthor.clear()
                        }
                        "cite" -> if (inMainBody) {
                            inCite = true
                            epigraphBuf.clear()
                            epigraphAuthor.clear()
                        }
                        "text-author" -> if (inMainBody && (inEpigraph || inCite)) {
                            inTextAuthor = true
                        }
                        "poem" -> if (inMainBody) {
                            inPoem = true
                            poemLines.clear()
                        }
                        "p", "v" -> if (inMainBody && !inTitle && !inEpigraph && !inCite && !inPoem) {
                            inParagraph = true
                            paraText.clear()
                            paraSpans.clear()
                            styleStack.clear()
                        }
                        "emphasis" -> if (inParagraph) {
                            styleStack.addLast(Triple(InlineStyle.ITALIC, paraText.length, null))
                        }
                        "strong" -> if (inParagraph) {
                            styleStack.addLast(Triple(InlineStyle.BOLD, paraText.length, null))
                        }
                        "code" -> if (inParagraph) {
                            styleStack.addLast(Triple(InlineStyle.CODE, paraText.length, null))
                        }
                        "a" -> if (inParagraph) {
                            val href = findHrefAttribute(parser)?.removePrefix("#")?.trim()
                            styleStack.addLast(Triple(InlineStyle.FOOTNOTE_REF, paraText.length, href))
                        }
                        "empty-line" -> if (inMainBody && !inTitle && !inPoem) {
                            if (currentBlocks.lastOrNull() !is DocBlock.Divider) {
                                currentBlocks.add(DocBlock.Divider)
                            }
                        }
                        "image" -> if (inMainBody) {
                            val href = findHrefAttribute(parser)?.removePrefix("#")?.trim()
                            if (!href.isNullOrBlank()) {
                                val blockIdx = currentBlocks.size
                                currentBlocks.add(DocBlock.Image(ByteArray(0)))
                                rawImagePlaceholders.add(Triple(chapters.size, blockIdx, href))
                            }
                        }
                        "binary" -> {
                            currentBinaryId = parser.getAttributeValue(null, "id")?.trim()
                            currentBinaryBuf.clear()
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    val raw = parser.text ?: ""
                    if (currentBinaryId != null) {
                        if (currentBinaryBuf.length < 6_000_000) currentBinaryBuf.append(raw)
                    } else if (inNotesBody && currentNoteId != null) {
                        val t = raw.trim()
                        if (t.isNotEmpty()) {
                            if (currentNoteBuf.isNotEmpty()) currentNoteBuf.append(' ')
                            currentNoteBuf.append(t)
                        }
                    } else if (inTitleInfo) {
                        val t = raw.trim()
                        if (t.isNotEmpty()) {
                            when {
                                inAuthor && currentTag == "first-name" -> authorFirst = appendSpaced(authorFirst, t)
                                inAuthor && currentTag == "middle-name" -> authorMid = appendSpaced(authorMid, t)
                                inAuthor && currentTag == "last-name" -> authorLast = appendSpaced(authorLast, t)
                                !inAuthor && currentTag == "book-title" -> title = appendSpaced(title, t)
                                !inAuthor && currentTag == "lang" && lang == null -> lang = t
                            }
                        }
                    } else if (inMainBody) {
                        when {
                            inTitle -> {
                                val t = raw.trim()
                                if (t.isNotEmpty()) {
                                    if (currentChapterTitle.isNotEmpty()) currentChapterTitle.append(' ')
                                    currentChapterTitle.append(t)
                                }
                            }
                            inTextAuthor -> {
                                val t = raw.trim()
                                if (t.isNotEmpty()) {
                                    if (epigraphAuthor.isNotEmpty()) epigraphAuthor.append(' ')
                                    epigraphAuthor.append(t)
                                }
                            }
                            inEpigraph || inCite -> {
                                val t = raw.trim()
                                if (t.isNotEmpty()) {
                                    if (epigraphBuf.isNotEmpty()) epigraphBuf.append(' ')
                                    epigraphBuf.append(t)
                                }
                            }
                            inPoem -> {
                                val t = raw.trim()
                                if (t.isNotEmpty()) poemLines.add(t)
                            }
                            inParagraph -> {
                                paraText.append(raw)
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = localName(parser.name)
                    when (tag) {
                        "author" -> if (inTitleInfo) {
                            val full = listOf(authorFirst, authorMid, authorLast).filter { it.isNotBlank() }.joinToString(" ")
                            if (full.isNotBlank()) authorParts.add(full)
                            inAuthor = false
                        }
                        "title-info" -> inTitleInfo = false
                        "body" -> {
                            if (inMainBody) flushChapterIfNeeded("Chapter ${chapters.size + 1}")
                            inMainBody = false
                            inNotesBody = false
                            sectionDepth = 0
                        }
                        "section" -> {
                            if (inMainBody) {
                                sectionDepth = (sectionDepth - 1).coerceAtLeast(0)
                                if (sectionDepth == 0) {
                                    flushChapterIfNeeded("Chapter ${chapters.size + 1}")
                                }
                            } else if (inNotesBody) {
                                currentNoteId?.let { id ->
                                    val txt = currentNoteBuf.toString().trim()
                                    if (txt.isNotEmpty()) footnotes[id] = txt
                                }
                                currentNoteId = null
                                currentNoteBuf.clear()
                            }
                        }
                        "title" -> if (inMainBody && inTitle) {
                            inTitle = false
                            val h = currentChapterTitle.toString().trim()
                            if (h.isNotEmpty()) {
                                currentBlocks.add(DocBlock.Heading(h, level = sectionDepth.coerceIn(1, 3)))
                                lastWasHeading = true
                            }
                        }
                        "subtitle" -> if (inMainBody && inParagraph) {
                            inParagraph = false
                            val t = normalizeParagraphText(paraText.toString())
                            if (t.isNotEmpty()) {
                                currentBlocks.add(DocBlock.Heading(t, level = 2))
                                lastWasHeading = true
                            }
                        }
                        "text-author" -> inTextAuthor = false
                        "epigraph", "cite" -> if (inMainBody && (inEpigraph || inCite)) {
                            val txt = epigraphBuf.toString().trim()
                            val attr = epigraphAuthor.toString().trim().takeIf { it.isNotEmpty() }
                            if (txt.isNotEmpty()) {
                                currentBlocks.add(DocBlock.Quote(txt, attribution = attr))
                                lastWasHeading = false
                            }
                            inEpigraph = false
                            inCite = false
                        }
                        "poem" -> if (inMainBody && inPoem) {
                            if (poemLines.isNotEmpty()) {
                                currentBlocks.add(DocBlock.Poem(poemLines.toList()))
                                lastWasHeading = false
                            }
                            inPoem = false
                            poemLines.clear()
                        }
                        "emphasis", "strong", "code", "a" -> if (inParagraph && styleStack.isNotEmpty()) {
                            val (style, start, refId) = styleStack.removeLast()
                            val end = paraText.length
                            if (end > start) {
                                paraSpans.add(InlineSpan(start, end, style, refId))
                            }
                        }
                        "p", "v" -> if (inMainBody && inParagraph) {
                            inParagraph = false
                            val rawText = paraText.toString()
                            val (trimmed, spans) = trimWithSpans(rawText, paraSpans)
                            if (trimmed.isNotEmpty()) {
                                currentBlocks.add(
                                    DocBlock.Paragraph(
                                        text = trimmed,
                                        spans = spans,
                                        isFirstAfterHeading = lastWasHeading
                                    )
                                )
                                lastWasHeading = false
                            }
                        }
                        "binary" -> {
                            currentBinaryId?.let { id ->
                                decodeBase64Safe(currentBinaryBuf.toString())?.let { bytes ->
                                    binaries[id] = bytes
                                }
                            }
                            currentBinaryId = null
                            currentBinaryBuf.clear()
                        }
                    }
                    currentTag = ""
                }
            }
            event = try {
                parser.next()
            } catch (_: Throwable) {
                break
            }
        }
        flushChapterIfNeeded("Chapter ${chapters.size + 1}")

        // Resolve inline image binaries
        val resolvedChapters = if (rawImagePlaceholders.isEmpty() || binaries.isEmpty()) {
            chapters
        } else {
            val placeholderMap = rawImagePlaceholders.groupBy({ it.first }, { it.second to it.third })
            chapters.mapIndexed { chIdx, chapter ->
                val replacements = placeholderMap[chIdx] ?: return@mapIndexed chapter
                val repByIdx = replacements.toMap()
                val newBlocks = chapter.blocks.mapIndexedNotNull { bIdx, block ->
                    val binId = repByIdx[bIdx]
                    if (binId != null && block is DocBlock.Image) {
                        val bytes = binaries[binId]
                        if (bytes != null && bytes.isNotEmpty()) DocBlock.Image(bytes) else null
                    } else {
                        block
                    }
                }
                chapter.copy(blocks = newBlocks)
            }
        }

        val finalTitle = MetadataNormalizer.normalizeTitle(title.ifBlank { null }, fileName)
        val finalAuthor = MetadataNormalizer.normalizeAuthor(authorParts.firstOrNull()).displayName
        val sample = resolvedChapters.firstOrNull()?.blocks
            ?.filterIsInstance<DocBlock.Paragraph>()
            ?.take(4)
            ?.joinToString(" ") { it.text }
            ?: finalTitle
        val finalLang = MetadataNormalizer.detectLanguage(lang, sample)

        return BookDocument(
            title = finalTitle,
            author = finalAuthor,
            language = finalLang,
            chapters = resolvedChapters.ifEmpty {
                listOf(BookChapter(0, finalTitle, listOf(DocBlock.Paragraph("Book text is empty or corrupted."))))
            },
            footnotes = footnotes
        )
    }

    private fun localName(rawName: String?): String {
        if (rawName.isNullOrEmpty()) return ""
        val colon = rawName.indexOf(':')
        return (if (colon >= 0) rawName.substring(colon + 1) else rawName).lowercase(Locale.ROOT)
    }

    private fun findHrefAttribute(parser: XmlPullParser): String? {
        for (i in 0 until parser.attributeCount) {
            val name = parser.getAttributeName(i).lowercase(Locale.ROOT)
            if (name == "href" || name.endsWith(":href")) {
                return parser.getAttributeValue(i)
            }
        }
        return null
    }

    private fun appendSpaced(current: String, addition: String): String {
        return if (current.isEmpty()) addition else "$current $addition"
    }

    private fun normalizeParagraphText(raw: String): String {
        return raw.replace(Regex("\\s+"), " ").trim()
    }

    private fun trimWithSpans(raw: String, spans: List<InlineSpan>): Pair<String, List<InlineSpan>> {
        val sb = StringBuilder(raw.length)
        val indexMap = IntArray(raw.length + 1)
        var prevSpace = true
        for (i in raw.indices) {
            indexMap[i] = sb.length
            val ch = raw[i]
            if (ch.isWhitespace()) {
                if (!prevSpace) {
                    sb.append(' ')
                    prevSpace = true
                }
            } else {
                sb.append(ch)
                prevSpace = false
            }
        }
        indexMap[raw.length] = sb.length
        while (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
            sb.setLength(sb.length - 1)
        }
        val finalLen = sb.length
        val mappedSpans = spans.mapNotNull { sp ->
            val s = indexMap[sp.start.coerceIn(0, raw.length)].coerceAtMost(finalLen)
            val e = indexMap[sp.end.coerceIn(0, raw.length)].coerceAtMost(finalLen)
            if (e > s) sp.copy(start = s, end = e) else null
        }
        return sb.toString() to mappedSpans
    }

    private fun decodeBase64Safe(raw: String): ByteArray? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        return try {
            Base64.getMimeDecoder().decode(cleaned)
        } catch (_: Throwable) {
            null
        }
    }

    private fun createPullParser(): XmlPullParser {
        return try {
            parserFactory?.newPullParser()
                ?: Class.forName("org.kxml2.io.KXmlParser").getDeclaredConstructor().newInstance() as XmlPullParser
        } catch (_: Throwable) {
            Class.forName("org.kxml2.io.KXmlParser").getDeclaredConstructor().newInstance() as XmlPullParser
        }
    }

    private val yearRegex = Regex("\\b(1[5-9]\\d{2}|20\\d{2})\\b")

    private fun extractYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return yearRegex.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun mapFb2Genre(code: String): String {
        val clean = code.trim().lowercase(Locale.ROOT)
        return when (clean) {
            "sf_fantasy", "sf_heroic", "sf_epic" -> "Fantasy"
            "sf_fantasy_city" -> "Urban Fantasy"
            "sf_space" -> "Space Opera"
            "sf_cyberpunk" -> "Cyberpunk"
            "sf_social", "sf_postapocalyptic" -> "Dystopia"
            "sf_history" -> "Alt-History"
            "sf_horror", "sf_mystic" -> "Dark Fantasy"
            "sf_action", "sf_detective", "sf" -> "Sci-Fi"
            "det_classic", "det_irony", "det_police", "detective" -> "Mystery"
            "det_thriller", "det_espionage", "det_action" -> "Thriller"
            "prose_classic", "prose_rus_classic" -> "Classic"
            "prose_contemporary", "prose_counter" -> "Literary Fiction"
            "prose_history" -> "Historical"
            "adv_history", "adv_maritime", "adventure" -> "Adventure"
            "love_contemporary", "love_history", "love_sf" -> "Romance"
            "humor", "humor_prose", "humor_fantasy" -> "Humor"
            "sci_psychology" -> "Psychology"
            "sci_philosophy" -> "Philosophy"
            "sci_history" -> "History"
            "sci_pop", "nonf_publicism", "nonfiction" -> "Non-Fiction"
            "nonf_biography" -> "Biography"
            "child_sf", "child_tale", "children" -> "Young Adult"
            else -> clean.replace('_', ' ')
                .removePrefix("sf ")
                .removePrefix("det ")
                .removePrefix("prose ")
                .replaceFirstChar { it.titlecase(Locale.ROOT) }
        }
    }

    private fun fallbackMetadata(fileName: String): BookMetadata {
        val (title, author, series) = MetadataNormalizer.parseFallbackFromFileName(fileName)
        return BookMetadata(
            title = MetadataNormalizer.normalizeTitle(title, fileName),
            authorRaw = author ?: "",
            seriesName = MetadataNormalizer.normalizeSeries(series.first),
            seriesIndex = series.second
        )
    }
}
