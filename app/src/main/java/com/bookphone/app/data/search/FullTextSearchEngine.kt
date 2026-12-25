package com.bookphone.app.data.search

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.parser.BookChapter
import com.bookphone.app.data.parser.BookLoader
import com.bookphone.app.data.parser.DocBlock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class FullTextChunk(
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val text: String
)

data class FullTextHit(
    val bookId: Long,
    val chapterIndex: Int,
    val chapterTitle: String,
    val charOffset: Int,
    val snippet: String,
    val matchedTerms: List<String>
)

data class FullTextIndexProgress(
    val isIndexing: Boolean = false,
    val indexedBooks: Int = 0,
    val totalBooks: Int = 0,
    val totalChunks: Int = 0,
    val currentTitle: String = "",
    val engineName: String = "FTS5"
)

private data class IndexedBookMeta(
    val fileSig: String,
    val minRowId: Long,
    val maxRowId: Long
)

private class FullTextIndexDbHelper(context: Context) :
    SQLiteOpenHelper(context, "bookphone_fts.db", null, 2) {

    @Volatile
    var isFts5: Boolean = true
        private set

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        runCatching { db.enableWriteAheadLogging() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS indexed_books (
                book_id INTEGER PRIMARY KEY,
                file_sig TEXT NOT NULL,
                chunk_count INTEGER NOT NULL,
                indexed_at INTEGER NOT NULL,
                min_rowid INTEGER NOT NULL DEFAULT 0,
                max_rowid INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS fts_meta (
                k TEXT PRIMARY KEY,
                v TEXT NOT NULL
            )
            """.trimIndent()
        )
        val createdFts5 = try {
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS chunks_fts USING fts5(
                    book_id UNINDEXED,
                    chapter_index UNINDEXED,
                    char_offset UNINDEXED,
                    chapter_title,
                    body,
                    tokenize='unicode61 remove_diacritics 2'
                )
                """.trimIndent()
            )
            true
        } catch (_: Throwable) {
            db.execSQL(
                """
                CREATE VIRTUAL TABLE IF NOT EXISTS chunks_fts USING fts4(
                    book_id,
                    chapter_index,
                    char_offset,
                    chapter_title,
                    body,
                    notindexed=book_id,
                    notindexed=chapter_index,
                    notindexed=char_offset,
                    tokenize=unicode61
                )
                """.trimIndent()
            )
            false
        }
        isFts5 = createdFts5
        val cv = ContentValues().apply {
            put("k", "engine")
            put("v", if (createdFts5) "FTS5" else "FTS4")
        }
        db.insertWithOnConflict("fts_meta", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        runCatching {
            db.execSQL("PRAGMA temp_store = MEMORY")
            db.execSQL("PRAGMA cache_size = -16000")
            db.rawQuery("SELECT v FROM fts_meta WHERE k = 'engine' LIMIT 1", null).use { c ->
                if (c.moveToFirst()) {
                    isFts5 = c.getString(0).equals("FTS5", ignoreCase = true)
                }
            }
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            runCatching { db.execSQL("ALTER TABLE indexed_books ADD COLUMN min_rowid INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE indexed_books ADD COLUMN max_rowid INTEGER NOT NULL DEFAULT 0") }
            return
        }
        db.execSQL("DROP TABLE IF EXISTS chunks_fts")
        db.execSQL("DROP TABLE IF EXISTS indexed_books")
        db.execSQL("DROP TABLE IF EXISTS fts_meta")
        onCreate(db)
    }
}

/**
 * High-speed offline Full-Text Search engine (SQLite FTS5 with automatic FTS4 fallback)
 * stored in a dedicated WAL database (`bookphone_fts.db`) so 3,000+ books can be searched
 * in milliseconds without bloating `bookphone.db` or ZIP backups.
 */
class FullTextSearchEngine(
    private val context: Context,
    private val appScope: CoroutineScope
) {
    private val dbHelper by lazy { FullTextIndexDbHelper(context.applicationContext) }
    private val writeLock = Any()

    private val _progress = MutableStateFlow(FullTextIndexProgress())
    val progress: StateFlow<FullTextIndexProgress> = _progress.asStateFlow()

    private var indexJob: Job? = null

    fun refreshStats(totalBooks: Int) {
        appScope.launch(Dispatchers.IO) {
            val stats = readStatsSync()
            _progress.value = _progress.value.copy(
                indexedBooks = stats.first,
                totalBooks = maxOf(totalBooks, stats.first),
                totalChunks = stats.second,
                engineName = if (dbHelper.isFts5) "FTS5" else "FTS4"
            )
        }
    }

    fun startBackgroundIndex(books: List<BookEntity>, forceRebuild: Boolean = false) {
        if (indexJob?.isActive == true && !forceRebuild) return
        indexJob?.cancel()
        indexJob = appScope.launch(Dispatchers.IO) {
            try {
                if (forceRebuild) {
                    clearIndexSync()
                }
                val indexable = books.filter { it.format != BookFormat.PDF }
                val existingMeta = readIndexedMetaSync()
                val pending = indexable.filter { b ->
                    val sig = "${b.fileSize}:${b.lastModified}"
                    existingMeta[b.id]?.fileSig != sig
                }

                // Prune deleted books using O(log N) rowid range when tracked!
                val validIds = indexable.mapTo(HashSet(indexable.size)) { it.id }
                val staleEntries = existingMeta.entries.filter { it.key !in validIds }
                if (staleEntries.isNotEmpty()) {
                    synchronized(writeLock) {
                        val db = dbHelper.writableDatabase
                        db.beginTransaction()
                        try {
                            for ((sid, meta) in staleEntries) {
                                deleteChunksForBookFast(db, sid, meta)
                                db.delete("indexed_books", "book_id = ?", arrayOf(sid.toString()))
                            }
                            db.setTransactionSuccessful()
                        } finally {
                            db.endTransaction()
                        }
                    }
                }

                if (pending.isEmpty()) {
                    val (cnt, chunks) = readStatsSync()
                    _progress.value = FullTextIndexProgress(
                        isIndexing = false,
                        indexedBooks = cnt,
                        totalBooks = indexable.size,
                        totalChunks = chunks,
                        engineName = if (dbHelper.isFts5) "FTS5" else "FTS4"
                    )
                    return@launch
                }

                val alreadyDone = (indexable.size - pending.size).coerceAtLeast(0)
                val initialChunks = readStatsSync().second
                val doneCounter = AtomicInteger(alreadyDone)
                val chunkCounter = AtomicInteger(initialChunks)
                val engineLabel = if (dbHelper.isFts5) "FTS5" else "FTS4"

                _progress.value = FullTextIndexProgress(
                    isIndexing = true,
                    indexedBooks = alreadyDone,
                    totalBooks = indexable.size,
                    totalChunks = initialChunks,
                    currentTitle = pending.first().title,
                    engineName = engineLabel
                )

                val db = dbHelper.writableDatabase
                configureBulkIngestPragmas(db, enable = true)
                try {
                    val parserWorkers = Runtime.getRuntime().availableProcessors().coerceIn(4, 10)
                    val channel = Channel<Pair<BookEntity, List<FullTextChunk>>>(capacity = 24)
                    val workCursor = AtomicInteger(0)
                    val lastProgressEmitAt = AtomicLong(0L)

                    coroutineScope {
                        // Producer pool: N parallel zero-DOM parsers stream extracted chunks nonstop (no batch barriers!)
                        val producers = launch(Dispatchers.IO) {
                            try {
                                coroutineScope {
                                    repeat(parserWorkers) {
                                        launch(Dispatchers.IO) {
                                            while (true) {
                                                coroutineContext.ensureActive()
                                                val idx = workCursor.getAndIncrement()
                                                if (idx >= pending.size) break
                                                val book = pending[idx]
                                                val chunks = extractBookChunksSafe(book)
                                                channel.send(book to chunks)
                                            }
                                        }
                                    }
                                }
                            } finally {
                                channel.close()
                            }
                        }

                        // Consumer writer: 100% overlapped SQLite writer committing every 40 books or 2,500 chunks
                        val consumer = launch(Dispatchers.IO) {
                            val pendingWrite = ArrayList<Pair<BookEntity, List<FullTextChunk>>>(44)
                            var bufferedChunks = 0

                            fun flushWriteBatch() {
                                if (pendingWrite.isEmpty()) return
                                synchronized(writeLock) {
                                    db.beginTransaction()
                                    val insertChunkStmt = db.compileStatement(
                                        "INSERT INTO chunks_fts(book_id, chapter_index, char_offset, chapter_title, body) VALUES (?, ?, ?, ?, ?)"
                                    )
                                    val upsertBookStmt = db.compileStatement(
                                        "INSERT OR REPLACE INTO indexed_books(book_id, file_sig, chunk_count, indexed_at, min_rowid, max_rowid) VALUES (?, ?, ?, ?, ?, ?)"
                                    )
                                    try {
                                        val nowTs = System.currentTimeMillis()
                                        var lastTitle = ""
                                        for ((book, chunks) in pendingWrite) {
                                            // CRITICAL O(N^2) -> O(N) FIX: NEVER scan-delete brand-new books!
                                            val prevMeta = existingMeta[book.id]
                                            if (prevMeta != null) {
                                                deleteChunksForBookFast(db, book.id, prevMeta)
                                            }
                                            var minRowId = 0L
                                            var maxRowId = 0L
                                            for (c in chunks) {
                                                insertChunkStmt.clearBindings()
                                                insertChunkStmt.bindLong(1, book.id)
                                                insertChunkStmt.bindLong(2, c.chapterIndex.toLong())
                                                insertChunkStmt.bindLong(3, c.charOffset.toLong())
                                                insertChunkStmt.bindString(4, c.chapterTitle)
                                                insertChunkStmt.bindString(5, c.text)
                                                val rowId = insertChunkStmt.executeInsert()
                                                if (rowId > 0L) {
                                                    if (minRowId == 0L) minRowId = rowId
                                                    maxRowId = rowId
                                                }
                                            }
                                            upsertBookStmt.clearBindings()
                                            upsertBookStmt.bindLong(1, book.id)
                                            upsertBookStmt.bindString(2, "${book.fileSize}:${book.lastModified}")
                                            upsertBookStmt.bindLong(3, chunks.size.toLong())
                                            upsertBookStmt.bindLong(4, nowTs)
                                            upsertBookStmt.bindLong(5, minRowId)
                                            upsertBookStmt.bindLong(6, maxRowId)
                                            upsertBookStmt.executeInsert()

                                            doneCounter.incrementAndGet()
                                            chunkCounter.addAndGet(chunks.size)
                                            lastTitle = book.title
                                        }
                                        db.setTransactionSuccessful()
                                        val now = System.currentTimeMillis()
                                        val prevEmit = lastProgressEmitAt.get()
                                        val processed = doneCounter.get()
                                        if (processed == indexable.size || (now - prevEmit >= 160L && lastProgressEmitAt.compareAndSet(prevEmit, now))) {
                                            _progress.value = _progress.value.copy(
                                                isIndexing = true,
                                                indexedBooks = processed,
                                                totalBooks = indexable.size,
                                                totalChunks = chunkCounter.get(),
                                                currentTitle = lastTitle
                                            )
                                        }
                                    } finally {
                                        insertChunkStmt.close()
                                        upsertBookStmt.close()
                                        db.endTransaction()
                                    }
                                }
                                pendingWrite.clear()
                                bufferedChunks = 0
                            }

                            for (item in channel) {
                                pendingWrite.add(item)
                                bufferedChunks += item.second.size
                                if (pendingWrite.size >= 40 || bufferedChunks >= 2500) {
                                    flushWriteBatch()
                                }
                            }
                            flushWriteBatch()
                        }

                        producers.join()
                        consumer.join()
                    }
                } finally {
                    configureBulkIngestPragmas(db, enable = false)
                }

                val (finalBooks, finalChunks) = readStatsSync()
                _progress.value = FullTextIndexProgress(
                    isIndexing = false,
                    indexedBooks = finalBooks,
                    totalBooks = indexable.size,
                    totalChunks = finalChunks,
                    currentTitle = "",
                    engineName = engineLabel
                )
            } catch (_: CancellationException) {
                _progress.value = _progress.value.copy(isIndexing = false, currentTitle = "")
            } catch (_: Throwable) {
                _progress.value = _progress.value.copy(isIndexing = false, currentTitle = "")
            }
        }
    }

    fun cancelIndexing() {
        indexJob?.cancel()
        indexJob = null
        _progress.value = _progress.value.copy(isIndexing = false, currentTitle = "")
    }

    suspend fun clearIndex() = withContext(Dispatchers.IO) {
        cancelIndexing()
        clearIndexSync()
        _progress.value = _progress.value.copy(indexedBooks = 0, totalChunks = 0)
    }

    suspend fun search(rawQuery: String, limit: Int = 60): List<FullTextHit> = withContext(Dispatchers.IO) {
        val terms = extractSearchTerms(rawQuery)
        if (terms.isEmpty()) return@withContext emptyList()
        val ftsQuery = buildFtsQuery(rawQuery)
        if (ftsQuery.isBlank()) return@withContext emptyList()

        val db = dbHelper.readableDatabase
        val hits = mutableListOf<FullTextHit>()
        try {
            val sql = if (dbHelper.isFts5) {
                """
                SELECT book_id, chapter_index, char_offset, chapter_title, body
                FROM chunks_fts
                WHERE chunks_fts MATCH ?
                ORDER BY bm25(chunks_fts, 0.0, 0.0, 0.0, 0.5, 1.0)
                LIMIT ?
                """.trimIndent()
            } else {
                """
                SELECT book_id, chapter_index, char_offset, chapter_title, body
                FROM chunks_fts
                WHERE chunks_fts MATCH ?
                LIMIT ?
                """.trimIndent()
            }
            db.rawQuery(sql, arrayOf(ftsQuery, limit.toString())).use { c ->
                while (c.moveToNext()) {
                    val bookId = c.getLong(0)
                    val chIdx = c.getInt(1)
                    val charOff = c.getInt(2)
                    val chTitle = c.getString(3).orEmpty()
                    val body = c.getString(4).orEmpty()
                    val (snippet, matchOffsetInChunk) = extractHighlightedSnippet(body, terms)
                    hits.add(
                        FullTextHit(
                            bookId = bookId,
                            chapterIndex = chIdx,
                            chapterTitle = chTitle,
                            charOffset = (charOff + matchOffsetInChunk).coerceAtLeast(0),
                            snippet = snippet,
                            matchedTerms = terms
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            return@withContext emptyList()
        }
        hits
    }

    private suspend fun extractBookChunksSafe(book: BookEntity): List<FullTextChunk> {
        return try {
            BookLoader.extractChaptersTextFast(context, book, maxChunkChars = 1400)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun deleteChunksForBookFast(db: SQLiteDatabase, bookId: Long, meta: IndexedBookMeta) {
        if (meta.minRowId > 0L && meta.maxRowId >= meta.minRowId) {
            db.delete(
                "chunks_fts",
                "rowid BETWEEN ? AND ? AND book_id = ?",
                arrayOf(meta.minRowId.toString(), meta.maxRowId.toString(), bookId.toString())
            )
        } else {
            db.delete("chunks_fts", "book_id = ?", arrayOf(bookId.toString()))
        }
    }

    private fun configureBulkIngestPragmas(db: SQLiteDatabase, enable: Boolean) {
        synchronized(writeLock) {
            runCatching {
                if (enable) {
                    db.execSQL("PRAGMA synchronous = OFF")
                    db.execSQL("PRAGMA temp_store = MEMORY")
                    db.execSQL("PRAGMA cache_size = -32000")
                    db.execSQL("PRAGMA mmap_size = 134217728")
                    if (dbHelper.isFts5) {
                        db.execSQL("INSERT INTO chunks_fts(chunks_fts, rank) VALUES('automerge', 8)")
                    }
                } else {
                    db.execSQL("PRAGMA synchronous = NORMAL")
                    db.execSQL("PRAGMA cache_size = -16000")
                }
            }
        }
    }

    private fun readIndexedMetaSync(): Map<Long, IndexedBookMeta> {
        val map = HashMap<Long, IndexedBookMeta>()
        runCatching {
            dbHelper.readableDatabase.rawQuery(
                "SELECT book_id, file_sig, min_rowid, max_rowid FROM indexed_books",
                null
            ).use { c ->
                while (c.moveToNext()) {
                    map[c.getLong(0)] = IndexedBookMeta(
                        fileSig = c.getString(1).orEmpty(),
                        minRowId = c.getLong(2),
                        maxRowId = c.getLong(3)
                    )
                }
            }
        }
        return map
    }

    private fun readStatsSync(): Pair<Int, Int> {
        var books = 0
        var chunks = 0
        runCatching {
            dbHelper.readableDatabase.rawQuery("SELECT COUNT(*), COALESCE(SUM(chunk_count), 0) FROM indexed_books", null).use { c ->
                if (c.moveToFirst()) {
                    books = c.getInt(0)
                    chunks = c.getInt(1)
                }
            }
        }
        return books to chunks
    }

    private fun clearIndexSync() {
        synchronized(writeLock) {
            val db = dbHelper.writableDatabase
            db.beginTransaction()
            try {
                db.delete("chunks_fts", null, null)
                db.delete("indexed_books", null, null)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    companion object {
        private val tokenRegex = Regex("[\\p{L}\\p{Nd}]{2,}")

        fun extractSearchTerms(rawQuery: String): List<String> {
            return tokenRegex.findAll(rawQuery.trim())
                .map { it.value.lowercase(Locale.ROOT) }
                .distinct()
                .take(8)
                .toList()
        }

        /**
         * Builds a safe SQLite FTS5/FTS4 MATCH expression:
         * - Preserves quoted phrases ("northern lighthouse")
         * - Appends prefix wildcard (*) to words >= 3 chars for morphological recall
         */
        fun buildFtsQuery(rawQuery: String): String {
            val trimmed = rawQuery.trim()
            if (trimmed.isEmpty()) return ""
            // Quoted exact phrase search
            if (trimmed.length >= 4 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
                val innerTerms = extractSearchTerms(trimmed.substring(1, trimmed.lastIndex))
                if (innerTerms.isNotEmpty()) {
                    return "\"${innerTerms.joinToString(" ")}\""
                }
            }
            val terms = extractSearchTerms(trimmed)
            if (terms.isEmpty()) return ""
            return terms.joinToString(" ") { t ->
                if (t.length >= 3) "$t*" else t
            }
        }

        /**
         * Splits a chapter's blocks into ~720-char paragraph-aligned chunks while preserving
         * exact `chapterCharStart` offsets matching `TextPaginator` so search hits jump cleanly.
         */
        fun chunkChapterBlocks(chapter: BookChapter, maxChunkChars: Int = 720): List<FullTextChunk> {
            val out = mutableListOf<FullTextChunk>()
            val buf = StringBuilder()
            var chunkStartOffset = 0
            var charCursor = 0

            fun flush() {
                val s = buf.toString().trim()
                if (s.isNotEmpty()) {
                    out.add(
                        FullTextChunk(
                            chapterIndex = chapter.index,
                            chapterTitle = chapter.title.ifBlank { "Chapter ${chapter.index + 1}" },
                            charOffset = chunkStartOffset,
                            text = s
                        )
                    )
                }
                buf.clear()
            }

            for (block in chapter.blocks) {
                val (blockText, advance) = when (block) {
                    is DocBlock.Heading -> block.text to (block.text.length + 2)
                    is DocBlock.Paragraph -> block.text to (block.text.length + 1)
                    is DocBlock.Quote -> {
                        val full = if (!block.attribution.isNullOrBlank()) "${block.text}\n- ${block.attribution}" else block.text
                        full to (full.length + 2)
                    }
                    is DocBlock.Poem -> {
                        val joined = block.lines.joinToString("\n")
                        joined to (joined.length + 2)
                    }
                    is DocBlock.Image -> "" to 200
                    is DocBlock.Divider -> "" to 20
                }
                if (blockText.isNotBlank()) {
                    if (buf.isNotEmpty() && buf.length + blockText.length + 1 > maxChunkChars) {
                        flush()
                    }
                    if (buf.isEmpty()) {
                        chunkStartOffset = charCursor
                    } else {
                        buf.append(' ')
                    }
                    buf.append(blockText)
                }
                charCursor += advance
            }
            flush()
            return out
        }

        /**
         * Produces a readable ~170-char excerpt centered around the first matching search term,
         * plus the approximate local offset of that match inside the chunk.
         */
        fun extractHighlightedSnippet(body: String, terms: List<String>, radius: Int = 72): Pair<String, Int> {
            val clean = body.replace(Regex("\\s+"), " ").trim()
            if (clean.isEmpty()) return "" to 0
            val lower = clean.lowercase(Locale.ROOT)
            var bestIdx = -1
            for (t in terms) {
                val i = lower.indexOf(t)
                if (i >= 0 && (bestIdx < 0 || i < bestIdx)) {
                    bestIdx = i
                }
            }
            if (bestIdx < 0) {
                val head = if (clean.length > radius * 2) clean.take(radius * 2).trimEnd() + "..." else clean
                return head to 0
            }
            var start = (bestIdx - radius).coerceAtLeast(0)
            if (start > 0) {
                val nextSpace = clean.indexOf(' ', start)
                if (nextSpace in start until bestIdx) start = nextSpace + 1
            }
            var end = (bestIdx + radius + 36).coerceAtMost(clean.length)
            if (end < clean.length) {
                val prevSpace = clean.lastIndexOf(' ', end)
                if (prevSpace > bestIdx) end = prevSpace
            }
            val prefix = if (start > 0) "..." else ""
            val suffix = if (end < clean.length) "..." else ""
            return (prefix + clean.substring(start, end).trim() + suffix) to bestIdx
        }
    }
}
