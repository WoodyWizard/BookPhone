package com.bookphone.app.data.parser

import android.content.Context
import android.net.Uri
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object BookLoader {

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
