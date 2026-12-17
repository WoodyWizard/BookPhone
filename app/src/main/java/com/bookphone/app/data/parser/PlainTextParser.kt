package com.bookphone.app.data.parser

import org.jsoup.Jsoup
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

object PlainTextParser {

    private val chapterHeadingRegex = Regex(
        "^(chapter|part|prologue|epilogue|глава|часть|пролог|эпилог)\\b.{0,80}$",
        RegexOption.IGNORE_CASE
    )

    fun parseMetadata(file: File, format: String): BookMetadata {
        val sampleBytes = file.inputStream().use { ins ->
            val buf = ByteArray(16 * 1024)
            val n = ins.read(buf)
            if (n > 0) buf.copyOf(n) else ByteArray(0)
        }
        val text = when (format) {
            "RTF" -> stripRtf(decodeTextSmart(sampleBytes))
            "HTML" -> Jsoup.parse(decodeTextSmart(sampleBytes)).text()
            else -> decodeTextSmart(sampleBytes)
        }

        val (fbTitle, fbAuthor, fbSeries) = MetadataNormalizer.parseFallbackFromFileName(file.name)
        val htmlTitle = if (format == "HTML") {
            Jsoup.parse(decodeTextSmart(sampleBytes)).title().takeIf { it.isNotBlank() }
        } else {
            null
        }
        val title = MetadataNormalizer.normalizeTitle(htmlTitle ?: fbTitle, file.name)
        val lang = MetadataNormalizer.detectLanguage(null, text.take(2000))

        return BookMetadata(
            title = title,
            authorRaw = fbAuthor ?: "",
            seriesName = MetadataNormalizer.normalizeSeries(fbSeries.first),
            seriesIndex = fbSeries.second,
            language = lang,
            annotation = text.lineSequence().filter { it.isNotBlank() }.take(3).joinToString(" ").take(400)
        )
    }

    fun parseDocument(file: File, format: String): BookDocument {
        val rawBytes = file.readBytes()
        val decoded = decodeTextSmart(rawBytes)
        val plainText = when (format) {
            "RTF" -> stripRtf(decoded)
            "HTML" -> {
                val doc = Jsoup.parse(decoded)
                val paras = doc.select("h1, h2, h3, p, blockquote, li")
                if (paras.isNotEmpty()) {
                    paras.joinToString("\n\n") { it.text().trim() }
                } else {
                    doc.body().text()
                }
            }
            else -> decoded
        }

        val (fbTitle, fbAuthor, _) = MetadataNormalizer.parseFallbackFromFileName(file.name)
        val title = MetadataNormalizer.normalizeTitle(fbTitle, file.name)
        val author = MetadataNormalizer.normalizeAuthor(fbAuthor).displayName
        val lang = MetadataNormalizer.detectLanguage(null, plainText.take(3000))

        val paragraphs = splitIntoParagraphs(plainText)
        val chapters = mutableListOf<BookChapter>()
        var currentTitle = title
        var currentBlocks = mutableListOf<DocBlock>()
        var currentChars = 0

        fun flushChapter() {
            if (currentBlocks.isNotEmpty()) {
                chapters.add(BookChapter(chapters.size, currentTitle, currentBlocks.toList()))
                currentBlocks = mutableListOf()
                currentChars = 0
            }
        }

        for (p in paragraphs) {
            val isHeading = p.length <= 90 && chapterHeadingRegex.matches(p)
            if (isHeading && currentBlocks.isNotEmpty()) {
                flushChapter()
                currentTitle = p
                currentBlocks.add(DocBlock.Heading(p, level = 1))
            } else {
                if (currentChars > 28_000 && currentBlocks.size >= 12) {
                    flushChapter()
                    currentTitle = "Part ${chapters.size + 1}"
                }
                if (isHeading && currentBlocks.isEmpty()) {
                    currentTitle = p
                    currentBlocks.add(DocBlock.Heading(p, level = 1))
                } else {
                    currentBlocks.add(DocBlock.Paragraph(p))
                    currentChars += p.length
                }
            }
        }
        flushChapter()

        return BookDocument(
            title = title,
            author = author,
            language = lang,
            chapters = chapters.ifEmpty {
                listOf(BookChapter(0, title, listOf(DocBlock.Paragraph("File is empty."))))
            }
        )
    }

    fun decodeTextSmart(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // Check UTF-8 / UTF-16 BOM
        if (bytes.size >= 3 && (bytes[0].toInt() and 0xFF) == 0xEF &&
            (bytes[1].toInt() and 0xFF) == 0xBB && (bytes[2].toInt() and 0xFF) == 0xBF
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            if (b0 == 0xFE && b1 == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        // Try strict UTF-8 decoding first; fall back to Windows-1251 for legacy Russian TXT/RTF files
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Throwable) {
            try {
                String(bytes, Charset.forName("windows-1251"))
            } catch (_: Throwable) {
                String(bytes, Charsets.UTF_8)
            }
        }
    }

    fun stripRtf(rtf: String): String {
        if (!rtf.trimStart().startsWith("{\\rtf", ignoreCase = true)) return rtf
        val cp1251 = try {
            Charset.forName("windows-1251")
        } catch (_: Throwable) {
            Charsets.ISO_8859_1
        }
        val out = StringBuilder(rtf.length / 2)
        val hexBytes = mutableListOf<Byte>()
        var i = 0
        var depth = 0
        var skipGroupDepth = -1
        val ignoredGroups = setOf(
            "fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "object"
        )

        fun flushHex() {
            if (hexBytes.isNotEmpty()) {
                out.append(String(hexBytes.toByteArray(), cp1251))
                hexBytes.clear()
            }
        }

        while (i < rtf.length) {
            val ch = rtf[i]
            when (ch) {
                '{' -> {
                    flushHex()
                    depth++
                    i++
                }
                '}' -> {
                    flushHex()
                    if (depth == skipGroupDepth) skipGroupDepth = -1
                    depth--
                    i++
                }
                '\\' -> {
                    if (i + 1 >= rtf.length) break
                    val next = rtf[i + 1]
                    when {
                        next == '\'' && i + 3 < rtf.length -> {
                            val hex = rtf.substring(i + 2, i + 4)
                            val b = hex.toIntOrNull(16)
                            if (b != null && skipGroupDepth < 0) hexBytes.add(b.toByte())
                            i += 4
                        }
                        next == '\\' || next == '{' || next == '}' -> {
                            flushHex()
                            if (skipGroupDepth < 0) out.append(next)
                            i += 2
                        }
                        next == '~' -> {
                            flushHex()
                            if (skipGroupDepth < 0) out.append(' ')
                            i += 2
                        }
                        next == '*' -> {
                            flushHex()
                            if (skipGroupDepth < 0) skipGroupDepth = depth
                            i += 2
                        }
                        next.isLetter() -> {
                            flushHex()
                            var j = i + 1
                            while (j < rtf.length && rtf[j].isLetter()) j++
                            val word = rtf.substring(i + 1, j).lowercase(Locale.ROOT)
                            var numStart = j
                            if (j < rtf.length && (rtf[j] == '-' || rtf[j].isDigit())) {
                                j++
                                while (j < rtf.length && rtf[j].isDigit()) j++
                            }
                            val num = if (j > numStart) rtf.substring(numStart, j).toIntOrNull() else null
                            if (j < rtf.length && rtf[j] == ' ') j++

                            if (skipGroupDepth < 0) {
                                when (word) {
                                    "par", "line" -> out.append("\n\n")
                                    "tab" -> out.append(' ')
                                    "u" -> {
                                        if (num != null) {
                                            val codePoint = if (num < 0) num + 65536 else num
                                            out.append(codePoint.toChar())
                                            // Skip fallback '?' char after \uN
                                            if (j < rtf.length && rtf[j] == '?') j++
                                        }
                                    }
                                    in ignoredGroups -> skipGroupDepth = depth
                                }
                            }
                            i = j
                        }
                        else -> {
                            flushHex()
                            i += 2
                        }
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    flushHex()
                    if (skipGroupDepth < 0) out.append(ch)
                    i++
                }
            }
        }
        flushHex()
        return out.toString()
    }

    private fun splitIntoParagraphs(text: String): List<String> {
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val byBlankLine = normalized.split(Regex("\\n\\s*\\n"))
            .map { it.replace(Regex("[ \\t]+"), " ").replace('\n', ' ').trim() }
            .filter { it.isNotEmpty() }
        if (byBlankLine.size > 3) return byBlankLine
        return normalized.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
