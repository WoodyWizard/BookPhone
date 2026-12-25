package com.bookphone.app.data.parser

import com.bookphone.app.data.search.FullTextChunk
import java.io.BufferedInputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.util.Base64
import java.util.Locale

/**
 * Zero-DOM, allocation-lean streaming extractors shared by LibraryScanner,
 * FullTextSearchEngine (FTS5), and LexicalCompassEngine (i+1 Compass) to avoid
 * Jsoup DOM construction, full-file XML parsing, and image decoding during indexing.
 */
object FastTextExtractor {

    private val ENCODING_BYTES = "encoding".toByteArray(Charsets.US_ASCII)
    private val BINARY_OPEN_BYTES = "<binary".toByteArray(Charsets.US_ASCII)
    private val BINARY_CLOSE_BYTES = "</binary>".toByteArray(Charsets.US_ASCII)

    /**
     * Fast ASCII scan for XML `encoding="..."` without compiling or running a Regex.
     */
    fun detectXmlCharset(header: ByteArray, length: Int): Charset {
        if (length <= 0) return Charsets.UTF_8
        if (length >= 2) {
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return Charsets.UTF_16LE
            if (b0 == 0xFE && b1 == 0xFF) return Charsets.UTF_16BE
        }
        val encPos = indexOfAsciiIgnoreCase(header, 0, length, ENCODING_BYTES)
        if (encPos >= 0) {
            var i = encPos + ENCODING_BYTES.size
            while (i < length && (header[i] == ' '.code.toByte() || header[i] == '\t'.code.toByte() || header[i] == '='.code.toByte())) i++
            if (i < length && (header[i] == '"'.code.toByte() || header[i] == '\''.code.toByte())) {
                val quote = header[i]
                val start = i + 1
                var end = start
                while (end < length && header[end] != quote && end - start < 32) end++
                if (end > start) {
                    val name = String(header, start, end - start, Charsets.US_ASCII).trim()
                    try {
                        return Charset.forName(name)
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        return Charsets.UTF_8
    }

    /**
     * Single-pass HTML/XML markup stripper that skips `<head>`, `<script>`, `<style>`, `<nav>`, `<aside>`,
     * decodes common entities, collapses whitespace, and stops early at [maxOutChars].
     */
    fun stripMarkupFast(raw: CharSequence, maxOutChars: Int = Int.MAX_VALUE): String {
        val len = raw.length
        if (len == 0 || maxOutChars <= 0) return ""
        val cap = minOf(len, maxOutChars.coerceAtMost(32_768))
        val out = StringBuilder(cap)
        var i = 0
        var prevSpace = true
        var skipUntilTag: String? = null

        while (i < len && out.length < maxOutChars) {
            val ch = raw[i]
            if (ch == '<') {
                val close = indexOfChar(raw, '>', i + 1)
                if (close < 0) break
                val tagInfo = parseTagHeader(raw, i + 1, close)
                if (skipUntilTag != null) {
                    if (tagInfo.isClosing && tagInfo.name == skipUntilTag) {
                        skipUntilTag = null
                    }
                    i = close + 1
                    continue
                }
                if (!tagInfo.isClosing && !tagInfo.isSelfClosing) {
                    when (tagInfo.name) {
                        "script", "style", "head", "nav", "aside", "title", "binary", "description" -> {
                            skipUntilTag = tagInfo.name
                            i = close + 1
                            continue
                        }
                    }
                }
                if (isBlockBreakTag(tagInfo.name) && out.isNotEmpty() && !prevSpace) {
                    out.append('\n')
                    prevSpace = true
                } else if (!prevSpace && out.isNotEmpty()) {
                    // Preserve word spacing across tags like <p>foo</p><p>bar</p> or <br/>
                    if (tagInfo.name == "br" || tagInfo.name == "hr") {
                        out.append(' ')
                        prevSpace = true
                    }
                }
                i = close + 1
                continue
            }

            if (skipUntilTag != null) {
                i++
                continue
            }

            if (ch == '&') {
                val semi = findEntityEnd(raw, i + 1, len)
                if (semi > i + 1) {
                    val decoded = decodeEntity(raw, i + 1, semi)
                    if (decoded != null) {
                        if (decoded.isWhitespace()) {
                            if (!prevSpace && out.isNotEmpty()) {
                                out.append(' ')
                                prevSpace = true
                            }
                        } else {
                            out.append(decoded)
                            prevSpace = false
                        }
                        i = semi + 1
                        continue
                    }
                }
            }

            if (ch <= ' ' || ch == '\u00A0') {
                if (!prevSpace && out.isNotEmpty()) {
                    out.append(' ')
                    prevSpace = true
                }
            } else {
                out.append(ch)
                prevSpace = false
            }
            i++
        }
        while (out.isNotEmpty() && out[out.length - 1].isWhitespace()) {
            out.setLength(out.length - 1)
        }
        return out.toString()
    }

    /**
     * Streams XHTML/HTML directly into paragraph-aligned [FullTextChunk]s with zero Jsoup DOM
     * and zero image reads, while matching `TextPaginator` character offsets closely.
     */
    fun extractHtmlChunksFast(
        html: String,
        chapterIndex: Int,
        chapterTitle: String,
        maxChunkChars: Int = 1400
    ): Pair<String?, List<FullTextChunk>> {
        val len = html.length
        if (len == 0) return null to emptyList()

        val chunks = mutableListOf<FullTextChunk>()
        val chunkBuf = StringBuilder(maxChunkChars + 256)
        val blockBuf = StringBuilder(512)
        var chunkStartOffset = 0
        var charCursor = 0
        var detectedHeading: String? = null
        var inBody = false
        var hasBodyTag = false
        var skipUntilTag: String? = null
        var skipDepth = 0
        var inHeading = false
        var inParagraphLike = false
        var prevSpace = true

        fun flushChunk() {
            val s = chunkBuf.toString().trim()
            if (s.isNotEmpty()) {
                chunks.add(
                    FullTextChunk(
                        chapterIndex = chapterIndex,
                        chapterTitle = chapterTitle,
                        charOffset = chunkStartOffset,
                        text = s
                    )
                )
            }
            chunkBuf.setLength(0)
        }

        fun flushBlock(isHeadingBlock: Boolean) {
            while (blockBuf.isNotEmpty() && blockBuf[blockBuf.length - 1].isWhitespace()) {
                blockBuf.setLength(blockBuf.length - 1)
            }
            if (blockBuf.isEmpty()) return
            val text = blockBuf.toString()
            blockBuf.setLength(0)
            prevSpace = true

            if (isHeadingBlock && detectedHeading == null) {
                detectedHeading = text.take(120)
            }
            if (chunkBuf.isNotEmpty() && chunkBuf.length + text.length + 1 > maxChunkChars) {
                flushChunk()
            }
            if (chunkBuf.isEmpty()) {
                chunkStartOffset = charCursor
            } else {
                chunkBuf.append(' ')
            }
            chunkBuf.append(text)
            charCursor += text.length + if (isHeadingBlock) 2 else 1
        }

        // Fast check whether document has explicit <body> tag
        hasBodyTag = html.indexOf("<body", ignoreCase = true) >= 0
        inBody = !hasBodyTag

        var i = 0
        while (i < len) {
            val ch = html[i]
            if (ch == '<') {
                val close = indexOfChar(html, '>', i + 1)
                if (close < 0) break
                val tag = parseTagHeader(html, i + 1, close)

                if (skipUntilTag != null) {
                    if (tag.name == skipUntilTag) {
                        if (tag.isClosing) {
                            skipDepth--
                            if (skipDepth <= 0) skipUntilTag = null
                        } else if (!tag.isSelfClosing) {
                            skipDepth++
                        }
                    }
                    i = close + 1
                    continue
                }

                when (tag.name) {
                    "body" -> {
                        if (tag.isClosing) {
                            flushBlock(inHeading)
                            inBody = false
                            break
                        } else {
                            inBody = true
                        }
                    }
                    "head", "script", "style", "nav", "aside" -> {
                        if (!tag.isClosing && !tag.isSelfClosing) {
                            skipUntilTag = tag.name
                            skipDepth = 1
                        }
                    }
                    "h1", "h2", "h3", "h4" -> if (inBody) {
                        if (tag.isClosing) {
                            flushBlock(isHeadingBlock = true)
                            inHeading = false
                        } else if (!tag.isSelfClosing) {
                            flushBlock(inHeading)
                            inHeading = true
                            prevSpace = true
                        }
                    }
                    "p", "li", "blockquote", "pre", "div", "section", "article" -> if (inBody) {
                        if (tag.isClosing) {
                            flushBlock(isHeadingBlock = false)
                            inParagraphLike = false
                        } else if (!tag.isSelfClosing) {
                            // Skip BookPhone bilingual source curtain blocks so FTS doesn't duplicate text
                            if (tag.name == "p" && isBilingualSourceSpan(html, i + 1, close)) {
                                skipUntilTag = "p"
                                skipDepth = 1
                                i = close + 1
                                continue
                            }
                            if (tag.name == "p" || tag.name == "li" || tag.name == "blockquote" || tag.name == "pre") {
                                flushBlock(inHeading)
                                inParagraphLike = true
                                prevSpace = true
                            } else if (blockBuf.isNotEmpty()) {
                                flushBlock(inHeading)
                            }
                        }
                    }
                    "br" -> if (inBody && blockBuf.isNotEmpty() && !prevSpace) {
                        blockBuf.append(' ')
                        prevSpace = true
                    }
                    "hr" -> if (inBody) {
                        flushBlock(inHeading)
                        charCursor += 20
                    }
                    "img", "image" -> if (inBody) {
                        charCursor += 200
                    }
                }
                i = close + 1
                continue
            }

            if (!inBody || skipUntilTag != null) {
                i++
                continue
            }

            if (ch == '&') {
                val semi = findEntityEnd(html, i + 1, len)
                if (semi > i + 1) {
                    val decoded = decodeEntity(html, i + 1, semi)
                    if (decoded != null) {
                        if (decoded.isWhitespace()) {
                            if (!prevSpace && blockBuf.isNotEmpty()) {
                                blockBuf.append(' ')
                                prevSpace = true
                            }
                        } else {
                            blockBuf.append(decoded)
                            prevSpace = false
                        }
                        i = semi + 1
                        continue
                    }
                }
            }

            if (ch <= ' ' || ch == '\u00A0') {
                if (!prevSpace && blockBuf.isNotEmpty()) {
                    blockBuf.append(' ')
                    prevSpace = true
                }
            } else {
                blockBuf.append(ch)
                prevSpace = false
            }
            i++
        }

        flushBlock(inHeading)
        flushChunk()
        return detectedHeading to chunks
    }

    /**
     * Extracts `<binary id="coverId">...</binary>` directly from the tail of an uncompressed `.fb2`
     * file using [RandomAccessFile], skipping the entire novel body in < 0.2 ms.
     */
    fun extractFb2CoverBytesFromFileTail(file: File, coverId: String): ByteArray? {
        if (coverId.isBlank() || !file.isFile) return null
        val fileLen = file.length()
        if (fileLen <= 0L) return null

        val idNeedle1 = "id=\"$coverId\"".toByteArray(Charsets.UTF_8)
        val idNeedle2 = "id='$coverId'".toByteArray(Charsets.UTF_8)
        val windowSizes = longArrayOf(512L * 1024L, 2L * 1024L, 6L * 1024L)

        try {
            RandomAccessFile(file, "r").use { raf ->
                for (win in windowSizes) {
                    val readSize = minOf(fileLen, win).toInt()
                    val startOffset = fileLen - readSize
                    val buf = ByteArray(readSize)
                    raf.seek(startOffset)
                    raf.readFully(buf)

                    val found = findBinaryBytesInBuffer(buf, buf.size, idNeedle1, idNeedle2)
                    if (found != null) return found
                    if (startOffset == 0L) break
                }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    /**
     * Scans a forward-only stream (`.fb2.zip` or SAF `InputStream`) at raw byte speed in 64 KB chunks
     * to find `<binary id="coverId">...</binary>` without XML-parsing or decoding the novel body.
     */
    fun extractFb2CoverBytesFromStream(stream: BufferedInputStream, coverId: String): ByteArray? {
        if (coverId.isBlank()) return null
        val idNeedle1 = "id=\"$coverId\"".toByteArray(Charsets.UTF_8)
        val idNeedle2 = "id='$coverId'".toByteArray(Charsets.UTF_8)

        val readBuf = ByteArray(64 * 1024)
        var carry = ByteArray(0)
        var capturing = false
        val captured = java.io.ByteArrayOutputStream(32 * 1024)

        try {
            while (true) {
                val n = stream.read(readBuf)
                if (n <= 0) break

                val data: ByteArray
                val dataLen: Int
                if (carry.isNotEmpty()) {
                    dataLen = carry.size + n
                    data = ByteArray(dataLen)
                    System.arraycopy(carry, 0, data, 0, carry.size)
                    System.arraycopy(readBuf, 0, data, carry.size, n)
                    carry = ByteArray(0)
                } else {
                    data = readBuf
                    dataLen = n
                }

                if (!capturing) {
                    var pos = 0
                    while (pos < dataLen) {
                        val openIdx = indexOfAsciiIgnoreCase(data, pos, dataLen, BINARY_OPEN_BYTES)
                        if (openIdx < 0) {
                            val keep = minOf(dataLen, 256)
                            carry = data.copyOfRange(dataLen - keep, dataLen)
                            break
                        }
                        val gtIdx = indexOfByte(data, openIdx + BINARY_OPEN_BYTES.size, dataLen, '>'.code.toByte())
                        if (gtIdx < 0) {
                            val keep = minOf(dataLen - openIdx, 512)
                            carry = data.copyOfRange(openIdx, openIdx + keep)
                            break
                        }
                        val matchesId = indexOfAsciiIgnoreCase(data, openIdx, gtIdx, idNeedle1) >= 0 ||
                            indexOfAsciiIgnoreCase(data, openIdx, gtIdx, idNeedle2) >= 0
                        if (matchesId) {
                            val bodyStart = gtIdx + 1
                            val closeIdx = indexOfAsciiIgnoreCase(data, bodyStart, dataLen, BINARY_CLOSE_BYTES)
                            if (closeIdx >= 0) {
                                return decodeBase64Bytes(data, bodyStart, closeIdx - bodyStart)
                            } else {
                                capturing = true
                                captured.write(data, bodyStart, dataLen - bodyStart)
                                break
                            }
                        }
                        pos = gtIdx + 1
                    }
                } else {
                    val closeIdx = indexOfAsciiIgnoreCase(data, 0, dataLen, BINARY_CLOSE_BYTES)
                    if (closeIdx >= 0) {
                        captured.write(data, 0, closeIdx)
                        val arr = captured.toByteArray()
                        return decodeBase64Bytes(arr, 0, arr.size)
                    } else {
                        // Guard against split `</binary>` across chunk boundary
                        val keep = minOf(dataLen, BINARY_CLOSE_BYTES.size)
                        val writeCount = dataLen - keep
                        if (writeCount > 0) captured.write(data, 0, writeCount)
                        carry = data.copyOfRange(writeCount, dataLen)
                        if (captured.size() > 6_000_000) return null
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    private fun findBinaryBytesInBuffer(
        buf: ByteArray,
        len: Int,
        idNeedle1: ByteArray,
        idNeedle2: ByteArray
    ): ByteArray? {
        var pos = 0
        while (pos < len) {
            val openIdx = indexOfAsciiIgnoreCase(buf, pos, len, BINARY_OPEN_BYTES)
            if (openIdx < 0) return null
            val gtIdx = indexOfByte(buf, openIdx + BINARY_OPEN_BYTES.size, len, '>'.code.toByte())
            if (gtIdx < 0) return null
            val matches = indexOfAsciiIgnoreCase(buf, openIdx, gtIdx, idNeedle1) >= 0 ||
                indexOfAsciiIgnoreCase(buf, openIdx, gtIdx, idNeedle2) >= 0
            if (matches) {
                val bodyStart = gtIdx + 1
                val closeIdx = indexOfAsciiIgnoreCase(buf, bodyStart, len, BINARY_CLOSE_BYTES)
                if (closeIdx >= 0) {
                    return decodeBase64Bytes(buf, bodyStart, closeIdx - bodyStart)
                }
                return null
            }
            pos = gtIdx + 1
        }
        return null
    }

    private fun decodeBase64Bytes(src: ByteArray, offset: Int, length: Int): ByteArray? {
        if (length <= 0) return null
        return try {
            val cleaned = ByteArray(length)
            var outLen = 0
            for (i in offset until (offset + length)) {
                val b = src[i].toInt() and 0xFF
                if (b > 32) cleaned[outLen++] = b.toByte()
            }
            if (outLen == 0) return null
            val slice = if (outLen == cleaned.size) cleaned else cleaned.copyOf(outLen)
            Base64.getMimeDecoder().decode(slice)
        } catch (_: Throwable) {
            null
        }
    }

    private data class TagHeader(
        val name: String,
        val isClosing: Boolean,
        val isSelfClosing: Boolean
    )

    private fun parseTagHeader(s: CharSequence, start: Int, end: Int): TagHeader {
        var i = start
        while (i < end && s[i] <= ' ') i++
        if (i >= end) return TagHeader("", isClosing = false, isSelfClosing = false)
        val first = s[i]
        if (first == '!' || first == '?') {
            return TagHeader("", isClosing = false, isSelfClosing = true)
        }
        val isClosing = first == '/'
        if (isClosing) {
            i++
            while (i < end && s[i] <= ' ') i++
        }
        val nameStart = i
        var colonPos = -1
        while (i < end) {
            val c = s[i]
            if (c <= ' ' || c == '/') break
            if (c == ':') colonPos = i
            i++
        }
        val localStart = if (colonPos >= 0) colonPos + 1 else nameStart
        val name = if (i > localStart) {
            s.subSequence(localStart, i).toString().lowercase(Locale.ROOT)
        } else {
            ""
        }
        var k = end - 1
        while (k > start && s[k] <= ' ') k--
        val isSelfClosing = !isClosing && k >= start && s[k] == '/'
        return TagHeader(name, isClosing, isSelfClosing)
    }

    private fun isBilingualSourceSpan(s: CharSequence, start: Int, end: Int): Boolean {
        val seg = s.subSequence(start, end)
        return seg.contains("bp-src") || seg.contains("data-bp-src")
    }

    private fun isBlockBreakTag(name: String): Boolean = when (name) {
        "p", "div", "section", "article", "h1", "h2", "h3", "h4", "h5", "h6",
        "li", "blockquote", "pre", "tr", "v", "subtitle" -> true
        else -> false
    }

    private fun indexOfChar(s: CharSequence, target: Char, fromIndex: Int): Int {
        val len = s.length
        var i = fromIndex
        while (i < len) {
            if (s[i] == target) return i
            i++
        }
        return -1
    }

    private fun findEntityEnd(s: CharSequence, fromIndex: Int, len: Int): Int {
        val limit = minOf(len, fromIndex + 10)
        var i = fromIndex
        while (i < limit) {
            val c = s[i]
            if (c == ';') return i
            if (c <= ' ' || c == '<' || c == '&') return -1
            i++
        }
        return -1
    }

    private fun decodeEntity(s: CharSequence, start: Int, end: Int): Char? {
        val len = end - start
        if (len <= 0) return null
        if (s[start] == '#') {
            val code = if (len > 2 && (s[start + 1] == 'x' || s[start + 1] == 'X')) {
                parseIntRange(s, start + 2, end, 16)
            } else {
                parseIntRange(s, start + 1, end, 10)
            }
            return if (code in 1..0xFFFF) code.toChar() else null
        }
        return when (s.subSequence(start, end).toString().lowercase(Locale.ROOT)) {
            "amp" -> '&'
            "lt" -> '<'
            "gt" -> '>'
            "quot" -> '"'
            "apos" -> '\''
            "nbsp", "ensp", "emsp", "thinsp" -> ' '
            "mdash" -> '\u2014'
            "ndash" -> '\u2013'
            "hellip" -> '\u2026'
            "laquo" -> '\u00AB'
            "raquo" -> '\u00BB'
            "rsquo" -> '\u2019'
            "lsquo" -> '\u2018'
            "rdquo" -> '\u201D'
            "ldquo" -> '\u201C'
            else -> null
        }
    }

    private fun parseIntRange(s: CharSequence, start: Int, end: Int, radix: Int): Int {
        if (start >= end) return -1
        var acc = 0
        for (i in start until end) {
            val d = Character.digit(s[i], radix)
            if (d < 0) return -1
            acc = acc * radix + d
        }
        return acc
    }

    private fun indexOfByte(data: ByteArray, from: Int, to: Int, target: Byte): Int {
        var i = from
        while (i < to) {
            if (data[i] == target) return i
            i++
        }
        return -1
    }

    private fun indexOfAsciiIgnoreCase(data: ByteArray, from: Int, to: Int, needle: ByteArray): Int {
        val nLen = needle.size
        if (nLen == 0) return from
        val limit = to - nLen
        val firstLower = toLowerAscii(needle[0])
        var i = from
        while (i <= limit) {
            if (toLowerAscii(data[i]) == firstLower) {
                var j = 1
                while (j < nLen && toLowerAscii(data[i + j]) == toLowerAscii(needle[j])) j++
                if (j == nLen) return i
            }
            i++
        }
        return -1
    }

    private fun toLowerAscii(b: Byte): Int {
        val v = b.toInt() and 0xFF
        return if (v in 65..90) v + 32 else v
    }
}
