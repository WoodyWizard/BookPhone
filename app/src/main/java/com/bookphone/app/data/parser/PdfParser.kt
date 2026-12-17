package com.bookphone.app.data.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import java.io.StringWriter

object PdfParser {

    fun parseMetadata(context: Context, file: File): Pair<BookMetadata, String?> {
        var title: String? = null
        var author: String? = null
        var subject: String? = null
        var pageCount = 0
        var sampleText = ""

        try {
            PDDocument.load(file).use { doc ->
                pageCount = doc.numberOfPages
                val info = doc.documentInformation
                title = info?.title?.takeIf { it.isNotBlank() }
                author = info?.author?.takeIf { it.isNotBlank() }
                subject = info?.subject?.takeIf { it.isNotBlank() }

                if (pageCount > 0) {
                    val stripper = PDFTextStripper().apply {
                        startPage = 1
                        endPage = minOf(2, pageCount)
                    }
                    sampleText = stripper.getText(doc).take(1200)
                }
            }
        } catch (_: Throwable) {
        }

        val coverPath = renderFirstPageCover(context, file)
        if (pageCount == 0) {
            pageCount = countPagesWithPdfRenderer(file)
        }

        val (fbTitle, fbAuthor, fbSeries) = MetadataNormalizer.parseFallbackFromFileName(file.name)
        val finalTitle = MetadataNormalizer.normalizeTitle(title ?: fbTitle, file.name)
        val finalAuthorRaw = author ?: fbAuthor ?: ""
        val detectedLang = MetadataNormalizer.detectLanguage(null, "$finalTitle $sampleText")

        val meta = BookMetadata(
            title = finalTitle,
            authorRaw = finalAuthorRaw,
            seriesName = MetadataNormalizer.normalizeSeries(fbSeries.first),
            seriesIndex = fbSeries.second,
            language = detectedLang,
            annotation = subject?.take(1000) ?: "",
            coverBytes = null,
            totalPages = pageCount
        )
        return meta to coverPath
    }

    fun renderFirstPageCover(context: Context, file: File): String? {
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount <= 0) return null
                    renderer.openPage(0).use { page ->
                        val targetW = 400
                        val aspect = page.height.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val targetH = (targetW * aspect).toInt().coerceIn(200, 680)
                        val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(bmp)
                        canvas.drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val saved = CoverGenerator.saveCoverBitmap(context, file.absolutePath, bmp)
                        bmp.recycle()
                        saved
                    }
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun countPagesWithPdfRenderer(file: File): Int {
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        } catch (_: Throwable) {
            0
        }
    }

    fun extractPageTextLayer(file: File, zeroBasedPageIndex: Int): PdfPageTextLayer {
        return try {
            PDDocument.load(file).use { doc ->
                if (zeroBasedPageIndex < 0 || zeroBasedPageIndex >= doc.numberOfPages) {
                    return PdfPageTextLayer(zeroBasedPageIndex, emptyList(), emptyList())
                }
                val rawWords = mutableListOf<RawWord>()
                val stripper = object : PDFTextStripper() {
                    init {
                        sortByPosition = true
                        startPage = zeroBasedPageIndex + 1
                        endPage = zeroBasedPageIndex + 1
                    }

                    override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                        if (textPositions.isEmpty()) return
                        val pageW = textPositions.first().pageWidth.coerceAtLeast(1f)
                        val pageH = textPositions.first().pageHeight.coerceAtLeast(1f)

                        var currentToken = StringBuilder()
                        var minX = Float.MAX_VALUE
                        var minY = Float.MAX_VALUE
                        var maxX = Float.MIN_VALUE
                        var maxY = Float.MIN_VALUE

                        fun flushToken() {
                            val tok = currentToken.toString().trim()
                            if (tok.isNotEmpty() && minX < maxX) {
                                rawWords.add(
                                    RawWord(
                                        text = tok,
                                        leftNorm = (minX / pageW).coerceIn(0f, 1f),
                                        topNorm = (minY / pageH).coerceIn(0f, 1f),
                                        rightNorm = (maxX / pageW).coerceIn(0f, 1f),
                                        bottomNorm = (maxY / pageH).coerceIn(0f, 1f)
                                    )
                                )
                            }
                            currentToken = StringBuilder()
                            minX = Float.MAX_VALUE
                            minY = Float.MAX_VALUE
                            maxX = Float.MIN_VALUE
                            maxY = Float.MIN_VALUE
                        }

                        for (tp in textPositions) {
                            val u = tp.unicode ?: continue
                            if (u.isBlank()) {
                                flushToken()
                                continue
                            }
                            val x = tp.xDirAdj
                            val w = tp.widthDirAdj.coerceAtLeast(1f)
                            val h = tp.heightDir.coerceAtLeast(6f)
                            val top = (tp.yDirAdj - h * 0.95f).coerceAtLeast(0f)
                            val bottom = (tp.yDirAdj + h * 0.25f).coerceAtMost(pageH)

                            // Split if there is an unexpected horizontal gap between glyphs
                            if (currentToken.isNotEmpty() && x - maxX > h * 0.45f) {
                                flushToken()
                            }

                            currentToken.append(u)
                            if (x < minX) minX = x
                            if (top < minY) minY = top
                            if (x + w > maxX) maxX = x + w
                            if (bottom > maxY) maxY = bottom
                        }
                        flushToken()
                    }
                }
                stripper.writeText(doc, StringWriter())

                // Group words into sentences for 1-tap sentence translation and flashcard context
                val sentences = mutableListOf<String>()
                val finalWords = mutableListOf<PdfWordBox>()
                val sentenceBuf = StringBuilder()
                var sentenceIdx = 0

                rawWords.forEachIndexed { idx, rw ->
                    if (sentenceBuf.isNotEmpty()) sentenceBuf.append(' ')
                    sentenceBuf.append(rw.text)
                    finalWords.add(
                        PdfWordBox(
                            text = rw.text,
                            leftNorm = rw.leftNorm,
                            topNorm = rw.topNorm,
                            rightNorm = rw.rightNorm,
                            bottomNorm = rw.bottomNorm,
                            sentenceIndex = sentenceIdx,
                            wordIndex = idx
                        )
                    )
                    val endsSentence = rw.text.endsWith(".") || rw.text.endsWith("!") || rw.text.endsWith("?")
                    val nextGapBig = idx + 1 < rawWords.size && (rawWords[idx + 1].topNorm - rw.bottomNorm > 0.05f)
                    if (endsSentence || nextGapBig) {
                        sentences.add(sentenceBuf.toString().trim())
                        sentenceBuf.clear()
                        sentenceIdx++
                    }
                }
                if (sentenceBuf.isNotEmpty()) {
                    sentences.add(sentenceBuf.toString().trim())
                }

                PdfPageTextLayer(zeroBasedPageIndex, finalWords, sentences)
            }
        } catch (_: Throwable) {
            PdfPageTextLayer(zeroBasedPageIndex, emptyList(), emptyList())
        }
    }

    fun extractReflowDocument(file: File, fallbackTitle: String, fallbackAuthor: String, language: String): BookDocument {
        val chapters = mutableListOf<BookChapter>()
        try {
            PDDocument.load(file).use { doc ->
                val pageCount = doc.numberOfPages
                val chunkSize = 8
                val stripper = PDFTextStripper().apply { sortByPosition = true }
                var start = 1
                while (start <= pageCount) {
                    val end = minOf(start + chunkSize - 1, pageCount)
                    stripper.startPage = start
                    stripper.endPage = end
                    val raw = stripper.getText(doc)
                    val blocks = raw
                        .split(Regex("\\n\\s*\\n"))
                        .map { it.replace(Regex("\\s+"), " ").trim() }
                        .filter { it.isNotEmpty() }
                        .map { DocBlock.Paragraph(it) }
                    if (blocks.isNotEmpty()) {
                        val label = if (start == end) "Page $start" else "Pages $start-$end"
                        chapters.add(BookChapter(chapters.size, label, blocks))
                    }
                    start = end + 1
                }
            }
        } catch (_: Throwable) {
        }
        return BookDocument(
            title = fallbackTitle,
            author = fallbackAuthor,
            language = language,
            chapters = chapters.ifEmpty {
                listOf(
                    BookChapter(
                        0,
                        fallbackTitle,
                        listOf(DocBlock.Paragraph("This PDF has no extractable text layer (it may be a scanned document)."))
                    )
                )
            }
        )
    }

    private data class RawWord(
        val text: String,
        val leftNorm: Float,
        val topNorm: Float,
        val rightNorm: Float,
        val bottomNorm: Float
    )
}
