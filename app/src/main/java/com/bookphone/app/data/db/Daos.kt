package com.bookphone.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {

    @Query("SELECT * FROM books ORDER BY title COLLATE NOCASE ASC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT :limit")
    fun observeRecentBooks(limit: Int = 12): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE readingStatus = :status ORDER BY lastReadAt DESC, title COLLATE NOCASE ASC")
    fun observeBooksByStatus(status: String): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE isAiTranslated = 1 ORDER BY addedAt DESC")
    fun observeAiTranslatedBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE sourceBookId = :sourceBookId ORDER BY addedAt DESC LIMIT 1")
    fun observeTranslationForBook(sourceBookId: Long): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId")
    fun observeBook(bookId: Long): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun getBookById(bookId: Long): BookEntity?

    @Query("SELECT * FROM books WHERE id IN (:ids)")
    suspend fun getBooksByIds(ids: List<Long>): List<BookEntity>

    @Query("SELECT COUNT(*) FROM books")
    fun observeTotalBookCount(): Flow<Int>

    @Query(
        """
        SELECT authorNormalized,
               MIN(authorSortKey) AS authorSortKey,
               COUNT(*) AS bookCount,
               COUNT(DISTINCT CASE WHEN seriesName IS NOT NULL AND seriesName != '' THEN seriesName END) AS seriesCount,
               SUM(CASE WHEN readingStatus = 'FINISHED' THEN 1 ELSE 0 END) AS finishedCount,
               MAX(coverPath) AS sampleCoverPath,
               MIN(coverColorSeed) AS sampleColorSeed
        FROM books
        GROUP BY authorNormalized
        ORDER BY authorSortKey COLLATE NOCASE ASC
        """
    )
    fun observeAuthors(): Flow<List<AuthorSummary>>

    @Query(
        """
        SELECT seriesName,
               MIN(authorNormalized) AS authorNormalized,
               COUNT(*) AS bookCount,
               SUM(CASE WHEN readingStatus = 'FINISHED' THEN 1 ELSE 0 END) AS finishedCount,
               MAX(coverPath) AS sampleCoverPath,
               MIN(coverColorSeed) AS sampleColorSeed
        FROM books
        WHERE seriesName IS NOT NULL AND seriesName != ''
        GROUP BY seriesName
        ORDER BY seriesName COLLATE NOCASE ASC
        """
    )
    fun observeAllSeries(): Flow<List<SeriesSummary>>

    @Query(
        """
        SELECT * FROM books
        WHERE authorNormalized = :authorName
        ORDER BY
            CASE WHEN seriesName IS NULL OR seriesName = '' THEN 1 ELSE 0 END,
            seriesName COLLATE NOCASE ASC,
            CASE WHEN seriesIndex IS NULL THEN 999999.0 ELSE seriesIndex END ASC,
            title COLLATE NOCASE ASC
        """
    )
    fun observeBooksByAuthor(authorName: String): Flow<List<BookEntity>>

    @Query(
        """
        SELECT * FROM books
        WHERE seriesName = :seriesName
        ORDER BY
            CASE WHEN seriesIndex IS NULL THEN 999999.0 ELSE seriesIndex END ASC,
            title COLLATE NOCASE ASC
        """
    )
    fun observeBooksBySeries(seriesName: String): Flow<List<BookEntity>>

    @Query(
        """
        SELECT * FROM books
        WHERE seriesName = :seriesName
        ORDER BY
            CASE WHEN seriesIndex IS NULL THEN 999999.0 ELSE seriesIndex END ASC,
            title COLLATE NOCASE ASC
        """
    )
    suspend fun getBooksBySeriesSync(seriesName: String): List<BookEntity>

    @Query(
        """
        SELECT books.* FROM books
        JOIN books_fts ON books.id = books_fts.rowid
        WHERE books_fts MATCH :ftsQuery
        ORDER BY books.lastReadAt DESC, books.title COLLATE NOCASE ASC
        LIMIT 120
        """
    )
    fun searchBooksFts(ftsQuery: String): Flow<List<BookEntity>>

    @Query(
        """
        SELECT * FROM books
        WHERE title LIKE '%' || :query || '%'
           OR authorNormalized LIKE '%' || :query || '%'
           OR seriesName LIKE '%' || :query || '%'
        ORDER BY lastReadAt DESC, title COLLATE NOCASE ASC
        LIMIT 120
        """
    )
    fun searchBooksLike(query: String): Flow<List<BookEntity>>

    @Query("SELECT id, filePath, fileSize, lastModified, manualMetadata, bookFingerprint FROM books WHERE rootId = :rootId")
    suspend fun getSignaturesForRoot(rootId: Long): List<IndexedFileSignature>

    @Query("SELECT id, filePath, fileSize, lastModified, manualMetadata, bookFingerprint FROM books")
    suspend fun getAllSignatures(): List<IndexedFileSignature>

    @Query("SELECT * FROM books")
    suspend fun getAllBooksSync(): List<BookEntity>

    @Query("SELECT * FROM books WHERE workGroupId = :groupId ORDER BY format ASC, language ASC")
    fun observeBooksInWorkGroup(groupId: String): Flow<List<BookEntity>>

    @Query(
        """
        UPDATE books
        SET filePath = :newPath,
            fileName = :newFileName,
            rootId = :newRootId,
            isContentUri = :isContentUri,
            lastModified = :lastModified
        WHERE id = :bookId
        """
    )
    suspend fun relocateBookFile(
        bookId: Long,
        newPath: String,
        newFileName: String,
        newRootId: Long,
        isContentUri: Boolean,
        lastModified: Long
    )

    @Query("UPDATE books SET workGroupId = :groupId WHERE id = :bookId")
    suspend fun updateWorkGroup(bookId: Long, groupId: String?)

    @Query("UPDATE books SET authorNormalized = :canonicalName, authorSortKey = :sortKey WHERE authorNormalized = :oldName")
    suspend fun unifyAuthorName(oldName: String, canonicalName: String, sortKey: String)

    @Query(
        """
        UPDATE books
        SET annotation = CASE WHEN :annotation != '' THEN :annotation ELSE annotation END,
            coverPath = CASE WHEN :coverPath IS NOT NULL THEN :coverPath ELSE coverPath END,
            genres = CASE WHEN :genres != '' THEN :genres ELSE genres END,
            publicationYear = CASE WHEN :year IS NOT NULL THEN :year ELSE publicationYear END,
            originalTitle = CASE WHEN :originalTitle IS NOT NULL THEN :originalTitle ELSE originalTitle END
        WHERE id = :bookId
        """
    )
    suspend fun enrichBookMetadata(
        bookId: Long,
        annotation: String,
        coverPath: String?,
        genres: String,
        year: Int?,
        originalTitle: String?
    )

    @Query("UPDATE bookmarks SET bookId = :targetBookId WHERE bookId = :sourceBookId")
    suspend fun migrateBookmarksToBook(sourceBookId: Long, targetBookId: Long)

    @Query("UPDATE vocab_cards SET bookId = :targetBookId WHERE bookId = :sourceBookId")
    suspend fun migrateVocabToBook(sourceBookId: Long, targetBookId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBooks(books: List<BookEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBook(book: BookEntity): Long

    @Update
    suspend fun updateBook(book: BookEntity)

    @Update
    suspend fun updateBooks(books: List<BookEntity>)

    @Query("DELETE FROM books WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM books WHERE rootId = :rootId")
    suspend fun deleteByRoot(rootId: Long)

    @Query(
        """
        UPDATE books
        SET progressPercent = :progress,
            currentChapterIndex = :chapterIndex,
            currentPageIndex = :pageIndex,
            currentCharOffset = :charOffset,
            totalChapters = CASE WHEN :totalChapters > 0 THEN :totalChapters ELSE totalChapters END,
            totalPages = CASE WHEN :totalPages > 0 THEN :totalPages ELSE totalPages END,
            lastReadAt = :lastReadAt,
            readingStatus = :status
        WHERE id = :bookId
        """
    )
    suspend fun updateReadingProgress(
        bookId: Long,
        progress: Float,
        chapterIndex: Int,
        pageIndex: Int,
        charOffset: Int,
        totalChapters: Int,
        totalPages: Int,
        lastReadAt: Long,
        status: String
    )

    @Query("UPDATE books SET readingStatus = :status WHERE id = :bookId")
    suspend fun updateReadingStatus(bookId: Long, status: String)

    @Query("UPDATE books SET userRating = :rating, userReviewNote = :note, ratedAt = :ratedAt WHERE id = :bookId")
    suspend fun updateBookRating(bookId: Long, rating: Int, note: String, ratedAt: Long)

    @Query(
        """
        UPDATE books
        SET title = :title,
            authorRaw = :authorNormalized,
            authorNormalized = :authorNormalized,
            authorSortKey = :authorSortKey,
            seriesName = :seriesName,
            seriesIndex = :seriesIndex,
            language = :language,
            manualMetadata = 1
        WHERE id = :bookId
        """
    )
    suspend fun updateBookMetadata(
        bookId: Long,
        title: String,
        authorNormalized: String,
        authorSortKey: String,
        seriesName: String?,
        seriesIndex: Float?,
        language: String
    )
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIndex ASC, charOffset ASC, pageIndex ASC")
    fun observeForBook(bookId: Long): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY createdAt ASC")
    suspend fun getAllBookmarksSync(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Delete
    suspend fun delete(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface VocabDao {
    @Query("SELECT * FROM vocab_cards ORDER BY createdAt DESC")
    fun observeAllCards(): Flow<List<VocabCardEntity>>

    @Query("SELECT * FROM vocab_cards WHERE bookId = :bookId ORDER BY createdAt DESC")
    fun observeCardsForBook(bookId: Long): Flow<List<VocabCardEntity>>

    @Query("SELECT * FROM vocab_cards WHERE nextReviewAt <= :nowMillis ORDER BY nextReviewAt ASC LIMIT :limit")
    fun observeDueCards(nowMillis: Long, limit: Int = 50): Flow<List<VocabCardEntity>>

    @Query("SELECT * FROM vocab_cards WHERE nextReviewAt <= :nowMillis ORDER BY nextReviewAt ASC LIMIT :limit")
    suspend fun getDueCardsSync(nowMillis: Long, limit: Int = 50): List<VocabCardEntity>

    @Query("SELECT COUNT(*) FROM vocab_cards WHERE nextReviewAt <= :nowMillis")
    fun observeDueCount(nowMillis: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM vocab_cards")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT * FROM vocab_cards WHERE word = :normalizedWord LIMIT 1")
    suspend fun findByWord(normalizedWord: String): VocabCardEntity?

    @Query("SELECT * FROM vocab_cards WHERE LOWER(word) IN (:keys) OR LOWER(lemma) IN (:keys) ORDER BY createdAt DESC LIMIT 1")
    suspend fun findByWordOrLemma(keys: List<String>): VocabCardEntity?

    @Query("SELECT * FROM vocab_cards WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): VocabCardEntity?

    @Query("SELECT * FROM vocab_cards ORDER BY createdAt DESC")
    suspend fun getAllCardsSync(): List<VocabCardEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(card: VocabCardEntity): Long

    @Update
    suspend fun update(card: VocabCardEntity)

    @Query("DELETE FROM vocab_cards WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM vocab_cards WHERE LOWER(word) IN (:keys) OR LOWER(lemma) IN (:keys)")
    suspend fun deleteByWordsOrLemmas(keys: List<String>)
}

@Dao
interface ScanRootDao {
    @Query("SELECT * FROM scan_roots ORDER BY displayName COLLATE NOCASE ASC")
    fun observeRoots(): Flow<List<ScanRootEntity>>

    @Query("SELECT * FROM scan_roots")
    suspend fun getAllRoots(): List<ScanRootEntity>

    @Query("SELECT * FROM scan_roots WHERE pathOrUri = :pathOrUri LIMIT 1")
    suspend fun findByPath(pathOrUri: String): ScanRootEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(root: ScanRootEntity): Long

    @Query("UPDATE scan_roots SET bookCount = :count, lastScannedAt = :scannedAt WHERE id = :rootId")
    suspend fun updateScanStats(rootId: Long, count: Int, scannedAt: Long)

    @Query("DELETE FROM scan_roots WHERE id = :rootId")
    suspend fun deleteById(rootId: Long)
}

@Dao
interface EnglishLearningDao {

    @Query("SELECT * FROM word_lookups ORDER BY lastSeenAt DESC")
    fun observeAllWordLookups(): Flow<List<WordLookupEntity>>

    @Query("SELECT * FROM word_lookups ORDER BY lastSeenAt DESC")
    suspend fun getAllWordLookupsSync(): List<WordLookupEntity>

    @Query("SELECT * FROM word_lookups WHERE lemma = :lemma LIMIT 1")
    suspend fun getWordLookup(lemma: String): WordLookupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWordLookup(entity: WordLookupEntity)

    @Query("DELETE FROM word_lookups WHERE lemma = :lemma")
    suspend fun deleteWordLookup(lemma: String)

    @Query("DELETE FROM word_lookups WHERE LOWER(lemma) IN (:lemmas)")
    suspend fun deleteWordLookups(lemmas: List<String>)

    @Query("DELETE FROM word_lookups")
    suspend fun clearAllWordLookups()

    @Query("SELECT * FROM grammar_analyses ORDER BY createdAt DESC")
    fun observeAllGrammarAnalyses(): Flow<List<GrammarAnalysisEntity>>

    @Query("SELECT * FROM grammar_analyses ORDER BY createdAt DESC")
    suspend fun getAllGrammarAnalysesSync(): List<GrammarAnalysisEntity>

    @Query("SELECT * FROM grammar_analyses WHERE sentenceHash = :hash LIMIT 1")
    suspend fun getGrammarAnalysis(hash: String): GrammarAnalysisEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGrammarAnalysis(entity: GrammarAnalysisEntity)

    @Query("DELETE FROM grammar_analyses WHERE sentenceHash = :hash")
    suspend fun deleteGrammarAnalysis(hash: String)

    @Query("SELECT * FROM context_meanings ORDER BY createdAt DESC")
    fun observeAllContextMeanings(): Flow<List<ContextMeaningEntity>>

    @Query("SELECT * FROM context_meanings ORDER BY createdAt DESC")
    suspend fun getAllContextMeaningsSync(): List<ContextMeaningEntity>

    @Query("SELECT * FROM context_meanings WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getContextMeaning(cacheKey: String): ContextMeaningEntity?

    @Query("SELECT * FROM context_meanings WHERE LOWER(word) IN (:words) ORDER BY createdAt DESC LIMIT 5")
    suspend fun getContextMeaningsForWords(words: List<String>): List<ContextMeaningEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContextMeaning(entity: ContextMeaningEntity)

    @Query("DELETE FROM context_meanings WHERE cacheKey = :cacheKey")
    suspend fun deleteContextMeaning(cacheKey: String)

    @Query("SELECT * FROM sentence_translations WHERE sentenceHash = :sentenceHash LIMIT 1")
    suspend fun getSentenceTranslation(sentenceHash: String): SentenceTranslationEntity?

    @Query("SELECT * FROM sentence_translations ORDER BY createdAt DESC")
    suspend fun getAllSentenceTranslationsSync(): List<SentenceTranslationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSentenceTranslation(entity: SentenceTranslationEntity)
}

@Dao
interface CompanionDao {
    @Query("SELECT * FROM chapter_digests WHERE bookId = :bookId AND chapterIndex <= :maxChapter ORDER BY chapterIndex ASC")
    suspend fun getDigestsUpTo(bookId: Long, maxChapter: Int): List<ChapterDigestEntity>

    @Query("SELECT * FROM chapter_digests WHERE bookId = :bookId AND chapterIndex <= :maxChapter ORDER BY chapterIndex ASC")
    fun observeDigestsUpTo(bookId: Long, maxChapter: Int): Flow<List<ChapterDigestEntity>>

    @Query("SELECT * FROM chapter_digests WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    fun observeDigests(bookId: Long): Flow<List<ChapterDigestEntity>>

    @Query("SELECT * FROM chapter_digests WHERE bookId = :bookId ORDER BY chapterIndex ASC")
    suspend fun getAllDigestsSync(bookId: Long): List<ChapterDigestEntity>

    @Query("DELETE FROM chapter_digests WHERE bookId = :bookId")
    suspend fun clearDigestsForBook(bookId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDigest(entity: ChapterDigestEntity)

    @Query("SELECT * FROM lore_entities WHERE bookId = :bookId AND firstChapter <= :maxChapter ORDER BY firstChapter ASC, canonicalName ASC")
    fun observeLoreUpTo(bookId: Long, maxChapter: Int): Flow<List<LoreEntity>>

    @Query("SELECT * FROM lore_entities WHERE bookId = :bookId AND firstChapter <= :maxChapter ORDER BY firstChapter ASC")
    suspend fun getLoreUpToSync(bookId: Long, maxChapter: Int): List<LoreEntity>

    @Query("SELECT * FROM lore_entities WHERE bookId = :bookId ORDER BY firstChapter ASC, canonicalName ASC")
    suspend fun getAllLoreForBookSync(bookId: Long): List<LoreEntity>

    @Query("SELECT * FROM lore_entities WHERE bookId = :bookId AND LOWER(canonicalName) = LOWER(:name) LIMIT 1")
    suspend fun findLoreByName(bookId: Long, name: String): LoreEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLore(entity: LoreEntity): Long

    @Query("DELETE FROM lore_entities WHERE bookId = :bookId")
    suspend fun clearLoreForBook(bookId: Long)

    @Query("SELECT * FROM reader_theories WHERE bookId = :bookId ORDER BY createdAt DESC")
    fun observeTheories(bookId: Long): Flow<List<ReaderTheoryEntity>>

    @Query("SELECT * FROM reader_theories WHERE bookId = :bookId ORDER BY createdAt DESC")
    suspend fun getTheoriesSync(bookId: Long): List<ReaderTheoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTheory(entity: ReaderTheoryEntity): Long

    @Query("DELETE FROM reader_theories WHERE id = :id")
    suspend fun deleteTheory(id: Long)

    @Query("SELECT * FROM passage_rewrites WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getPassageRewrite(cacheKey: String): PassageRewriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPassageRewrite(entity: PassageRewriteEntity)

    @Query("SELECT * FROM chapter_friction WHERE bookId = :bookId")
    suspend fun getFrictionForBook(bookId: Long): List<ChapterFrictionEntity>

    @Query("SELECT * FROM chapter_friction WHERE bookId = :bookId AND chapterIndex = :chapterIndex LIMIT 1")
    suspend fun getChapterFriction(bookId: Long, chapterIndex: Int): ChapterFrictionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChapterFriction(entity: ChapterFrictionEntity)

    @Query("SELECT * FROM series_bibliography WHERE seriesKey = :seriesKey ORDER BY orderIndex ASC")
    fun observeSeriesBibliography(seriesKey: String): Flow<List<SeriesBibliographyEntity>>

    @Query("SELECT * FROM series_bibliography WHERE seriesKey = :seriesKey ORDER BY orderIndex ASC")
    suspend fun getSeriesBibliographySync(seriesKey: String): List<SeriesBibliographyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSeriesBibliography(entries: List<SeriesBibliographyEntity>)

    @Query("DELETE FROM series_bibliography WHERE seriesKey = :seriesKey")
    suspend fun clearSeriesBibliography(seriesKey: String)

    @Query("SELECT * FROM book_lexical_profiles")
    fun observeAllLexicalProfiles(): Flow<List<BookLexicalProfileEntity>>

    @Query("SELECT * FROM book_lexical_profiles WHERE bookId = :bookId LIMIT 1")
    fun observeLexicalProfile(bookId: Long): Flow<BookLexicalProfileEntity?>

    @Query("SELECT * FROM book_lexical_profiles WHERE bookId = :bookId LIMIT 1")
    suspend fun getLexicalProfileSync(bookId: Long): BookLexicalProfileEntity?

    @Query("SELECT * FROM book_lexical_profiles")
    suspend fun getAllLexicalProfilesSync(): List<BookLexicalProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLexicalProfile(profile: BookLexicalProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLexicalProfiles(profiles: List<BookLexicalProfileEntity>)

    @Query("SELECT * FROM paragraph_edits WHERE bookId = :bookId")
    fun observeParagraphEdits(bookId: Long): Flow<List<ParagraphEditEntity>>

    @Query("SELECT * FROM paragraph_edits WHERE bookId = :bookId")
    suspend fun getParagraphEditsSync(bookId: Long): List<ParagraphEditEntity>

    @Query("SELECT * FROM paragraph_edits")
    suspend fun getAllParagraphEditsSync(): List<ParagraphEditEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertParagraphEdit(edit: ParagraphEditEntity)

    @Query("DELETE FROM paragraph_edits WHERE bookId = :bookId AND chapterIndex = :chapterIndex AND blockIndex = :blockIndex")
    suspend fun deleteParagraphEdit(bookId: Long, chapterIndex: Int, blockIndex: Int)

    // v2.2 Zero-Spoiler Companion Free Chat
    @Query("SELECT * FROM companion_chat_messages WHERE bookId = :bookId ORDER BY createdAt ASC, id ASC")
    fun observeChatMessages(bookId: Long): Flow<List<CompanionChatMessageEntity>>

    @Query("SELECT * FROM companion_chat_messages WHERE bookId = :bookId ORDER BY createdAt ASC, id ASC")
    suspend fun getChatMessagesSync(bookId: Long): List<CompanionChatMessageEntity>

    @Query("SELECT * FROM companion_chat_messages ORDER BY createdAt ASC")
    suspend fun getAllChatMessagesSync(): List<CompanionChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChatMessage(message: CompanionChatMessageEntity): Long

    @Query("DELETE FROM companion_chat_messages WHERE bookId = :bookId")
    suspend fun clearChatForBook(bookId: Long)

    // v2.2 Multi-Voice Kokoro Character Casting
    @Query("SELECT * FROM character_voice_cast WHERE bookId = :bookId ORDER BY isManual DESC, displayName COLLATE NOCASE ASC")
    fun observeVoiceCast(bookId: Long): Flow<List<CharacterVoiceCastEntity>>

    @Query("SELECT * FROM character_voice_cast WHERE bookId = :bookId")
    suspend fun getVoiceCastSync(bookId: Long): List<CharacterVoiceCastEntity>

    @Query("SELECT * FROM character_voice_cast")
    suspend fun getAllVoiceCastSync(): List<CharacterVoiceCastEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVoiceCast(cast: CharacterVoiceCastEntity)

    @Query("DELETE FROM character_voice_cast WHERE bookId = :bookId")
    suspend fun clearVoiceCastForBook(bookId: Long)

    // Backup/Sync helpers for Companion data
    @Query("SELECT * FROM reader_theories ORDER BY createdAt ASC")
    suspend fun getAllTheoriesSync(): List<ReaderTheoryEntity>

    @Query("SELECT * FROM lore_entities")
    suspend fun getAllLoreSync(): List<LoreEntity>

    @Query("SELECT * FROM chapter_digests")
    suspend fun getAllDigestsSync(): List<ChapterDigestEntity>
}

@Dao
interface QuoteHighlightDao {

    @Query("SELECT * FROM quote_highlights ORDER BY updatedAt DESC, id DESC")
    fun observeAllHighlights(): Flow<List<QuoteHighlightEntity>>

    @Query(
        """
        SELECT * FROM quote_highlights
        WHERE bookId = :bookId
        ORDER BY chapterIndex ASC, blockIndex ASC, charOffset ASC, createdAt ASC
        """
    )
    fun observeHighlightsForBook(bookId: Long): Flow<List<QuoteHighlightEntity>>

    @Query("SELECT COUNT(*) FROM quote_highlights")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT * FROM quote_highlights ORDER BY updatedAt DESC, id DESC")
    suspend fun getAllHighlightsSync(): List<QuoteHighlightEntity>

    @Query(
        """
        SELECT * FROM quote_highlights
        WHERE bookId = :bookId
        ORDER BY chapterIndex ASC, blockIndex ASC, charOffset ASC
        """
    )
    suspend fun getHighlightsForBookSync(bookId: Long): List<QuoteHighlightEntity>

    @Query(
        """
        SELECT * FROM quote_highlights
        WHERE bookId = :bookId AND chapterIndex = :chapterIndex AND blockIndex = :blockIndex
        LIMIT 1
        """
    )
    suspend fun findAtBlock(bookId: Long, chapterIndex: Int, blockIndex: Int): QuoteHighlightEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(highlight: QuoteHighlightEntity): Long

    @Query("DELETE FROM quote_highlights WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CollectionDao {

    @Query("SELECT * FROM book_collections ORDER BY updatedAt DESC, createdAt DESC")
    fun observeAllCollections(): Flow<List<BookCollectionEntity>>

    @Query("SELECT * FROM book_collections ORDER BY updatedAt DESC, createdAt DESC")
    suspend fun getAllCollectionsSync(): List<BookCollectionEntity>

    @Query("SELECT * FROM book_collections WHERE id = :id LIMIT 1")
    suspend fun getCollectionById(id: Long): BookCollectionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCollection(entity: BookCollectionEntity): Long

    @Query("UPDATE book_collections SET updatedAt = :updatedAt WHERE id = :collectionId")
    suspend fun touchCollection(collectionId: Long, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM book_collections WHERE id = :collectionId")
    suspend fun deleteCollectionById(collectionId: Long)

    @Query("SELECT * FROM book_collection_items ORDER BY collectionId ASC, orderIndex ASC, id ASC")
    fun observeAllItems(): Flow<List<BookCollectionItemEntity>>

    @Query("SELECT * FROM book_collection_items WHERE collectionId = :collectionId ORDER BY orderIndex ASC, id ASC")
    fun observeItemsForCollection(collectionId: Long): Flow<List<BookCollectionItemEntity>>

    @Query("SELECT * FROM book_collection_items WHERE collectionId = :collectionId ORDER BY orderIndex ASC, id ASC")
    suspend fun getItemsForCollectionSync(collectionId: Long): List<BookCollectionItemEntity>

    @Query("SELECT * FROM book_collection_items ORDER BY collectionId ASC, orderIndex ASC, id ASC")
    suspend fun getAllItemsSync(): List<BookCollectionItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(item: BookCollectionItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<BookCollectionItemEntity>)

    @Query("DELETE FROM book_collection_items WHERE id = :itemId")
    suspend fun deleteItemById(itemId: Long)

    @Query("DELETE FROM book_collection_items WHERE collectionId = :collectionId AND bookId = :bookId")
    suspend fun deleteBookFromCollection(collectionId: Long, bookId: Long)

    @Query("UPDATE book_collection_items SET orderIndex = :orderIndex WHERE id = :itemId")
    suspend fun updateItemOrder(itemId: Long, orderIndex: Int)

    @Query("UPDATE book_collection_items SET rationale = :rationale, stepTag = :stepTag WHERE id = :itemId")
    suspend fun updateItemNote(itemId: Long, rationale: String, stepTag: String)

    @Query("SELECT * FROM library_taste_profile WHERE id = 1 LIMIT 1")
    fun observeTasteProfile(): Flow<LibraryTasteProfileEntity?>

    @Query("SELECT * FROM library_taste_profile WHERE id = 1 LIMIT 1")
    suspend fun getTasteProfileSync(): LibraryTasteProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTasteProfile(profile: LibraryTasteProfileEntity)
}

@Dao
interface ExternalRatingDao {

    @Query("SELECT * FROM external_book_ratings ORDER BY rating DESC, updatedAt DESC")
    fun observeAll(): Flow<List<ExternalBookRatingEntity>>

    @Query("SELECT * FROM external_book_ratings ORDER BY rating DESC, updatedAt DESC")
    suspend fun getAllSync(): List<ExternalBookRatingEntity>

    @Query("SELECT * FROM external_book_ratings WHERE normalizedKey = :normalizedKey LIMIT 1")
    suspend fun findByKey(normalizedKey: String): ExternalBookRatingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ExternalBookRatingEntity): Long

    @Query("DELETE FROM external_book_ratings WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM external_book_ratings WHERE normalizedKey = :normalizedKey")
    suspend fun deleteByKey(normalizedKey: String)
}
