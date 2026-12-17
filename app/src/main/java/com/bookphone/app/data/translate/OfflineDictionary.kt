package com.bookphone.app.data.translate

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.GZIPInputStream

data class DictEntry(
    val word: String,
    val display: String,
    val ipa: String,
    val pos: String,
    val translations: String
)

data class DictionaryMatch(
    val matchedLemma: String,
    val entries: List<DictEntry>
)

class OfflineDictionary(private val context: Context) {

    companion object {
        private const val ASSET_NAME = "en_ru_dict.bin"
        private const val DB_FILE_NAME = "en_ru_dict_v1.db"

        fun normalizePosTag(raw: String): String {
            return when (raw.trim().lowercase(Locale.ROOT)) {
                "сущ.", "сущ", "noun", "n", "n." -> "noun"
                "гл.", "гл", "verb", "v", "v." -> "verb"
                "прил.", "прил", "adjective", "adj", "adj." -> "adj."
                "нареч.", "нареч", "adverb", "adv", "adv." -> "adv."
                "предл.", "предл", "preposition", "prep", "prep." -> "prep."
                "союз", "conjunction", "conj", "conj." -> "conj."
                "мест.", "мест", "pronoun", "pron", "pron." -> "pron."
                "межд.", "межд", "interjection", "interj", "interj." -> "interj."
                "числ.", "числ", "numeral", "num", "num." -> "num."
                "арт.", "article" -> "art."
                "част.", "particle" -> "part."
                "фраза", "phrase", "idiom" -> "phrase"
                else -> raw.trim()
            }
        }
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
                if (!dbFile.exists() || dbFile.length() < 100_000L) {
                    val tmpFile = File(context.filesDir, "$DB_FILE_NAME.tmp")
                    try {
                        context.assets.open(ASSET_NAME).use { raw ->
                            val buffered = java.io.BufferedInputStream(raw, 32 * 1024)
                            buffered.mark(4)
                            val b0 = buffered.read()
                            val b1 = buffered.read()
                            buffered.reset()
                            val input = if (b0 == 0x1F && b1 == 0x8B) {
                                GZIPInputStream(buffered, 32 * 1024)
                            } else {
                                buffered
                            }
                            input.use { src ->
                                FileOutputStream(tmpFile).use { out ->
                                    src.copyTo(out, 32 * 1024)
                                }
                            }
                        }
                        if (dbFile.exists()) dbFile.delete()
                        tmpFile.renameTo(dbFile)
                    } catch (_: Throwable) {
                        tmpFile.delete()
                    }
                }
                if (dbFile.exists() && dbFile.length() > 10_000L) {
                    db = SQLiteDatabase.openDatabase(
                        dbFile.absolutePath,
                        null,
                        SQLiteDatabase.OPEN_READONLY
                    )
                }
            }
        }
    }

    suspend fun lookupWord(rawWord: String): DictionaryMatch? = withContext(Dispatchers.IO) {
        ensureInitialized()
        val database = db ?: return@withContext null
        val candidates = EnglishLemmatizer.candidates(rawWord)
        for (cand in candidates) {
            val rows = queryExact(database, cand)
            if (rows.isNotEmpty()) {
                return@withContext DictionaryMatch(matchedLemma = cand, entries = rows)
            }
        }
        null
    }

    suspend fun lookupExactPhrase(phrase: String): DictionaryMatch? = withContext(Dispatchers.IO) {
        ensureInitialized()
        val database = db ?: return@withContext null
        val words = phrase.trim().split(Regex("\\s+")).map { EnglishLemmatizer.cleanWord(it) }.filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > 4) return@withContext null

        val direct = words.joinToString(" ")
        queryExact(database, direct).takeIf { it.isNotEmpty() }?.let {
            return@withContext DictionaryMatch(direct, it)
        }

        // Try lemmatizing the first word (common for phrasal verbs: "gave up" -> "give up")
        if (words.size >= 2) {
            val tail = words.drop(1).joinToString(" ")
            for (headCand in EnglishLemmatizer.candidates(words.first())) {
                val joined = "$headCand $tail"
                if (joined == direct) continue
                val rows = queryExact(database, joined)
                if (rows.isNotEmpty()) {
                    return@withContext DictionaryMatch(joined, rows)
                }
            }
        }
        null
    }

    suspend fun lookupContextPhrasal(sentenceWords: List<String>, tappedIndex: Int): DictionaryMatch? =
        withContext(Dispatchers.IO) {
            ensureInitialized()
            val database = db ?: return@withContext null
            if (tappedIndex !in sentenceWords.indices) return@withContext null

            val cleanTokens = sentenceWords.map { EnglishLemmatizer.cleanWord(it) }
            val current = cleanTokens[tappedIndex]
            if (current.isEmpty()) return@withContext null

            val candidatesToCheck = LinkedHashSet<String>()

            // Forward 3-word and 2-word phrases starting at tapped word (with lemmatized verb head)
            val headLemmas = EnglishLemmatizer.candidates(current).take(4)
            if (tappedIndex + 2 < cleanTokens.size) {
                val w1 = cleanTokens[tappedIndex + 1]
                val w2 = cleanTokens[tappedIndex + 2]
                if (w1.isNotEmpty() && w2.isNotEmpty()) {
                    for (h in headLemmas) candidatesToCheck.add("$h $w1 $w2")
                }
            }
            if (tappedIndex + 1 < cleanTokens.size) {
                val w1 = cleanTokens[tappedIndex + 1]
                if (w1.isNotEmpty()) {
                    for (h in headLemmas) candidatesToCheck.add("$h $w1")
                }
            }
            // Backward 2-word phrase (e.g., user tapped "up" in "gave up")
            if (tappedIndex - 1 >= 0) {
                val prev = cleanTokens[tappedIndex - 1]
                if (prev.isNotEmpty()) {
                    for (p in EnglishLemmatizer.candidates(prev).take(3)) {
                        candidatesToCheck.add("$p $current")
                    }
                }
            }

            for (phrase in candidatesToCheck) {
                val rows = queryExact(database, phrase)
                if (rows.isNotEmpty()) {
                    return@withContext DictionaryMatch(phrase, rows)
                }
            }
            null
        }

    private fun queryExact(database: SQLiteDatabase, wordLower: String): List<DictEntry> {
        val out = mutableListOf<DictEntry>()
        try {
            database.rawQuery(
                "SELECT word, display, ipa, pos, translations FROM entries WHERE word = ? LIMIT 4",
                arrayOf(wordLower.lowercase(Locale.ROOT))
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    out.add(
                        DictEntry(
                            word = cursor.getString(0),
                            display = cursor.getString(1),
                            ipa = cursor.getString(2),
                            pos = normalizePosTag(cursor.getString(3)),
                            translations = cursor.getString(4)
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }
}
