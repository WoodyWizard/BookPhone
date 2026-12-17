package com.bookphone.app.data.scanner

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.ScanRootEntity
import com.bookphone.app.data.parser.BookMetadata
import com.bookphone.app.data.parser.CoverGenerator
import com.bookphone.app.data.parser.EpubParser
import com.bookphone.app.data.parser.Fb2Parser
import com.bookphone.app.data.parser.MetadataNormalizer
import com.bookphone.app.data.parser.PdfParser
import com.bookphone.app.data.parser.PlainTextParser
import com.bookphone.app.data.smartlib.BookFingerprint
import com.bookphone.app.data.smartlib.LibraryIntelligence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

data class ScanProgress(
    val isScanning: Boolean = false,
    val discoveredFiles: Int = 0,
    val processedFiles: Int = 0,
    val addedOrUpdated: Int = 0,
    val currentFileName: String = "",
    val lastError: String? = null
)

class LibraryScanner(
    private val context: Context,
    private val database: BookPhoneDatabase
) {
    private val _progress = MutableStateFlow(ScanProgress())
    val progress: StateFlow<ScanProgress> = _progress.asStateFlow()

    private data class DiscoveredBookFile(
        val pathOrUri: String,
        val isContentUri: Boolean,
        val fileName: String,
        val format: String,
        val fileSize: Long,
        val lastModified: Long,
        val directFile: File? = null
    )

    companion object {
        fun detectFormat(fileName: String): String? {
            val lower = fileName.lowercase(Locale.ROOT)
            return when {
                lower.endsWith(".fb2.zip") -> BookFormat.FB2_ZIP
                lower.endsWith(".fb2") -> BookFormat.FB2
                lower.endsWith(".epub") -> BookFormat.EPUB
                lower.endsWith(".pdf") -> BookFormat.PDF
                lower.endsWith(".txt") -> BookFormat.TXT
                lower.endsWith(".rtf") -> BookFormat.RTF
                lower.endsWith(".html") || lower.endsWith(".htm") -> BookFormat.HTML
                else -> null
            }
        }
    }

    suspend fun addAndScanDirectFolder(folderPath: String): Int = withContext(Dispatchers.IO) {
        val dir = File(folderPath)
        if (!dir.exists() || !dir.isDirectory) return@withContext 0
        val rootDao = database.scanRootDao()
        val existing = rootDao.findByPath(dir.absolutePath)
        val rootId = existing?.id ?: rootDao.upsert(
            ScanRootEntity(
                pathOrUri = dir.absolutePath,
                displayName = dir.name.ifBlank { dir.absolutePath },
                isContentUri = false
            )
        )
        scanRoot(
            ScanRootEntity(
                id = rootId,
                pathOrUri = dir.absolutePath,
                displayName = dir.name.ifBlank { dir.absolutePath },
                isContentUri = false
            )
        )
    }

    suspend fun addAndScanTreeUri(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        val docTree = DocumentFile.fromTreeUri(context, treeUri)
        val displayName = docTree?.name ?: treeUri.lastPathSegment ?: "Selected Folder"
        val rootDao = database.scanRootDao()
        val uriStr = treeUri.toString()
        val existing = rootDao.findByPath(uriStr)
        val rootId = existing?.id ?: rootDao.upsert(
            ScanRootEntity(
                pathOrUri = uriStr,
                displayName = displayName,
                isContentUri = true
            )
        )
        scanRoot(
            ScanRootEntity(
                id = rootId,
                pathOrUri = uriStr,
                displayName = displayName,
                isContentUri = true
            )
        )
    }

    suspend fun rescanAllRoots(): Int = withContext(Dispatchers.IO) {
        val roots = database.scanRootDao().getAllRoots()
        var total = 0
        for (root in roots) {
            total += scanRoot(root)
        }
        total
    }

    suspend fun scanRoot(root: ScanRootEntity): Int = withContext(Dispatchers.IO) {
        if (_progress.value.isScanning) return@withContext 0
        _progress.value = ScanProgress(isScanning = true, currentFileName = "Scanning for books...")

        try {
            val discovered = if (root.isContentUri) {
                discoverSafTree(Uri.parse(root.pathOrUri))
            } else {
                discoverDirectDirectory(File(root.pathOrUri))
            }

            _progress.value = ScanProgress(
                isScanning = true,
                discoveredFiles = discovered.size,
                processedFiles = 0,
                currentFileName = "Indexing ${discovered.size} files..."
            )

            val bookDao = database.bookDao()
            val existingSigs = bookDao.getSignaturesForRoot(root.id).associateBy { it.filePath }.toMutableMap()
            val discoveredPaths = discovered.mapTo(HashSet(discovered.size)) { it.pathOrUri }

            // Move-proof reconciliation: before deleting missing paths, match newly appeared files
            // by their fast content fingerprint so moving/renaming folders preserves progress & bookmarks!
            val missingSigs = existingSigs.values.filter { it.filePath !in discoveredPaths }
            val newItems = discovered.filter { it.pathOrUri !in existingSigs }
            val relocatedBookIds = HashSet<Long>()
            val relocatedPaths = HashSet<String>()

            if (missingSigs.isNotEmpty() && newItems.isNotEmpty()) {
                val missingByFingerprint = missingSigs
                    .filter { it.bookFingerprint.isNotBlank() }
                    .groupBy { it.bookFingerprint }
                    .mapValues { it.value.toMutableList() }

                val missingBySizeFallback = missingSigs
                    .filter { it.bookFingerprint.isBlank() && it.fileSize > 1024L }
                    .groupBy { it.fileSize }
                    .mapValues { it.value.toMutableList() }

                for (item in newItems) {
                    val fp = computeFingerprint(item)
                    val matchedSig = if (fp.isNotBlank()) {
                        missingByFingerprint[fp]?.removeFirstOrNull()
                    } else {
                        null
                    } ?: missingBySizeFallback[item.fileSize]?.removeFirstOrNull()

                    if (matchedSig != null) {
                        bookDao.relocateBookFile(
                            bookId = matchedSig.id,
                            newPath = item.pathOrUri,
                            newFileName = item.fileName,
                            newRootId = root.id,
                            isContentUri = item.isContentUri,
                            lastModified = item.lastModified
                        )
                        relocatedBookIds.add(matchedSig.id)
                        relocatedPaths.add(item.pathOrUri)
                        existingSigs.remove(matchedSig.filePath)
                        existingSigs[item.pathOrUri] = matchedSig.copy(
                            filePath = item.pathOrUri,
                            lastModified = item.lastModified,
                            bookFingerprint = fp.ifBlank { matchedSig.bookFingerprint }
                        )
                    }
                }
            }

            // Delete books genuinely removed from disk (never deleting relocated books)
            val staleIds = missingSigs
                .filter { it.id !in relocatedBookIds }
                .map { it.id }
            if (staleIds.isNotEmpty()) {
                staleIds.chunked(250).forEach { chunk -> bookDao.deleteByIds(chunk) }
            }

            // Incremental filter: only parse new, changed, or legacy un-fingerprinted files
            val toParse = discovered.filter { item ->
                if (item.pathOrUri in relocatedPaths) return@filter false
                val sig = existingSigs[item.pathOrUri]
                sig == null ||
                    sig.bookFingerprint.isBlank() ||
                    (!sig.manualMetadata && (sig.fileSize != item.fileSize || sig.lastModified != item.lastModified))
            }

            val processedCounter = AtomicInteger(discovered.size - toParse.size)
            val addedCounter = AtomicInteger(0)
            val semaphore = Semaphore(6)
            val batchBuffer = mutableListOf<BookEntity>()
            val batchLock = Any()

            coroutineScope {
                toParse.map { item ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val existingId = existingSigs[item.pathOrUri]?.id ?: 0L
                            val entity = parseBookFile(item, root.id, existingId)
                            val done = processedCounter.incrementAndGet()
                            if (entity != null) {
                                addedCounter.incrementAndGet()
                                if (existingId > 0L) {
                                    // Preserve reading progress, bookmarks (avoid REPLACE cascade!) and manual edits
                                    val old = bookDao.getBookById(existingId)
                                    if (old != null) {
                                        val merged = if (old.manualMetadata) {
                                            old.copy(
                                                fileSize = entity.fileSize,
                                                lastModified = entity.lastModified,
                                                bookFingerprint = entity.bookFingerprint.ifBlank { old.bookFingerprint },
                                                workGroupId = old.workGroupId?.takeIf { it.isNotBlank() } ?: entity.workGroupId,
                                                genres = old.genres.ifBlank { entity.genres },
                                                publicationYear = old.publicationYear ?: entity.publicationYear,
                                                originalTitle = old.originalTitle ?: entity.originalTitle,
                                                openingSnippet = old.openingSnippet.ifBlank { entity.openingSnippet }
                                            )
                                        } else {
                                            entity.copy(
                                                id = old.id,
                                                readingStatus = old.readingStatus,
                                                progressPercent = old.progressPercent,
                                                currentChapterIndex = old.currentChapterIndex,
                                                currentPageIndex = old.currentPageIndex,
                                                currentCharOffset = old.currentCharOffset,
                                                totalChapters = if (old.totalChapters > 0) old.totalChapters else entity.totalChapters,
                                                totalPages = if (old.totalPages > 0) old.totalPages else entity.totalPages,
                                                lastReadAt = old.lastReadAt,
                                                addedAt = old.addedAt,
                                                isAiTranslated = old.isAiTranslated,
                                                sourceBookId = old.sourceBookId,
                                                translatedByModel = old.translatedByModel,
                                                transformMode = old.transformMode,
                                                coverPath = entity.coverPath ?: old.coverPath,
                                                annotation = entity.annotation.ifBlank { old.annotation }
                                            )
                                        }
                                        bookDao.updateBook(merged)
                                    } else {
                                        bookDao.insertBook(entity.copy(id = 0L))
                                    }
                                } else {
                                    var toFlush: List<BookEntity>? = null
                                    synchronized(batchLock) {
                                        batchBuffer.add(entity)
                                        if (batchBuffer.size >= 80) {
                                            toFlush = batchBuffer.toList()
                                            batchBuffer.clear()
                                        }
                                    }
                                    toFlush?.let { bookDao.upsertBooks(it) }
                                }
                            }
                            if (done % 10 == 0 || done == discovered.size) {
                                _progress.value = ScanProgress(
                                    isScanning = true,
                                    discoveredFiles = discovered.size,
                                    processedFiles = done,
                                    addedOrUpdated = addedCounter.get(),
                                    currentFileName = item.fileName
                                )
                            }
                        }
                    }
                }.awaitAll()
            }

            if (batchBuffer.isNotEmpty()) {
                bookDao.upsertBooks(batchBuffer.toList())
            }

            database.scanRootDao().updateScanStats(
                rootId = root.id,
                count = discovered.size,
                scannedAt = System.currentTimeMillis()
            )
            discovered.size
        } catch (t: Throwable) {
            _progress.value = _progress.value.copy(isScanning = false, lastError = t.message)
            0
        } finally {
            _progress.value = _progress.value.copy(isScanning = false)
        }
    }

    private fun discoverDirectDirectory(rootDir: File): List<DiscoveredBookFile> {
        val out = mutableListOf<DiscoveredBookFile>()
        if (!rootDir.exists() || !rootDir.isDirectory) return out
        val stack = ArrayDeque<File>()
        stack.addLast(rootDir)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    stack.addLast(child)
                } else if (child.isFile) {
                    val fmt = detectFormat(child.name) ?: continue
                    out.add(
                        DiscoveredBookFile(
                            pathOrUri = child.absolutePath,
                            isContentUri = false,
                            fileName = child.name,
                            format = fmt,
                            fileSize = child.length(),
                            lastModified = child.lastModified(),
                            directFile = child
                        )
                    )
                }
            }
        }
        return out
    }

    private fun discoverSafTree(treeUri: Uri): List<DiscoveredBookFile> {
        val out = mutableListOf<DiscoveredBookFile>()
        val resolver = context.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val stack = ArrayDeque<String>()
        stack.addLast(rootDocId)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        while (stack.isNotEmpty()) {
            val parentId = stack.removeLast()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            try {
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val docId = cursor.getString(idIdx) ?: continue
                        val name = cursor.getString(nameIdx) ?: continue
                        if (name.startsWith(".")) continue
                        val mime = cursor.getString(mimeIdx) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            stack.addLast(docId)
                        } else {
                            val fmt = detectFormat(name) ?: continue
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            out.add(
                                DiscoveredBookFile(
                                    pathOrUri = docUri.toString(),
                                    isContentUri = true,
                                    fileName = name,
                                    format = fmt,
                                    fileSize = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L,
                                    lastModified = if (modIdx >= 0) cursor.getLong(modIdx) else 0L,
                                    directFile = null
                                )
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }
        return out
    }

    private fun parseBookFile(item: DiscoveredBookFile, rootId: Long, existingId: Long): BookEntity? {
        return try {
            var tempCopy: File? = null
            val workingFile = item.directFile ?: run {
                // Copy SAF content stream to a small temporary file when parser needs random access (EPUB/PDF)
                if (item.format == BookFormat.FB2 || item.format == BookFormat.FB2_ZIP) {
                    null
                } else {
                    copyUriToTempFile(Uri.parse(item.pathOrUri), item.fileName)?.also { tempCopy = it }
                }
            }

            var coverPath: String? = null
            val metadata: BookMetadata = try {
                when (item.format) {
                    BookFormat.FB2, BookFormat.FB2_ZIP -> {
                        val isZip = item.format == BookFormat.FB2_ZIP
                        if (workingFile != null) {
                            Fb2Parser.parseMetadata(workingFile, isZip)
                        } else {
                            context.contentResolver.openInputStream(Uri.parse(item.pathOrUri))?.use { stream ->
                                Fb2Parser.parseMetadataFromStream(stream, item.fileName, isZip)
                            } ?: fallbackMeta(item.fileName)
                        }
                    }
                    BookFormat.EPUB -> {
                        if (workingFile != null) EpubParser.parseMetadata(workingFile) else fallbackMeta(item.fileName)
                    }
                    BookFormat.PDF -> {
                        if (workingFile != null) {
                            val (meta, pdfCover) = PdfParser.parseMetadata(context, workingFile)
                            coverPath = pdfCover
                            meta
                        } else {
                            fallbackMeta(item.fileName)
                        }
                    }
                    BookFormat.TXT, BookFormat.RTF, BookFormat.HTML -> {
                        if (workingFile != null) PlainTextParser.parseMetadata(workingFile, item.format) else fallbackMeta(item.fileName)
                    }
                    else -> fallbackMeta(item.fileName)
                }
            } finally {
                tempCopy?.delete()
            }

            if (coverPath == null && metadata.coverBytes != null) {
                coverPath = CoverGenerator.saveCoverThumbnail(context, item.pathOrUri, metadata.coverBytes)
            }

            val normAuthor = MetadataNormalizer.normalizeAuthor(metadata.authorRaw)
            val normSeries = MetadataNormalizer.normalizeSeries(metadata.seriesName)
            val colorSeed = MetadataNormalizer.computeColorSeed(metadata.title, normAuthor.displayName, normSeries)
            val fingerprint = computeFingerprint(item)

            val rawEntity = BookEntity(
                id = existingId,
                filePath = item.pathOrUri,
                isContentUri = item.isContentUri,
                rootId = rootId,
                fileName = item.fileName,
                format = item.format,
                fileSize = item.fileSize,
                lastModified = item.lastModified,
                title = metadata.title,
                authorRaw = metadata.authorRaw,
                authorNormalized = normAuthor.displayName,
                authorSortKey = normAuthor.sortKey,
                seriesName = normSeries,
                seriesIndex = metadata.seriesIndex,
                language = metadata.language,
                annotation = metadata.annotation,
                coverPath = coverPath,
                coverColorSeed = colorSeed,
                totalPages = metadata.totalPages,
                estimatedWordCount = metadata.estimatedWordCount,
                bookFingerprint = fingerprint,
                genres = metadata.genres,
                publicationYear = metadata.publicationYear,
                originalTitle = metadata.originalTitle,
                openingSnippet = metadata.openingSnippet
            )
            rawEntity.copy(workGroupId = LibraryIntelligence.computeWorkGroupId(rawEntity))
        } catch (_: Throwable) {
            val (fbTitle, fbAuthor, fbSeries) = MetadataNormalizer.parseFallbackFromFileName(item.fileName)
            val normAuthor = MetadataNormalizer.normalizeAuthor(fbAuthor)
            val normSeries = MetadataNormalizer.normalizeSeries(fbSeries.first)
            val title = MetadataNormalizer.normalizeTitle(fbTitle, item.fileName)
            val rawEntity = BookEntity(
                id = existingId,
                filePath = item.pathOrUri,
                isContentUri = item.isContentUri,
                rootId = rootId,
                fileName = item.fileName,
                format = item.format,
                fileSize = item.fileSize,
                lastModified = item.lastModified,
                title = title,
                authorRaw = fbAuthor ?: "",
                authorNormalized = normAuthor.displayName,
                authorSortKey = normAuthor.sortKey,
                seriesName = normSeries,
                seriesIndex = fbSeries.second,
                language = MetadataNormalizer.detectLanguage(null, title),
                coverColorSeed = MetadataNormalizer.computeColorSeed(title, normAuthor.displayName, normSeries),
                bookFingerprint = computeFingerprint(item)
            )
            rawEntity.copy(workGroupId = LibraryIntelligence.computeWorkGroupId(rawEntity))
        }
    }

    private fun computeFingerprint(item: DiscoveredBookFile): String {
        return if (item.directFile != null) {
            BookFingerprint.compute(item.directFile)
        } else {
            BookFingerprint.computeFromUri(context, Uri.parse(item.pathOrUri), item.fileSize)
        }
    }

    private fun copyUriToTempFile(uri: Uri, fileName: String): File? {
        return try {
            val tempDir = File(context.cacheDir, "scan_tmp").apply { mkdirs() }
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val tmp = File(tempDir, "${System.nanoTime()}_$safeName")
            context.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(tmp).use { out -> ins.copyTo(out, 32 * 1024) }
            } ?: return null
            tmp
        } catch (_: Throwable) {
            null
        }
    }

    private fun fallbackMeta(fileName: String): BookMetadata {
        val (title, author, series) = MetadataNormalizer.parseFallbackFromFileName(fileName)
        return BookMetadata(
            title = MetadataNormalizer.normalizeTitle(title, fileName),
            authorRaw = author ?: "",
            seriesName = MetadataNormalizer.normalizeSeries(series.first),
            seriesIndex = series.second
        )
    }
}
