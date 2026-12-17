package com.bookphone.app.data.translate

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

data class DefinitionEntry(
    val language: String, // "en" or "ru"
    val lemma: String,
    val stressedForm: String,
    val pos: String,
    val definition: String,
    val example: String,
    val synonyms: List<String>
)

data class DefinitionLookupMatch(
    val language: String,
    val matchedLemma: String,
    val stressedForm: String,
    val entries: List<DefinitionEntry>
)

/**
 * 100% offline explanatory dictionary backed by a gzip-compressed SQLite asset
 * (`definitions_en_ru.bin`):
 *  - English: Open English WordNet 2026 (~114,000 lemmas, 145,000+ definitions, examples & synonyms)
 *  - Russian: Russian Wiktionary (~275,000 definitions with stress marks, examples & synonyms)
 */
class OfflineDefinitionsDictionary(private val context: Context) {

    companion object {
        private const val ASSET_NAME = "definitions_en_ru.bin"
        private const val DB_FILE_NAME = "definitions_en_ru_v1.db"
    }

    private val initMutex = Mutex()
    @Volatile
    private var db: SQLiteDatabase? = null

    suspend fun ensureInitialized() {
        if (db != null) return
        initMutex.withLock {
            if (db != null) return
            withContext(Dispatchers.IO) {
                val dbFile = File(context.filesDir, DB_FILE_NAME)
                if (!dbFile.exists() || dbFile.length() < 1_000_000L) {
                    val tmpFile = File(context.filesDir, "$DB_FILE_NAME.tmp")
                    try {
                        context.assets.open(ASSET_NAME).use { raw ->
                            val buffered = BufferedInputStream(raw, 64 * 1024)
                            buffered.mark(4)
                            val b0 = buffered.read()
                            val b1 = buffered.read()
                            buffered.reset()
                            val input = if (b0 == 0x1F && b1 == 0x8B) {
                                GZIPInputStream(buffered, 64 * 1024)
                            } else {
                                buffered
                            }
                            input.use { src ->
                                FileOutputStream(tmpFile).use { out ->
                                    src.copyTo(out, 64 * 1024)
                                }
                            }
                        }
                        if (dbFile.exists()) dbFile.delete()
                        tmpFile.renameTo(dbFile)
                    } catch (_: Throwable) {
                        tmpFile.delete()
                    }
                }
                if (dbFile.exists() && dbFile.length() > 100_000L) {
                    db = SQLiteDatabase.openDatabase(
                        dbFile.absolutePath,
                        null,
                        SQLiteDatabase.OPEN_READONLY
                    )
                }
            }
        }
    }

    suspend fun lookupEnglish(rawWordOrPhrase: String): DefinitionLookupMatch? = withContext(Dispatchers.IO) {
        ensureInitialized()
        val database = db ?: return@withContext null
        val cleaned = rawWordOrPhrase.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return@withContext null

        val isMulti = cleaned.contains(' ')
        if (isMulti) {
            val words = cleaned.split(' ').map { EnglishLemmatizer.cleanWord(it) }.filter { it.isNotEmpty() }
            if (words.isEmpty() || words.size > 3) return@withContext null
            val direct = words.joinToString(" ")
            queryEnglish(database, direct).takeIf { it.isNotEmpty() }?.let {
                return@withContext DefinitionLookupMatch("en", direct, "", it)
            }
            val tail = words.drop(1).joinToString(" ")
            for (head in EnglishLemmatizer.candidates(words.first())) {
                val cand = "$head $tail"
                if (cand == direct) continue
                queryEnglish(database, cand).takeIf { it.isNotEmpty() }?.let {
                    return@withContext DefinitionLookupMatch("en", cand, "", it)
                }
            }
            return@withContext null
        }

        for (cand in EnglishLemmatizer.candidates(cleaned)) {
            val rows = queryEnglish(database, cand)
            if (rows.isNotEmpty()) {
                return@withContext DefinitionLookupMatch("en", cand, "", rows)
            }
        }
        null
    }

    suspend fun lookupRussian(rawWord: String): DefinitionLookupMatch? = withContext(Dispatchers.IO) {
        ensureInitialized()
        val database = db ?: return@withContext null
        val candidates = RussianLemmatizer.candidates(rawWord)
        for (cand in candidates) {
            val rows = queryRussian(database, cand)
            if (rows.isNotEmpty()) {
                val primary = rows.first()
                return@withContext DefinitionLookupMatch(
                    language = "ru",
                    matchedLemma = primary.lemma,
                    stressedForm = primary.stressedForm,
                    entries = rows
                )
            }
        }
        null
    }

    private fun queryEnglish(database: SQLiteDatabase, wordKey: String): List<DefinitionEntry> {
        val list = mutableListOf<DefinitionEntry>()
        database.rawQuery(
            "SELECT pos, definition, example, synonyms FROM en_defs WHERE word = ? LIMIT 4",
            arrayOf(wordKey)
        ).use { c ->
            while (c.moveToNext()) {
                val pos = c.getString(0).orEmpty()
                val def = c.getString(1).orEmpty()
                val ex = c.getString(2).orEmpty()
                val syns = c.getString(3).orEmpty()
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                if (def.isNotBlank()) {
                    list.add(
                        DefinitionEntry(
                            language = "en",
                            lemma = wordKey,
                            stressedForm = "",
                            pos = pos,
                            definition = def,
                            example = ex,
                            synonyms = syns
                        )
                    )
                }
            }
        }
        return list
    }

    private fun queryRussian(database: SQLiteDatabase, wordNorm: String): List<DefinitionEntry> {
        val list = mutableListOf<DefinitionEntry>()
        database.rawQuery(
            "SELECT display, stressed, pos, definition, example, synonyms FROM ru_defs WHERE word_norm = ? LIMIT 4",
            arrayOf(wordNorm)
        ).use { c ->
            while (c.moveToNext()) {
                val disp = c.getString(0).orEmpty().ifBlank { wordNorm }
                val stressed = c.getString(1).orEmpty().ifBlank { disp }
                val pos = c.getString(2).orEmpty()
                val def = c.getString(3).orEmpty()
                val ex = c.getString(4).orEmpty()
                val syns = c.getString(5).orEmpty()
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                if (def.isNotBlank()) {
                    list.add(
                        DefinitionEntry(
                            language = "ru",
                            lemma = disp,
                            stressedForm = stressed,
                            pos = pos,
                            definition = def,
                            example = ex,
                            synonyms = syns
                        )
                    )
                }
            }
        }
        return list
    }
}
