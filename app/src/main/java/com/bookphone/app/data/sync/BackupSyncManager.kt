package com.bookphone.app.data.sync

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.bookphone.app.data.db.BookCollectionEntity
import com.bookphone.app.data.db.BookCollectionItemEntity
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookPhoneDatabase
import com.bookphone.app.data.db.BookmarkEntity
import com.bookphone.app.data.db.CharacterVoiceCastEntity
import com.bookphone.app.data.db.CompanionChatMessageEntity
import com.bookphone.app.data.db.ContextMeaningEntity
import com.bookphone.app.data.db.ExternalBookRatingEntity
import com.bookphone.app.data.db.GrammarAnalysisEntity
import com.bookphone.app.data.db.LibraryTasteProfileEntity
import com.bookphone.app.data.db.ParagraphEditEntity
import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.db.ReaderTheoryEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.db.SentenceTranslationEntity
import com.bookphone.app.data.db.VocabCardEntity
import com.bookphone.app.data.db.WordLookupEntity
import com.bookphone.app.data.prefs.ReaderPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupMergeSummary(
    val booksMatched: Int,
    val booksUpdated: Int,
    val vocabMerged: Int,
    val lookupsMerged: Int,
    val bookmarksMerged: Int,
    val editsMerged: Int,
    val theoriesMerged: Int,
    val chatMerged: Int,
    val voiceCastMerged: Int,
    val highlightsMerged: Int = 0
) {
    fun toStatusLine(): String {
        return "Merged: $booksUpdated/$booksMatched books, $highlightsMerged quotes, $vocabMerged cards, $bookmarksMerged bookmarks"
    }
}

/**
 * Portable 1-Tap Backup & Conflict-Free Syncthing Merge Sync engine.
 * Exports a compact ZIP containing `bookphone_backup.json` (NEVER exporting API keys!),
 * matches books across devices by content fingerprint + normalized title/author,
 * and performs newest-timestamp conflict-free merges for multi-device Sync.
 */
class BackupSyncManager(
    private val context: Context,
    private val database: BookPhoneDatabase,
    private val preferences: ReaderPreferences
) {
    companion object {
        const val BACKUP_JSON_ENTRY = "bookphone_backup.json"
        const val SYNC_FOLDER_FILE_NAME = "bookphone-sync.zip"
        const val SCHEMA_VERSION = 1

        fun portableBookKey(book: BookEntity): String {
            if (book.bookFingerprint.isNotBlank()) return "fp:${book.bookFingerprint}"
            val t = book.title.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
            val a = book.authorNormalized.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
            return "ta:$t|$a"
        }

        fun fallbackTitleAuthorKey(title: String, author: String): String {
            val t = title.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
            val a = author.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
            return "ta:$t|$a"
        }

        fun shouldIncomingProgressWin(
            localLastReadAt: Long,
            localProgress: Float,
            localStatus: String,
            incomingLastReadAt: Long,
            incomingProgress: Float,
            incomingStatus: String
        ): Boolean {
            if (incomingLastReadAt > localLastReadAt) return true
            if (incomingLastReadAt < localLastReadAt) return false
            if (incomingStatus == ReadingStatus.FINISHED && localStatus != ReadingStatus.FINISHED) return true
            return incomingProgress > localProgress + 0.002f
        }
    }

    suspend fun exportBackupToUri(destUri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val json = buildBackupJsonString()
            context.contentResolver.openOutputStream(destUri, "wt")?.use { out ->
                writeJsonAsZip(json, out)
            } ?: error("Cannot open output destination")
            val bookCount = database.bookDao().getAllBooksSync().size
            val cardCount = database.vocabDao().getAllCardsSync().size
            "Backup saved ($bookCount books, $cardCount cards)"
        }
    }

    suspend fun restoreAndMergeFromUri(sourceUri: Uri): Result<BackupMergeSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val jsonStr = context.contentResolver.openInputStream(sourceUri)?.use { ins ->
                readJsonFromZipOrPlain(ins)
            } ?: error("Cannot read backup file")
            mergeBackupJsonString(jsonStr)
        }
    }

    /**
     * Two-way Syncthing / local folder merge:
     * 1. If `bookphone-sync.zip` already exists in the chosen folder, merge its newer data into local DB first.
     * 2. Write the freshly merged unified state back to `bookphone-sync.zip` so other devices receive updates!
     */
    suspend fun syncWithFolderUri(folderTreeUri: Uri): Result<BackupMergeSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = DocumentFile.fromTreeUri(context, folderTreeUri)
                ?: error("Sync folder is no longer accessible. Please select it again.")
            if (!dir.canWrite()) {
                error("No write permission for selected sync folder.")
            }

            var mergeSummary = BackupMergeSummary(0, 0, 0, 0, 0, 0, 0, 0, 0)
            val existingFile = dir.findFile(SYNC_FOLDER_FILE_NAME)
            if (existingFile != null && existingFile.length() > 0L) {
                context.contentResolver.openInputStream(existingFile.uri)?.use { ins ->
                    val remoteJson = readJsonFromZipOrPlain(ins)
                    if (remoteJson.isNotBlank()) {
                        mergeSummary = mergeBackupJsonString(remoteJson)
                    }
                }
            }

            // Write updated unified state back to folder
            val targetDoc = existingFile ?: dir.createFile("application/zip", SYNC_FOLDER_FILE_NAME)
                ?: error("Could not create $SYNC_FOLDER_FILE_NAME in sync folder")
            val mergedJson = buildBackupJsonString()
            context.contentResolver.openOutputStream(targetDoc.uri, "wt")?.use { out ->
                writeJsonAsZip(mergedJson, out)
            } ?: error("Could not write to $SYNC_FOLDER_FILE_NAME")

            preferences.update { it.copy(lastSyncAt = System.currentTimeMillis()) }
            mergeSummary
        }
    }

    suspend fun buildBackupJsonString(): String = withContext(Dispatchers.IO) {
        val books = database.bookDao().getAllBooksSync()
        val bookKeyById = books.associate { it.id to portableBookKey(it) }
        val vocab = database.vocabDao().getAllCardsSync()
        val lookups = database.englishLearningDao().getAllWordLookupsSync()
        val contextMeanings = database.englishLearningDao().getAllContextMeaningsSync()
        val sentenceTranslations = database.englishLearningDao().getAllSentenceTranslationsSync()
        val grammarAnalyses = database.englishLearningDao().getAllGrammarAnalysesSync()
        val bookmarks = database.bookmarkDao().getAllBookmarksSync()
        val edits = database.companionDao().getAllParagraphEditsSync()
        val theories = database.companionDao().getAllTheoriesSync()
        val chats = database.companionDao().getAllChatMessagesSync()
        val voiceCasts = database.companionDao().getAllVoiceCastSync()
        val highlights = database.quoteHighlightDao().getAllHighlightsSync()
        val collections = database.collectionDao().getAllCollectionsSync()
        val collectionItems = database.collectionDao().getAllItemsSync().groupBy { it.collectionId }
        val tasteProfile = database.collectionDao().getTasteProfileSync()
        val externalRatings = database.externalRatingDao().getAllSync()
        val prefs = preferences.settings.value

        val root = JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("app", "BookPhone")
            put("preferences", JSONObject().apply {
                put("estimatedVocabSize", prefs.estimatedVocabSize)
                put("fontSizeSp", prefs.fontSizeSp.toDouble())
                put("lineHeightMultiplier", prefs.lineHeightMultiplier.toDouble())
                put("scrollMode", prefs.scrollMode)
                put("multiVoiceCasting", prefs.multiVoiceCasting)
                put("bilingualPeekMode", prefs.bilingualPeekMode)
            })
            put("books", JSONArray().apply {
                for (b in books) {
                    if (b.progressPercent <= 0f &&
                        b.readingStatus == ReadingStatus.UNREAD &&
                        b.lastReadAt == 0L &&
                        b.userRating == 0 &&
                        b.userReviewNote.isBlank()
                    ) continue
                    put(JSONObject().apply {
                        put("key", portableBookKey(b))
                        put("fp", b.bookFingerprint)
                        put("title", b.title)
                        put("author", b.authorNormalized)
                        put("readingStatus", b.readingStatus)
                        put("progressPercent", b.progressPercent.toDouble())
                        put("currentChapterIndex", b.currentChapterIndex)
                        put("currentPageIndex", b.currentPageIndex)
                        put("currentCharOffset", b.currentCharOffset)
                        put("totalChapters", b.totalChapters)
                        put("totalPages", b.totalPages)
                        put("lastReadAt", b.lastReadAt)
                        put("userRating", b.userRating)
                        put("userReviewNote", b.userReviewNote)
                        put("ratedAt", b.ratedAt)
                    })
                }
            })
            put("vocabCards", JSONArray().apply {
                for (c in vocab) {
                    put(JSONObject().apply {
                        put("word", c.word)
                        put("displayWord", c.displayWord)
                        put("lemma", c.lemma)
                        put("ipa", c.ipa)
                        put("partOfSpeech", c.partOfSpeech)
                        put("translation", c.translation)
                        put("contextualTranslation", c.contextualTranslation)
                        put("contextualNuance", c.contextualNuance)
                        put("contextSentence", c.contextSentence)
                        put("sentenceTranslation", c.sentenceTranslation)
                        put("bookKey", c.bookId?.let { bookKeyById[it] } ?: "")
                        put("bookTitle", c.bookTitle)
                        put("createdAt", c.createdAt)
                        put("repetitions", c.repetitions)
                        put("intervalDays", c.intervalDays)
                        put("easeFactor", c.easeFactor.toDouble())
                        put("nextReviewAt", c.nextReviewAt)
                        put("lastReviewedAt", c.lastReviewedAt)
                        put("lapses", c.lapses)
                    })
                }
            })
            put("wordLookups", JSONArray().apply {
                for (l in lookups) {
                    put(JSONObject().apply {
                        put("lemma", l.lemma)
                        put("displayWord", l.displayWord)
                        put("lookupCount", l.lookupCount)
                        put("lastSeenAt", l.lastSeenAt)
                    })
                }
            })
            put("bookmarks", JSONArray().apply {
                for (bm in bookmarks) {
                    val key = bookKeyById[bm.bookId] ?: continue
                    put(JSONObject().apply {
                        put("bookKey", key)
                        put("chapterIndex", bm.chapterIndex)
                        put("charOffset", bm.charOffset)
                        put("pageIndex", bm.pageIndex)
                        put("excerpt", bm.excerpt)
                        put("note", bm.note)
                        put("createdAt", bm.createdAt)
                    })
                }
            })
            put("paragraphEdits", JSONArray().apply {
                for (e in edits) {
                    val key = bookKeyById[e.bookId] ?: continue
                    put(JSONObject().apply {
                        put("bookKey", key)
                        put("chapterIndex", e.chapterIndex)
                        put("blockIndex", e.blockIndex)
                        put("originalText", e.originalText)
                        put("editedText", e.editedText)
                        put("sourceText", e.sourceText ?: "")
                        put("editKind", e.editKind)
                        put("updatedAt", e.updatedAt)
                    })
                }
            })
            put("theories", JSONArray().apply {
                for (t in theories) {
                    val key = bookKeyById[t.bookId] ?: continue
                    put(JSONObject().apply {
                        put("bookKey", key)
                        put("chapterIndex", t.chapterIndex)
                        put("theoryText", t.theoryText)
                        put("aiReply", t.aiReply)
                        put("resolvedChapter", t.resolvedChapter ?: -1)
                        put("payoffNote", t.payoffNote)
                        put("createdAt", t.createdAt)
                    })
                }
            })
            put("chatMessages", JSONArray().apply {
                for (m in chats) {
                    val key = bookKeyById[m.bookId] ?: continue
                    put(JSONObject().apply {
                        put("bookKey", key)
                        put("chapterIndex", m.chapterIndex)
                        put("role", m.role)
                        put("messageText", m.messageText)
                        put("createdAt", m.createdAt)
                    })
                }
            })
            put("voiceCast", JSONArray().apply {
                for (v in voiceCasts) {
                    val key = bookKeyById[v.bookId] ?: continue
                    put(JSONObject().apply {
                        put("bookKey", key)
                        put("speakerKey", v.speakerKey)
                        put("displayName", v.displayName)
                        put("voiceSid", v.voiceSid)
                        put("isManual", v.isManual)
                        put("updatedAt", v.updatedAt)
                    })
                }
            })
            put("quoteHighlights", JSONArray().apply {
                for (h in highlights) {
                    val key = bookKeyById[h.bookId] ?: fallbackTitleAuthorKey(h.bookTitle, h.bookAuthor)
                    put(JSONObject().apply {
                        put("bookKey", key)
                        put("bookTitle", h.bookTitle)
                        put("bookAuthor", h.bookAuthor)
                        put("chapterIndex", h.chapterIndex)
                        put("chapterTitle", h.chapterTitle)
                        put("blockIndex", h.blockIndex)
                        put("charOffset", h.charOffset)
                        put("quoteText", h.quoteText)
                        put("noteText", h.noteText)
                        put("colorKey", h.colorKey)
                        put("tags", h.tags)
                        put("createdAt", h.createdAt)
                        put("updatedAt", h.updatedAt)
                    })
                }
            })
            put("contextMeanings", JSONArray().apply {
                for (cm in contextMeanings) {
                    put(JSONObject().apply {
                        put("cacheKey", cm.cacheKey)
                        put("word", cm.word)
                        put("sentence", cm.sentence)
                        put("contextualTranslation", cm.contextualTranslation)
                        put("nuanceExplanation", cm.nuanceExplanation)
                        put("modelId", cm.modelId)
                        put("createdAt", cm.createdAt)
                    })
                }
            })
            put("sentenceTranslations", JSONArray().apply {
                for (st in sentenceTranslations) {
                    put(JSONObject().apply {
                        put("sentenceHash", st.sentenceHash)
                        put("sentence", st.sentence)
                        put("translation", st.translation)
                        put("source", st.source)
                        put("createdAt", st.createdAt)
                    })
                }
            })
            put("grammarAnalyses", JSONArray().apply {
                for (ga in grammarAnalyses) {
                    put(JSONObject().apply {
                        put("sentenceHash", ga.sentenceHash)
                        put("sentence", ga.sentence)
                        put("bookKey", ga.bookId?.let { bookKeyById[it] } ?: "")
                        put("bookTitle", ga.bookTitle)
                        put("naturalTranslation", ga.naturalTranslation)
                        put("literalMeaning", ga.literalMeaning)
                        put("tenseName", ga.tenseName)
                        put("tenseExplanation", ga.tenseExplanation)
                        put("clausesJson", ga.clausesJson)
                        put("trickyPartsJson", ga.trickyPartsJson)
                        put("modelId", ga.modelId)
                        put("createdAt", ga.createdAt)
                    })
                }
            })
            put("collections", JSONArray().apply {
                for (col in collections) {
                    val colItems = collectionItems[col.id].orEmpty()
                    put(JSONObject().apply {
                        put("title", col.title)
                        put("description", col.description)
                        put("accentColorKey", col.accentColorKey)
                        put("isOrderedRoadmap", col.isOrderedRoadmap)
                        put("isAiGenerated", col.isAiGenerated)
                        put("sourcePrompt", col.sourcePrompt)
                        put("createdAt", col.createdAt)
                        put("updatedAt", col.updatedAt)
                        put("items", JSONArray().apply {
                            for (it in colItems) {
                                put(JSONObject().apply {
                                    put("bookKey", it.bookId?.let { bid -> bookKeyById[bid] } ?: "")
                                    put("orderIndex", it.orderIndex)
                                    put("stepTag", it.stepTag)
                                    put("rationale", it.rationale)
                                    put("missingTitle", it.missingTitle)
                                    put("missingAuthor", it.missingAuthor)
                                    put("addedAt", it.addedAt)
                                })
                            }
                        })
                    })
                }
            })
            if (tasteProfile != null && tasteProfile.archetype.isNotBlank()) {
                put("tasteProfile", JSONObject().apply {
                    put("archetype", tasteProfile.archetype)
                    put("summaryRu", tasteProfile.summaryRu)
                    put("summaryEn", tasteProfile.summaryEn)
                    put("favoriteThemesJson", tasteProfile.favoriteThemesJson)
                    put("blindSpotsJson", tasteProfile.blindSpotsJson)
                    put("bookCountSnapshot", tasteProfile.bookCountSnapshot)
                    put("modelId", tasteProfile.modelId)
                    put("updatedAt", tasteProfile.updatedAt)
                })
            }
            put("externalBookRatings", JSONArray().apply {
                for (r in externalRatings) {
                    put(JSONObject().apply {
                        put("normalizedKey", r.normalizedKey)
                        put("title", r.title)
                        put("author", r.author)
                        if (r.year != null) put("year", r.year)
                        put("genres", r.genres)
                        put("language", r.language)
                        put("coverUrl", r.coverUrl)
                        put("source", r.source)
                        put("rating", r.rating)
                        put("reviewNote", r.reviewNote)
                        put("createdAt", r.createdAt)
                        put("updatedAt", r.updatedAt)
                    })
                }
            })
        }
        root.toString(2)
    }

    suspend fun mergeBackupJsonString(jsonStr: String): BackupMergeSummary = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonStr)
        val localBooks = database.bookDao().getAllBooksSync()
        val byKey = HashMap<String, BookEntity>(localBooks.size * 2)
        for (b in localBooks) {
            byKey[portableBookKey(b)] = b
            byKey.putIfAbsent(fallbackTitleAuthorKey(b.title, b.authorNormalized), b)
        }

        // 1. Merge Books reading progress & notes
        var booksMatched = 0
        var booksUpdated = 0
        val booksArr = root.optJSONArray("books") ?: JSONArray()
        for (i in 0 until booksArr.length()) {
            val obj = booksArr.optJSONObject(i) ?: continue
            val key = obj.optString("key")
            val fbKey = fallbackTitleAuthorKey(obj.optString("title"), obj.optString("author"))
            val local = byKey[key] ?: byKey[fbKey] ?: continue
            booksMatched++

            val inLastRead = obj.optLong("lastReadAt", 0L)
            val inProgress = obj.optDouble("progressPercent", 0.0).toFloat()
            val inStatus = obj.optString("readingStatus", ReadingStatus.UNREAD)
            val inRating = obj.optInt("userRating", 0).coerceIn(0, 5)
            val inReviewNote = obj.optString("userReviewNote", "")
            val inRatedAt = obj.optLong("ratedAt", 0L)

            val progressWins = shouldIncomingProgressWin(
                local.lastReadAt, local.progressPercent, local.readingStatus,
                inLastRead, inProgress, inStatus
            )
            val ratingWins = (inRatedAt > local.ratedAt) ||
                (local.ratedAt == 0L && local.userRating == 0 && inRating > 0)
            val updated = local.copy(
                readingStatus = if (progressWins) inStatus else local.readingStatus,
                progressPercent = if (progressWins) inProgress else local.progressPercent,
                currentChapterIndex = if (progressWins) obj.optInt("currentChapterIndex", local.currentChapterIndex) else local.currentChapterIndex,
                currentPageIndex = if (progressWins) obj.optInt("currentPageIndex", local.currentPageIndex) else local.currentPageIndex,
                currentCharOffset = if (progressWins) obj.optInt("currentCharOffset", local.currentCharOffset) else local.currentCharOffset,
                lastReadAt = maxOf(local.lastReadAt, inLastRead),
                userRating = if (ratingWins) inRating else local.userRating,
                userReviewNote = if (ratingWins) inReviewNote else local.userReviewNote,
                ratedAt = if (ratingWins) maxOf(inRatedAt, local.ratedAt) else local.ratedAt
            )
            if (updated != local) {
                database.bookDao().updateBook(updated)
                booksUpdated++
            }
        }

        // 2. Merge Vocabulary Flashcards (keep stronger SRS state / newer review)
        var vocabMerged = 0
        val vocabArr = root.optJSONArray("vocabCards") ?: JSONArray()
        for (i in 0 until vocabArr.length()) {
            val obj = vocabArr.optJSONObject(i) ?: continue
            val word = obj.optString("word").trim().lowercase(Locale.ROOT)
            if (word.isBlank()) continue
            val existing = database.vocabDao().findByWord(word)
            val inReps = obj.optInt("repetitions", 0)
            val inLastRev = obj.optLong("lastReviewedAt", 0L)
            val matchedBookId = byKey[obj.optString("bookKey")]?.id

            val inCtxTr = obj.optString("contextualTranslation").trim()
            val inCtxNuance = obj.optString("contextualNuance").trim()
            val inSentTr = obj.optString("sentenceTranslation").trim()
            val enrichesContext = existing != null && (
                (inCtxTr.isNotBlank() && existing.contextualTranslation.isBlank()) ||
                    (inCtxNuance.isNotBlank() && existing.contextualNuance.isBlank()) ||
                    (inSentTr.isNotBlank() && existing.sentenceTranslation.isBlank())
                )

            if (existing == null || inLastRev > existing.lastReviewedAt || inReps > existing.repetitions || enrichesContext) {
                database.vocabDao().upsert(
                    VocabCardEntity(
                        id = existing?.id ?: 0L,
                        word = word,
                        displayWord = obj.optString("displayWord", word),
                        lemma = obj.optString("lemma", word),
                        ipa = obj.optString("ipa"),
                        partOfSpeech = obj.optString("partOfSpeech"),
                        translation = obj.optString("translation").ifBlank { existing?.translation.orEmpty() },
                        contextualTranslation = inCtxTr.ifBlank { existing?.contextualTranslation.orEmpty() },
                        contextualNuance = inCtxNuance.ifBlank { existing?.contextualNuance.orEmpty() },
                        contextSentence = obj.optString("contextSentence").ifBlank { existing?.contextSentence.orEmpty() },
                        sentenceTranslation = inSentTr.ifBlank { existing?.sentenceTranslation.orEmpty() },
                        bookId = existing?.bookId ?: matchedBookId,
                        bookTitle = obj.optString("bookTitle").ifBlank { existing?.bookTitle.orEmpty() },
                        createdAt = existing?.createdAt ?: obj.optLong("createdAt", System.currentTimeMillis()),
                        repetitions = maxOf(existing?.repetitions ?: 0, inReps),
                        intervalDays = if (inLastRev >= (existing?.lastReviewedAt ?: 0L)) obj.optInt("intervalDays", 0) else existing!!.intervalDays,
                        easeFactor = obj.optDouble("easeFactor", 2.5).toFloat(),
                        nextReviewAt = if (inLastRev >= (existing?.lastReviewedAt ?: 0L)) obj.optLong("nextReviewAt", System.currentTimeMillis()) else existing!!.nextReviewAt,
                        lastReviewedAt = maxOf(existing?.lastReviewedAt ?: 0L, inLastRev),
                        lapses = maxOf(existing?.lapses ?: 0, obj.optInt("lapses", 0))
                    )
                )
                vocabMerged++
            }
        }

        // 3. Merge Word Lookups
        var lookupsMerged = 0
        val lookupArr = root.optJSONArray("wordLookups") ?: JSONArray()
        for (i in 0 until lookupArr.length()) {
            val obj = lookupArr.optJSONObject(i) ?: continue
            val lemma = obj.optString("lemma").trim().lowercase(Locale.ROOT)
            if (lemma.isBlank()) continue
            val existing = database.englishLearningDao().getWordLookup(lemma)
            val inCnt = obj.optInt("lookupCount", 1)
            val inSeen = obj.optLong("lastSeenAt", System.currentTimeMillis())
            if (existing == null || inCnt > existing.lookupCount || inSeen > existing.lastSeenAt) {
                database.englishLearningDao().upsertWordLookup(
                    WordLookupEntity(
                        lemma = lemma,
                        displayWord = obj.optString("displayWord", lemma),
                        lookupCount = maxOf(existing?.lookupCount ?: 0, inCnt),
                        lastSeenAt = maxOf(existing?.lastSeenAt ?: 0L, inSeen)
                    )
                )
                lookupsMerged++
            }
        }

        // 4. Merge Bookmarks (deduplicated by bookId + chapter + charOffset)
        var bookmarksMerged = 0
        val existingBookmarks = database.bookmarkDao().getAllBookmarksSync()
            .mapTo(HashSet()) { "${it.bookId}:${it.chapterIndex}:${it.charOffset}:${it.pageIndex}" }
        val bmArr = root.optJSONArray("bookmarks") ?: JSONArray()
        for (i in 0 until bmArr.length()) {
            val obj = bmArr.optJSONObject(i) ?: continue
            val local = byKey[obj.optString("bookKey")] ?: continue
            val ch = obj.optInt("chapterIndex", 0)
            val off = obj.optInt("charOffset", 0)
            val pg = obj.optInt("pageIndex", 0)
            val sig = "${local.id}:$ch:$off:$pg"
            if (existingBookmarks.add(sig)) {
                database.bookmarkDao().insert(
                    BookmarkEntity(
                        bookId = local.id,
                        chapterIndex = ch,
                        charOffset = off,
                        pageIndex = pg,
                        excerpt = obj.optString("excerpt"),
                        note = obj.optString("note"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
                bookmarksMerged++
            }
        }

        // 5. Merge Paragraph Edits (newest updatedAt wins)
        var editsMerged = 0
        val existingEdits = database.companionDao().getAllParagraphEditsSync()
            .associateBy { Triple(it.bookId, it.chapterIndex, it.blockIndex) }
        val editsArr = root.optJSONArray("paragraphEdits") ?: JSONArray()
        for (i in 0 until editsArr.length()) {
            val obj = editsArr.optJSONObject(i) ?: continue
            val local = byKey[obj.optString("bookKey")] ?: continue
            val ch = obj.optInt("chapterIndex", 0)
            val blk = obj.optInt("blockIndex", 0)
            val inUpd = obj.optLong("updatedAt", System.currentTimeMillis())
            val prev = existingEdits[Triple(local.id, ch, blk)]
            if (prev == null || inUpd > prev.updatedAt) {
                database.companionDao().upsertParagraphEdit(
                    ParagraphEditEntity(
                        bookId = local.id,
                        chapterIndex = ch,
                        blockIndex = blk,
                        originalText = obj.optString("originalText"),
                        editedText = obj.optString("editedText"),
                        sourceText = obj.optString("sourceText").takeIf { it.isNotBlank() },
                        editKind = obj.optString("editKind", "MANUAL"),
                        updatedAt = inUpd
                    )
                )
                editsMerged++
            }
        }

        // 6. Merge Reader Theories
        var theoriesMerged = 0
        val existingTheories = database.companionDao().getAllTheoriesSync()
            .mapTo(HashSet()) { "${it.bookId}:${it.chapterIndex}:${it.theoryText.trim()}" }
        val theoriesArr = root.optJSONArray("theories") ?: JSONArray()
        for (i in 0 until theoriesArr.length()) {
            val obj = theoriesArr.optJSONObject(i) ?: continue
            val local = byKey[obj.optString("bookKey")] ?: continue
            val ch = obj.optInt("chapterIndex", 0)
            val txt = obj.optString("theoryText").trim()
            if (txt.isNotBlank() && existingTheories.add("${local.id}:$ch:$txt")) {
                val resCh = obj.optInt("resolvedChapter", -1).takeIf { it >= 0 }
                database.companionDao().upsertTheory(
                    ReaderTheoryEntity(
                        bookId = local.id,
                        chapterIndex = ch,
                        theoryText = txt,
                        aiReply = obj.optString("aiReply"),
                        resolvedChapter = resCh,
                        payoffNote = obj.optString("payoffNote"),
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
                theoriesMerged++
            }
        }

        // 7. Merge Companion Chat Messages
        var chatMerged = 0
        val existingChats = database.companionDao().getAllChatMessagesSync()
            .mapTo(HashSet()) { "${it.bookId}:${it.role}:${it.createdAt}:${it.messageText.take(40)}" }
        val chatArr = root.optJSONArray("chatMessages") ?: JSONArray()
        for (i in 0 until chatArr.length()) {
            val obj = chatArr.optJSONObject(i) ?: continue
            val local = byKey[obj.optString("bookKey")] ?: continue
            val role = obj.optString("role", "USER")
            val msg = obj.optString("messageText")
            val ts = obj.optLong("createdAt", System.currentTimeMillis())
            if (msg.isNotBlank() && existingChats.add("${local.id}:$role:$ts:${msg.take(40)}")) {
                database.companionDao().insertChatMessage(
                    CompanionChatMessageEntity(
                        bookId = local.id,
                        chapterIndex = obj.optInt("chapterIndex", 0),
                        role = role,
                        messageText = msg,
                        createdAt = ts
                    )
                )
                chatMerged++
            }
        }

        // 8. Merge Multi-Voice Character Casts
        var voiceMerged = 0
        val existingCasts = database.companionDao().getAllVoiceCastSync()
            .associateBy { it.bookId to it.speakerKey }
        val castArr = root.optJSONArray("voiceCast") ?: JSONArray()
        for (i in 0 until castArr.length()) {
            val obj = castArr.optJSONObject(i) ?: continue
            val local = byKey[obj.optString("bookKey")] ?: continue
            val spKey = obj.optString("speakerKey")
            val inUpd = obj.optLong("updatedAt", System.currentTimeMillis())
            val prev = existingCasts[local.id to spKey]
            if (spKey.isNotBlank() && (prev == null || inUpd > prev.updatedAt)) {
                database.companionDao().upsertVoiceCast(
                    CharacterVoiceCastEntity(
                        bookId = local.id,
                        speakerKey = spKey,
                        displayName = obj.optString("displayName", spKey),
                        voiceSid = obj.optInt("voiceSid", 1),
                        isManual = obj.optBoolean("isManual", false),
                        updatedAt = inUpd
                    )
                )
                voiceMerged++
            }
        }

        // 9. Merge Colored Quote Highlights & Margin Notes
        var highlightsMerged = 0
        val existingHighlights = database.quoteHighlightDao().getAllHighlightsSync()
            .associateBy { "${it.bookId}:${it.chapterIndex}:${it.blockIndex}:${it.quoteText.take(60)}" }
        val hlArr = root.optJSONArray("quoteHighlights") ?: JSONArray()
        for (i in 0 until hlArr.length()) {
            val obj = hlArr.optJSONObject(i) ?: continue
            val fbKey = fallbackTitleAuthorKey(obj.optString("bookTitle"), obj.optString("bookAuthor"))
            val local = byKey[obj.optString("bookKey")] ?: byKey[fbKey] ?: continue
            val quoteText = obj.optString("quoteText").trim()
            if (quoteText.isBlank()) continue
            val ch = obj.optInt("chapterIndex", 0)
            val blk = obj.optInt("blockIndex", -1)
            val inUpd = obj.optLong("updatedAt", System.currentTimeMillis())
            val sig = "${local.id}:$ch:$blk:${quoteText.take(60)}"
            val prev = existingHighlights[sig]
            if (prev == null || inUpd > prev.updatedAt) {
                database.quoteHighlightDao().upsert(
                    QuoteHighlightEntity(
                        id = prev?.id ?: 0L,
                        bookId = local.id,
                        bookTitle = local.title,
                        bookAuthor = local.authorNormalized,
                        chapterIndex = ch,
                        chapterTitle = obj.optString("chapterTitle"),
                        blockIndex = blk,
                        charOffset = obj.optInt("charOffset", 0),
                        quoteText = quoteText,
                        noteText = obj.optString("noteText"),
                        colorKey = obj.optString("colorKey", "amber"),
                        tags = obj.optString("tags"),
                        createdAt = prev?.createdAt ?: obj.optLong("createdAt", inUpd),
                        updatedAt = inUpd
                    )
                )
                highlightsMerged++
            }
        }

        // 10. Merge Cached Contextual Meanings, Sentence Translations, and Grammar Analyses
        val cmArr = root.optJSONArray("contextMeanings") ?: JSONArray()
        for (i in 0 until cmArr.length()) {
            val obj = cmArr.optJSONObject(i) ?: continue
            val key = obj.optString("cacheKey").trim()
            val tr = obj.optString("contextualTranslation").trim()
            if (key.isBlank() || tr.isBlank()) continue
            val prev = database.englishLearningDao().getContextMeaning(key)
            val ts = obj.optLong("createdAt", System.currentTimeMillis())
            if (prev == null || ts > prev.createdAt) {
                database.englishLearningDao().upsertContextMeaning(
                    ContextMeaningEntity(
                        cacheKey = key,
                        word = obj.optString("word"),
                        sentence = obj.optString("sentence"),
                        contextualTranslation = tr,
                        nuanceExplanation = obj.optString("nuanceExplanation"),
                        modelId = obj.optString("modelId"),
                        createdAt = ts
                    )
                )
            }
        }

        val stArr = root.optJSONArray("sentenceTranslations") ?: JSONArray()
        for (i in 0 until stArr.length()) {
            val obj = stArr.optJSONObject(i) ?: continue
            val hash = obj.optString("sentenceHash").trim()
            val tr = obj.optString("translation").trim()
            if (hash.isBlank() || tr.isBlank()) continue
            val prev = database.englishLearningDao().getSentenceTranslation(hash)
            val src = obj.optString("source", "MLKIT")
            val ts = obj.optLong("createdAt", System.currentTimeMillis())
            if (prev == null || (src == "AI_GRAMMAR" && prev.source != "AI_GRAMMAR") || ts > prev.createdAt) {
                database.englishLearningDao().upsertSentenceTranslation(
                    SentenceTranslationEntity(
                        sentenceHash = hash,
                        sentence = obj.optString("sentence"),
                        translation = tr,
                        source = src,
                        createdAt = ts
                    )
                )
            }
        }

        val gaArr = root.optJSONArray("grammarAnalyses") ?: JSONArray()
        for (i in 0 until gaArr.length()) {
            val obj = gaArr.optJSONObject(i) ?: continue
            val hash = obj.optString("sentenceHash").trim()
            val nat = obj.optString("naturalTranslation").trim()
            if (hash.isBlank() || nat.isBlank()) continue
            val prev = database.englishLearningDao().getGrammarAnalysis(hash)
            val ts = obj.optLong("createdAt", System.currentTimeMillis())
            if (prev == null || ts > prev.createdAt) {
                database.englishLearningDao().upsertGrammarAnalysis(
                    GrammarAnalysisEntity(
                        sentenceHash = hash,
                        sentence = obj.optString("sentence"),
                        bookId = byKey[obj.optString("bookKey")]?.id,
                        bookTitle = obj.optString("bookTitle"),
                        naturalTranslation = nat,
                        literalMeaning = obj.optString("literalMeaning"),
                        tenseName = obj.optString("tenseName"),
                        tenseExplanation = obj.optString("tenseExplanation"),
                        clausesJson = obj.optString("clausesJson", "[]"),
                        trickyPartsJson = obj.optString("trickyPartsJson", "[]"),
                        modelId = obj.optString("modelId"),
                        createdAt = ts
                    )
                )
            }
        }

        // 11. Merge Book Collections & Reading Roadmaps + Taste Profile
        val existingCols = database.collectionDao().getAllCollectionsSync()
            .associateBy { it.title.trim().lowercase(Locale.ROOT) }
        val colArr = root.optJSONArray("collections") ?: JSONArray()
        for (i in 0 until colArr.length()) {
            val obj = colArr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            if (title.isBlank()) continue
            val prev = existingCols[title.lowercase(Locale.ROOT)]
            val inUpd = obj.optLong("updatedAt", System.currentTimeMillis())
            if (prev == null) {
                val newColId = database.collectionDao().upsertCollection(
                    BookCollectionEntity(
                        title = title,
                        description = obj.optString("description"),
                        accentColorKey = obj.optString("accentColorKey", "terracotta"),
                        isOrderedRoadmap = obj.optBoolean("isOrderedRoadmap", true),
                        isAiGenerated = obj.optBoolean("isAiGenerated", false),
                        sourcePrompt = obj.optString("sourcePrompt"),
                        createdAt = obj.optLong("createdAt", inUpd),
                        updatedAt = inUpd
                    )
                )
                val itemsArr = obj.optJSONArray("items") ?: JSONArray()
                val toInsert = mutableListOf<BookCollectionItemEntity>()
                for (j in 0 until itemsArr.length()) {
                    val io = itemsArr.optJSONObject(j) ?: continue
                    val bk = io.optString("bookKey")
                    val localBookId = bk.takeIf { it.isNotBlank() }?.let { byKey[it]?.id }
                    val missTitle = io.optString("missingTitle").trim()
                    if (localBookId == null && missTitle.isBlank()) continue
                    toInsert.add(
                        BookCollectionItemEntity(
                            collectionId = newColId,
                            bookId = localBookId,
                            orderIndex = io.optInt("orderIndex", j),
                            stepTag = io.optString("stepTag"),
                            rationale = io.optString("rationale"),
                            missingTitle = if (localBookId == null) missTitle else "",
                            missingAuthor = if (localBookId == null) io.optString("missingAuthor").trim() else "",
                            addedAt = io.optLong("addedAt", inUpd)
                        )
                    )
                }
                if (toInsert.isNotEmpty()) {
                    database.collectionDao().upsertItems(toInsert)
                }
            }
        }

        root.optJSONObject("tasteProfile")?.let { tp ->
            val arch = tp.optString("archetype").trim()
            val ts = tp.optLong("updatedAt", 0L)
            val prev = database.collectionDao().getTasteProfileSync()
            if (arch.isNotBlank() && (prev == null || ts > prev.updatedAt)) {
                database.collectionDao().upsertTasteProfile(
                    LibraryTasteProfileEntity(
                        id = 1,
                        archetype = arch,
                        summaryRu = tp.optString("summaryRu"),
                        summaryEn = tp.optString("summaryEn"),
                        favoriteThemesJson = tp.optString("favoriteThemesJson", "[]"),
                        blindSpotsJson = tp.optString("blindSpotsJson", "[]"),
                        bookCountSnapshot = tp.optInt("bookCountSnapshot", 0),
                        modelId = tp.optString("modelId"),
                        updatedAt = ts
                    )
                )
            }
        }

        // 12. Merge Online / External Book Ratings (newest updatedAt wins per normalizedKey)
        val extArr = root.optJSONArray("externalBookRatings") ?: JSONArray()
        for (i in 0 until extArr.length()) {
            val obj = extArr.optJSONObject(i) ?: continue
            val normKey = obj.optString("normalizedKey").trim()
            val title = obj.optString("title").trim()
            val rating = obj.optInt("rating", 0).coerceIn(0, 5)
            if (normKey.isBlank() || title.isBlank() || rating <= 0) continue
            val inUpd = obj.optLong("updatedAt", System.currentTimeMillis())
            val prev = database.externalRatingDao().findByKey(normKey)
            if (prev == null || inUpd > prev.updatedAt) {
                database.externalRatingDao().upsert(
                    ExternalBookRatingEntity(
                        id = prev?.id ?: 0L,
                        normalizedKey = normKey,
                        title = title,
                        author = obj.optString("author").trim(),
                        year = obj.optInt("year", 0).takeIf { it in 1400..2100 },
                        genres = obj.optString("genres"),
                        language = obj.optString("language", "unknown"),
                        coverUrl = obj.optString("coverUrl"),
                        source = obj.optString("source", "Manual"),
                        rating = rating,
                        reviewNote = obj.optString("reviewNote"),
                        createdAt = prev?.createdAt ?: obj.optLong("createdAt", inUpd),
                        updatedAt = inUpd
                    )
                )
            }
        }

        // Restore non-secret preference calibrations if present
        root.optJSONObject("preferences")?.let { p ->
            val vocabSize = p.optInt("estimatedVocabSize", -1)
            if (vocabSize in 800..20000) {
                preferences.update { cur ->
                    cur.copy(estimatedVocabSize = maxOf(cur.estimatedVocabSize, vocabSize))
                }
            }
        }

        BackupMergeSummary(
            booksMatched = booksMatched,
            booksUpdated = booksUpdated,
            vocabMerged = vocabMerged,
            lookupsMerged = lookupsMerged,
            bookmarksMerged = bookmarksMerged,
            editsMerged = editsMerged,
            theoriesMerged = theoriesMerged,
            chatMerged = chatMerged,
            voiceCastMerged = voiceMerged,
            highlightsMerged = highlightsMerged
        )
    }

    private fun writeJsonAsZip(jsonStr: String, out: OutputStream) {
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
            zos.write(jsonStr.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    }

    private fun readJsonFromZipOrPlain(ins: InputStream): String {
        val raw = ins.readBytes()
        if (raw.size >= 2 && raw[0] == 0x50.toByte() && raw[1] == 0x4B.toByte()) {
            ZipInputStream(raw.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name.endsWith(".json", ignoreCase = true)) {
                        return zis.bufferedReader(Charsets.UTF_8).readText()
                    }
                    entry = zis.nextEntry
                }
            }
            error("No JSON payload found inside backup ZIP")
        }
        return raw.toString(Charsets.UTF_8)
    }
}
