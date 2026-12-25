package com.bookphone.app.data.parser

import android.content.Context
import android.net.Uri
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.search.FullTextChunk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicLong

object BookLoader {

    private val tmpSeq = AtomicLong(0L)

    suspend fun loadDocument(context: Context, book: BookEntity): BookDocument = withContext(Dispatchers.IO) {
        val localFile = resolveReadableFile(context, book)
            ?: return@withContext BookDocument(
                title = book.title,
                author = book.authorNormalized,
                language = book.language,
                chapters = listOf(
                    BookChapter(
                        0,
                        book.title,
                        listOf(DocBlock.Paragraph("Book file is unavailable. It may have been moved or deleted."))
                    )
                )
            )

        val rawDoc = when (book.format) {
            BookFormat.FB2 -> Fb2Parser.parseDocument(localFile, isZip = false)
            BookFormat.FB2_ZIP -> Fb2Parser.parseDocument(localFile, isZip = true)
            BookFormat.EPUB -> EpubParser.parseDocument(localFile)
            BookFormat.PDF -> PdfParser.extractReflowDocument(localFile, book.title, book.authorNormalized, book.language)
            BookFormat.TXT, BookFormat.RTF, BookFormat.HTML -> PlainTextParser.parseDocument(localFile, book.format)
            else -> PlainTextParser.parseDocument(localFile, BookFormat.TXT)
        }
        SmartChapterSplitter.normalizeIfNeeded(rawDoc)
    }

    /**
     * Zero-DOM, zero-image streaming chapter text extractor for Full-Text Search (FTS5).
     * Never decodes embedded images and streams SAF FB2/FB2.ZIP directly without temp copies.
     */
    suspend fun extractChaptersTextFast(
        context: Context,
        book: BookEntity,
        maxChunkChars: Int = 1400
    ): List<FullTextChunk> = withContext(Dispatchers.IO) {
        try {
            if (!book.isContentUri) {
                val file = File(book.filePath)
                if (!file.exists() || !file.canRead()) return@withContext emptyList()
                return@withContext when (book.format) {
                    BookFormat.FB2 -> Fb2Parser.extractChaptersTextFast(file, isZip = false, maxChunkChars = maxChunkChars)
                    BookFormat.FB2_ZIP -> Fb2Parser.extractChaptersTextFast(file, isZip = true, maxChunkChars = maxChunkChars)
                    BookFormat.EPUB -> EpubParser.extractChaptersTextFast(file, maxChunkChars = maxChunkChars)
                    BookFormat.TXT, BookFormat.RTF, BookFormat.HTML ->
                        PlainTextParser.extractChaptersTextFast(file, book.format, maxChunkChars = maxChunkChars)
                    else -> emptyList()
                }
            }

            val uri = Uri.parse(book.filePath)
            if (book.format == BookFormat.FB2 || book.format == BookFormat.FB2_ZIP) {
                return@withContext context.contentResolver.openInputStream(uri)?.use { ins ->
                    Fb2Parser.extractChaptersTextFastFromStream(
                        rawStream = ins,
                        isZip = book.format == BookFormat.FB2_ZIP,
                        maxChunkChars = maxChunkChars
                    )
                } ?: emptyList()
            }

            // Thread-safe isolated temp copy for SAF random-access formats (EPUB/TXT/RTF/HTML)
            val tmp = copySafUriToIsolatedTemp(context, uri, book.fileName) ?: return@withContext emptyList()
            try {
                when (book.format) {
                    BookFormat.EPUB -> EpubParser.extractChaptersTextFast(tmp, maxChunkChars = maxChunkChars)
                    BookFormat.TXT, BookFormat.RTF, BookFormat.HTML ->
                        PlainTextParser.extractChaptersTextFast(tmp, book.format, maxChunkChars = maxChunkChars)
                    else -> emptyList()
                }
            } finally {
                tmp.delete()
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Ultra-fast partial lexical sampler (~13.5 KB prose) for the i+1 Vocabulary Compass.
     * Avoids reading/parsing 95%+ of each book and never decodes images or Jsoup DOM trees.
     */
    suspend fun extractLexicalSampleFast(
        context: Context,
        book: BookEntity,
        targetChars: Int = 13_500
    ): String = withContext(Dispatchers.IO) {
        try {
            if (book.format == BookFormat.PDF) {
                val fallback = "${book.annotation}\n${book.openingSnippet}".trim()
                if (fallback.length >= 220) return@withContext fallback
            }
            if (!book.isContentUri) {
                val file = File(book.filePath)
                if (!file.exists() || !file.canRead()) {
                    return@withContext "${book.annotation}\n${book.openingSnippet}".trim()
                }
                val sample = when (book.format) {
                    BookFormat.FB2 -> Fb2Parser.extractLexicalSampleFast(file, isZip = false, targetChars = targetChars)
                    BookFormat.FB2_ZIP -> Fb2Parser.extractLexicalSampleFast(file, isZip = true, targetChars = targetChars)
                    BookFormat.EPUB -> EpubParser.extractLexicalSampleFast(file, targetChars = targetChars)
                    BookFormat.TXT, BookFormat.RTF, BookFormat.HTML ->
                        PlainTextParser.extractLexicalSampleFast(file, book.format, targetChars = targetChars)
                    BookFormat.PDF -> {
                        val doc = PdfParser.extractReflowDocument(file, book.title, book.authorNormalized, book.language)
                        doc.chapters.take(2).flatMap { it.blocks }.filterIsInstance<DocBlock.Paragraph>()
                            .joinToString("\n") { it.text }.take(targetChars)
                    }
                    else -> ""
                }
                return@withContext sample.ifBlank { "${book.annotation}\n${book.openingSnippet}".trim() }
            }

            val uri = Uri.parse(book.filePath)
            if (book.format == BookFormat.FB2 || book.format == BookFormat.FB2_ZIP) {
                val sample = context.contentResolver.openInputStream(uri)?.use { ins ->
                    Fb2Parser.extractLexicalSampleFastFromStream(
                        rawStream = ins,
                        isZip = book.format == BookFormat.FB2_ZIP,
                        targetChars = targetChars
                    )
                }.orEmpty()
                return@withContext sample.ifBlank { "${book.annotation}\n${book.openingSnippet}".trim() }
            }
            if (book.format == BookFormat.TXT || book.format == BookFormat.HTML) {
                val sample = context.contentResolver.openInputStream(uri)?.use { ins ->
                    val buf = ByteArray(32 * 1024)
                    val n = ins.read(buf)
                    if (n <= 0) "" else {
                        val decoded = PlainTextParser.decodeTextSmart(if (n == buf.size) buf else buf.copyOf(n))
                        if (book.format == BookFormat.HTML) FastTextExtractor.stripMarkupFast(decoded, targetChars) else decoded.take(targetChars)
                    }
                }.orEmpty()
                return@withContext sample.ifBlank { "${book.annotation}\n${book.openingSnippet}".trim() }
            }

            val tmp = copySafUriToIsolatedTemp(context, uri, book.fileName)
                ?: return@withContext "${book.annotation}\n${book.openingSnippet}".trim()
            try {
                val sample = when (book.format) {
                    BookFormat.EPUB -> EpubParser.extractLexicalSampleFast(tmp, targetChars = targetChars)
                    BookFormat.RTF -> PlainTextParser.extractLexicalSampleFast(tmp, book.format, targetChars = targetChars)
                    else -> ""
                }
                sample.ifBlank { "${book.annotation}\n${book.openingSnippet}".trim() }
            } finally {
                tmp.delete()
            }
        } catch (_: Throwable) {
            "${book.annotation}\n${book.openingSnippet}".trim()
        }
    }

    private fun copySafUriToIsolatedTemp(context: Context, uri: Uri, fileName: String): File? {
        return try {
            val dir = File(context.cacheDir, "idx_tmp").apply { mkdirs() }
            val ext = fileName.substringAfterLast('.', "bin").take(8).replace(Regex("[^A-Za-z0-9]"), "")
            val tmp = File(dir, "t_${tmpSeq.incrementAndGet()}.$ext")
            context.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(tmp).use { out -> ins.copyTo(out, 64 * 1024) }
            } ?: return null
            tmp
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun resolveReadableFile(context: Context, book: BookEntity): File? = withContext(Dispatchers.IO) {
        if (!book.isContentUri) {
            val f = File(book.filePath)
            return@withContext if (f.exists() && f.canRead()) f else null
        }
        return@withContext try {
            val cacheDir = File(context.cacheDir, "open_books").apply { mkdirs() }
            val ext = book.fileName.substringAfterLast('.', "bin").take(12)
            val cached = File(cacheDir, "book_${book.id}_${book.lastModified}.$ext")
            if (cached.exists() && cached.length() > 0L) {
                cached
            } else {
                // Keep open_books cache lean (max 8 recent SAF books)
                cacheDir.listFiles()
                    ?.sortedByDescending { it.lastModified() }
                    ?.drop(8)
                    ?.forEach { it.delete() }
                context.contentResolver.openInputStream(Uri.parse(book.filePath))?.use { ins ->
                    FileOutputStream(cached).use { out -> ins.copyTo(out, 64 * 1024) }
                } ?: return@withContext null
                cached
            }
        } catch (_: Throwable) {
            null
        }
    }
}
