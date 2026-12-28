package com.bookphone.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        BookFtsEntity::class,
        BookmarkEntity::class,
        VocabCardEntity::class,
        ScanRootEntity::class,
        WordLookupEntity::class,
        GrammarAnalysisEntity::class,
        ContextMeaningEntity::class,
        SentenceTranslationEntity::class,
        ChapterDigestEntity::class,
        LoreEntity::class,
        ReaderTheoryEntity::class,
        PassageRewriteEntity::class,
        ChapterFrictionEntity::class,
        SeriesBibliographyEntity::class,
        BookLexicalProfileEntity::class,
        ParagraphEditEntity::class,
        CompanionChatMessageEntity::class,
        CharacterVoiceCastEntity::class,
        QuoteHighlightEntity::class,
        BookCollectionEntity::class,
        BookCollectionItemEntity::class,
        LibraryTasteProfileEntity::class,
        ExternalBookRatingEntity::class
    ],
    version = 10,
    exportSchema = true
)
abstract class BookPhoneDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun vocabDao(): VocabDao
    abstract fun scanRootDao(): ScanRootDao
    abstract fun englishLearningDao(): EnglishLearningDao
    abstract fun companionDao(): CompanionDao
    abstract fun quoteHighlightDao(): QuoteHighlightDao
    abstract fun collectionDao(): CollectionDao
    abstract fun externalRatingDao(): ExternalRatingDao

    companion object {
        @Volatile
        private var instance: BookPhoneDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN isAiTranslated INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE books ADD COLUMN sourceBookId INTEGER")
                db.execSQL("ALTER TABLE books ADD COLUMN translatedByModel TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS word_lookups (
                        lemma TEXT NOT NULL PRIMARY KEY,
                        displayWord TEXT NOT NULL,
                        lookupCount INTEGER NOT NULL,
                        lastSeenAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS grammar_analyses (
                        sentenceHash TEXT NOT NULL PRIMARY KEY,
                        sentence TEXT NOT NULL,
                        bookId INTEGER,
                        bookTitle TEXT NOT NULL,
                        naturalTranslation TEXT NOT NULL,
                        literalMeaning TEXT NOT NULL,
                        tenseName TEXT NOT NULL,
                        tenseExplanation TEXT NOT NULL,
                        clausesJson TEXT NOT NULL,
                        trickyPartsJson TEXT NOT NULL,
                        modelId TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_grammar_analyses_createdAt ON grammar_analyses(createdAt)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS context_meanings (
                        cacheKey TEXT NOT NULL PRIMARY KEY,
                        word TEXT NOT NULL,
                        sentence TEXT NOT NULL,
                        contextualTranslation TEXT NOT NULL,
                        nuanceExplanation TEXT NOT NULL,
                        modelId TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN bookFingerprint TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE books ADD COLUMN workGroupId TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN genres TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE books ADD COLUMN publicationYear INTEGER")
                db.execSQL("ALTER TABLE books ADD COLUMN originalTitle TEXT")
                db.execSQL("ALTER TABLE books ADD COLUMN openingSnippet TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE books ADD COLUMN transformMode TEXT")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS chapter_digests (
                        bookId INTEGER NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        contentHash TEXT NOT NULL,
                        summaryRu TEXT NOT NULL,
                        summaryEn TEXT NOT NULL,
                        endSceneState TEXT NOT NULL,
                        loreDeltasJson TEXT NOT NULL,
                        mysteriesJson TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        PRIMARY KEY(bookId, chapterIndex)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_chapter_digests_bookId ON chapter_digests(bookId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS lore_entities (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId INTEGER NOT NULL,
                        canonicalName TEXT NOT NULL,
                        aliasesJson TEXT NOT NULL,
                        category TEXT NOT NULL,
                        firstChapter INTEGER NOT NULL,
                        firstCharOffset INTEGER NOT NULL,
                        blurbRu TEXT NOT NULL,
                        blurbEn TEXT NOT NULL,
                        statusTag TEXT NOT NULL,
                        edgesJson TEXT NOT NULL,
                        upToChapter INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_lore_entities_bookId ON lore_entities(bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_lore_entities_bookId_canonicalName ON lore_entities(bookId, canonicalName)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reader_theories (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId INTEGER NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        theoryText TEXT NOT NULL,
                        aiReply TEXT NOT NULL,
                        resolvedChapter INTEGER,
                        payoffNote TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reader_theories_bookId ON reader_theories(bookId)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS passage_rewrites (
                        cacheKey TEXT NOT NULL PRIMARY KEY,
                        bookId INTEGER NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        level TEXT NOT NULL,
                        simplifiedText TEXT NOT NULL,
                        modelId TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_passage_rewrites_bookId_chapterIndex ON passage_rewrites(bookId, chapterIndex)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS chapter_friction (
                        bookId INTEGER NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        wordsRead INTEGER NOT NULL,
                        lookupCount INTEGER NOT NULL,
                        PRIMARY KEY(bookId, chapterIndex)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS series_bibliography (
                        seriesKey TEXT NOT NULL,
                        orderIndex REAL NOT NULL,
                        titleRu TEXT NOT NULL,
                        titleEn TEXT NOT NULL,
                        year INTEGER,
                        isNovella INTEGER NOT NULL,
                        source TEXT NOT NULL,
                        fetchedAt INTEGER NOT NULL,
                        PRIMARY KEY(seriesKey, orderIndex)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_series_bibliography_seriesKey ON series_bibliography(seriesKey)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS book_lexical_profiles (
                        bookId INTEGER NOT NULL PRIMARY KEY,
                        fileSignature TEXT NOT NULL,
                        totalSampleTokens INTEGER NOT NULL,
                        uniqueLemmaCount INTEGER NOT NULL,
                        sampleFreqCompact TEXT NOT NULL,
                        cefrBand TEXT NOT NULL,
                        medianWordRank INTEGER NOT NULL,
                        profiledAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS paragraph_edits (
                        bookId INTEGER NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        blockIndex INTEGER NOT NULL,
                        originalText TEXT NOT NULL,
                        editedText TEXT NOT NULL,
                        sourceText TEXT,
                        editKind TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(bookId, chapterIndex, blockIndex)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_paragraph_edits_bookId_chapterIndex ON paragraph_edits(bookId, chapterIndex)"
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS companion_chat_messages (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId INTEGER NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        role TEXT NOT NULL,
                        messageText TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_companion_chat_messages_bookId_createdAt ON companion_chat_messages(bookId, createdAt)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS character_voice_cast (
                        bookId INTEGER NOT NULL,
                        speakerKey TEXT NOT NULL,
                        displayName TEXT NOT NULL,
                        voiceSid INTEGER NOT NULL,
                        isManual INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(bookId, speakerKey)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_character_voice_cast_bookId ON character_voice_cast(bookId)"
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS quote_highlights (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        bookId INTEGER NOT NULL,
                        bookTitle TEXT NOT NULL,
                        bookAuthor TEXT NOT NULL,
                        chapterIndex INTEGER NOT NULL,
                        chapterTitle TEXT NOT NULL,
                        blockIndex INTEGER NOT NULL,
                        charOffset INTEGER NOT NULL,
                        quoteText TEXT NOT NULL,
                        noteText TEXT NOT NULL,
                        colorKey TEXT NOT NULL,
                        tags TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(bookId) REFERENCES books(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_quote_highlights_bookId ON quote_highlights(bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_quote_highlights_updatedAt ON quote_highlights(updatedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_quote_highlights_colorKey ON quote_highlights(colorKey)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_quote_highlights_bookId_chapterIndex_blockIndex ON quote_highlights(bookId, chapterIndex, blockIndex)"
                )
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE vocab_cards ADD COLUMN contextualTranslation TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE vocab_cards ADD COLUMN contextualNuance TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS sentence_translations (
                        sentenceHash TEXT NOT NULL PRIMARY KEY,
                        sentence TEXT NOT NULL,
                        translation TEXT NOT NULL,
                        source TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chapter_digests ADD COLUMN chapterTitle TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chapter_digests ADD COLUMN povCharacter TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chapter_digests ADD COLUMN settingLocation TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chapter_digests ADD COLUMN settingTime TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chapter_digests ADD COLUMN sceneHook TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chapter_digests ADD COLUMN debriefBulletsJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE chapter_digests ADD COLUMN presentCharactersJson TEXT NOT NULL DEFAULT '[]'")

                db.execSQL("ALTER TABLE lore_entities ADD COLUMN colorSlot INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE lore_entities ADD COLUMN faction TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE lore_entities ADD COLUMN roleTag TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE lore_entities ADD COLUMN chapterSnapshotsJson TEXT NOT NULL DEFAULT '[]'")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS book_collections (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        accentColorKey TEXT NOT NULL,
                        isOrderedRoadmap INTEGER NOT NULL,
                        isAiGenerated INTEGER NOT NULL,
                        sourcePrompt TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_collections_updatedAt ON book_collections(updatedAt)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS book_collection_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        collectionId INTEGER NOT NULL,
                        bookId INTEGER,
                        orderIndex INTEGER NOT NULL,
                        stepTag TEXT NOT NULL,
                        rationale TEXT NOT NULL,
                        missingTitle TEXT NOT NULL,
                        missingAuthor TEXT NOT NULL,
                        addedAt INTEGER NOT NULL,
                        FOREIGN KEY(collectionId) REFERENCES book_collections(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_collection_items_collectionId ON book_collection_items(collectionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_collection_items_bookId ON book_collection_items(bookId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_book_collection_items_collectionId_orderIndex ON book_collection_items(collectionId, orderIndex)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS library_taste_profile (
                        id INTEGER NOT NULL PRIMARY KEY,
                        archetype TEXT NOT NULL,
                        summaryRu TEXT NOT NULL,
                        summaryEn TEXT NOT NULL,
                        favoriteThemesJson TEXT NOT NULL,
                        blindSpotsJson TEXT NOT NULL,
                        bookCountSnapshot INTEGER NOT NULL,
                        modelId TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE books ADD COLUMN userRating INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE books ADD COLUMN userReviewNote TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE books ADD COLUMN ratedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS external_book_ratings (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        normalizedKey TEXT NOT NULL,
                        title TEXT NOT NULL,
                        author TEXT NOT NULL,
                        year INTEGER,
                        genres TEXT NOT NULL,
                        language TEXT NOT NULL,
                        coverUrl TEXT NOT NULL,
                        source TEXT NOT NULL,
                        rating INTEGER NOT NULL,
                        reviewNote TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_external_book_ratings_normalizedKey ON external_book_ratings(normalizedKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_external_book_ratings_rating ON external_book_ratings(rating)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_external_book_ratings_updatedAt ON external_book_ratings(updatedAt)")
            }
        }

        fun getInstance(context: Context): BookPhoneDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BookPhoneDatabase::class.java,
                    "bookphone.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10
                    )
                    .addCallback(object : Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            runCatching {
                                db.execSQL("PRAGMA synchronous = NORMAL")
                                db.execSQL("PRAGMA temp_store = MEMORY")
                                db.execSQL("PRAGMA cache_size = -16000")
                            }
                        }
                    })
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
