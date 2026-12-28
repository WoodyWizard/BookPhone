package com.bookphone.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

object BookFormat {
    const val FB2 = "FB2"
    const val FB2_ZIP = "FB2_ZIP"
    const val EPUB = "EPUB"
    const val PDF = "PDF"
    const val TXT = "TXT"
    const val RTF = "RTF"
    const val HTML = "HTML"
}

object ReadingStatus {
    const val UNREAD = "UNREAD"
    const val READING = "READING"
    const val WANT_TO_READ = "WANT_TO_READ"
    const val FINISHED = "FINISHED"
}

@Entity(
    tableName = "books",
    indices = [
        Index(value = ["filePath"], unique = true),
        Index(value = ["authorNormalized"]),
        Index(value = ["seriesName"]),
        Index(value = ["lastReadAt"]),
        Index(value = ["readingStatus"])
    ]
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val filePath: String,
    val isContentUri: Boolean = false,
    val rootId: Long = 0L,
    val fileName: String,
    val format: String,
    val fileSize: Long = 0L,
    val lastModified: Long = 0L,
    val title: String,
    val authorRaw: String,
    val authorNormalized: String,
    val authorSortKey: String,
    val seriesName: String? = null,
    val seriesIndex: Float? = null,
    val language: String = "unknown",
    val annotation: String = "",
    val coverPath: String? = null,
    val coverColorSeed: Int = 0,
    val readingStatus: String = ReadingStatus.UNREAD,
    val progressPercent: Float = 0f,
    val currentChapterIndex: Int = 0,
    val currentPageIndex: Int = 0,
    val currentCharOffset: Int = 0,
    val totalChapters: Int = 0,
    val totalPages: Int = 0,
    val estimatedWordCount: Int = 0,
    val lastReadAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val manualMetadata: Boolean = false,
    val isAiTranslated: Boolean = false,
    val sourceBookId: Long? = null,
    val translatedByModel: String? = null,
    // v2.0 Smart Library 2.0 & Adaptive Pipeline fields
    val bookFingerprint: String = "",
    val workGroupId: String? = null,
    val genres: String = "",
    val publicationYear: Int? = null,
    val originalTitle: String? = null,
    val openingSnippet: String = "",
    val transformMode: String? = null,
    // v3.2 Personal Book Ratings & AI Taste Feedback
    val userRating: Int = 0, // 0 = unrated, 1..5 stars
    val userReviewNote: String = "",
    val ratedAt: Long = 0L
)

@Fts4(contentEntity = BookEntity::class)
@Entity(tableName = "books_fts")
data class BookFtsEntity(
    val title: String,
    val authorNormalized: String,
    val seriesName: String?,
    val fileName: String
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["bookId"])]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: Long,
    val chapterIndex: Int = 0,
    val charOffset: Int = 0,
    val pageIndex: Int = 0,
    val excerpt: String = "",
    val note: String = "",
    val colorHex: Long = 0xFFE6C87AL,
    val isHighlight: Boolean = false,
    val highlightStart: Int = 0,
    val highlightEnd: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "vocab_cards",
    indices = [
        Index(value = ["word"]),
        Index(value = ["bookId"]),
        Index(value = ["nextReviewAt"])
    ]
)
data class VocabCardEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val word: String,
    val displayWord: String,
    val lemma: String = "",
    val ipa: String = "",
    val partOfSpeech: String = "",
    val translation: String,
    val contextualTranslation: String = "",
    val contextualNuance: String = "",
    val contextSentence: String = "",
    val sentenceTranslation: String = "",
    val bookId: Long? = null,
    val bookTitle: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val repetitions: Int = 0,
    val intervalDays: Int = 0,
    val easeFactor: Float = 2.5f,
    val nextReviewAt: Long = System.currentTimeMillis(),
    val lastReviewedAt: Long = 0L,
    val lapses: Int = 0
)

@Entity(
    tableName = "scan_roots",
    indices = [Index(value = ["pathOrUri"], unique = true)]
)
data class ScanRootEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val pathOrUri: String,
    val displayName: String,
    val isContentUri: Boolean,
    val bookCount: Int = 0,
    val lastScannedAt: Long = 0L
)

@Entity(tableName = "word_lookups")
data class WordLookupEntity(
    @PrimaryKey
    val lemma: String,
    val displayWord: String,
    val lookupCount: Int = 1,
    val lastSeenAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "grammar_analyses",
    indices = [Index(value = ["createdAt"])]
)
data class GrammarAnalysisEntity(
    @PrimaryKey
    val sentenceHash: String,
    val sentence: String,
    val bookId: Long? = null,
    val bookTitle: String = "",
    val naturalTranslation: String,
    val literalMeaning: String = "",
    val tenseName: String = "",
    val tenseExplanation: String = "",
    val clausesJson: String = "[]",
    val trickyPartsJson: String = "[]",
    val modelId: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "context_meanings")
data class ContextMeaningEntity(
    @PrimaryKey
    val cacheKey: String,
    val word: String,
    val sentence: String,
    val contextualTranslation: String,
    val nuanceExplanation: String,
    val modelId: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "sentence_translations")
data class SentenceTranslationEntity(
    @PrimaryKey
    val sentenceHash: String,
    val sentence: String,
    val translation: String,
    val source: String = "MLKIT", // MLKIT | AI_GRAMMAR
    val createdAt: Long = System.currentTimeMillis()
)

data class AuthorSummary(
    @ColumnInfo(name = "authorNormalized") val authorName: String,
    @ColumnInfo(name = "authorSortKey") val sortKey: String,
    @ColumnInfo(name = "bookCount") val bookCount: Int,
    @ColumnInfo(name = "seriesCount") val seriesCount: Int,
    @ColumnInfo(name = "finishedCount") val finishedCount: Int,
    @ColumnInfo(name = "sampleCoverPath") val sampleCoverPath: String?,
    @ColumnInfo(name = "sampleColorSeed") val sampleColorSeed: Int
)

data class SeriesSummary(
    @ColumnInfo(name = "seriesName") val seriesName: String,
    @ColumnInfo(name = "authorNormalized") val authorName: String,
    @ColumnInfo(name = "bookCount") val bookCount: Int,
    @ColumnInfo(name = "finishedCount") val finishedCount: Int,
    @ColumnInfo(name = "sampleCoverPath") val sampleCoverPath: String?,
    @ColumnInfo(name = "sampleColorSeed") val sampleColorSeed: Int
)

@Entity(
    tableName = "chapter_digests",
    primaryKeys = ["bookId", "chapterIndex"],
    indices = [Index(value = ["bookId"])]
)
data class ChapterDigestEntity(
    val bookId: Long,
    val chapterIndex: Int,
    val contentHash: String = "",
    val summaryRu: String = "",
    val summaryEn: String = "",
    val endSceneState: String = "",
    val loreDeltasJson: String = "[]",
    val mysteriesJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
    // v3.0 Structured Chapter Pulse, Scene Timeline & Character Presence
    val chapterTitle: String = "",
    val povCharacter: String = "",
    val settingLocation: String = "",
    val settingTime: String = "",
    val sceneHook: String = "",
    val debriefBulletsJson: String = "[]",
    val presentCharactersJson: String = "[]"
)

@Entity(
    tableName = "lore_entities",
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["bookId", "canonicalName"])
    ]
)
data class LoreEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: Long,
    val canonicalName: String,
    val aliasesJson: String = "[]",
    val category: String = "CHARACTER", // CHARACTER, PLACE, FACTION
    val firstChapter: Int = 0,
    val firstCharOffset: Int = 0,
    val blurbRu: String = "",
    val blurbEn: String = "",
    val statusTag: String = "",
    val edgesJson: String = "[]",
    val upToChapter: Int = 0,
    // v3.0 Semantic Color & Per-Chapter Spoiler-Gated Evolution Snapshots
    val colorSlot: Int = -1,
    val faction: String = "",
    val roleTag: String = "",
    val chapterSnapshotsJson: String = "[]"
)

@Entity(
    tableName = "reader_theories",
    indices = [Index(value = ["bookId"])]
)
data class ReaderTheoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: Long,
    val chapterIndex: Int = 0,
    val theoryText: String,
    val aiReply: String = "",
    val resolvedChapter: Int? = null,
    val payoffNote: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "passage_rewrites",
    indices = [Index(value = ["bookId", "chapterIndex"])]
)
data class PassageRewriteEntity(
    @PrimaryKey
    val cacheKey: String,
    val bookId: Long,
    val chapterIndex: Int,
    val level: String = "B1",
    val simplifiedText: String,
    val modelId: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chapter_friction",
    primaryKeys = ["bookId", "chapterIndex"]
)
data class ChapterFrictionEntity(
    val bookId: Long,
    val chapterIndex: Int,
    val wordsRead: Int = 0,
    val lookupCount: Int = 0
)

@Entity(
    tableName = "series_bibliography",
    primaryKeys = ["seriesKey", "orderIndex"],
    indices = [Index(value = ["seriesKey"])]
)
data class SeriesBibliographyEntity(
    val seriesKey: String,
    val orderIndex: Float,
    val titleRu: String = "",
    val titleEn: String = "",
    val year: Int? = null,
    val isNovella: Boolean = false,
    val source: String = "",
    val fetchedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "book_lexical_profiles")
data class BookLexicalProfileEntity(
    @PrimaryKey
    val bookId: Long,
    val fileSignature: String = "",
    val totalSampleTokens: Int = 0,
    val uniqueLemmaCount: Int = 0,
    val sampleFreqCompact: String = "",
    val cefrBand: String = "B2",
    val medianWordRank: Int = 2500,
    val profiledAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "paragraph_edits",
    primaryKeys = ["bookId", "chapterIndex", "blockIndex"],
    indices = [Index(value = ["bookId", "chapterIndex"])]
)
data class ParagraphEditEntity(
    val bookId: Long,
    val chapterIndex: Int,
    val blockIndex: Int,
    val originalText: String = "",
    val editedText: String = "",
    val sourceText: String? = null,
    val editKind: String = "AI_REWRITE", // AI_REWRITE or MANUAL
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "companion_chat_messages",
    indices = [Index(value = ["bookId", "createdAt"])]
)
data class CompanionChatMessageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: Long,
    val chapterIndex: Int = 0,
    val role: String, // "USER" or "ASSISTANT"
    val messageText: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "character_voice_cast",
    primaryKeys = ["bookId", "speakerKey"],
    indices = [Index(value = ["bookId"])]
)
data class CharacterVoiceCastEntity(
    val bookId: Long,
    val speakerKey: String,
    val displayName: String,
    val voiceSid: Int,
    val isManual: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "quote_highlights",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["bookId"]),
        Index(value = ["updatedAt"]),
        Index(value = ["colorKey"]),
        Index(value = ["bookId", "chapterIndex", "blockIndex"])
    ]
)
data class QuoteHighlightEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: Long,
    val bookTitle: String,
    val bookAuthor: String,
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val blockIndex: Int = -1,
    val charOffset: Int = 0,
    val quoteText: String,
    val noteText: String = "",
    val colorKey: String = "amber", // amber | sage | sky | rose
    val tags: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "book_collections",
    indices = [Index(value = ["updatedAt"])]
)
data class BookCollectionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val description: String = "",
    val accentColorKey: String = "terracotta", // terracotta | sage | cobalt | plum | amber | slate
    val isOrderedRoadmap: Boolean = true,
    val isAiGenerated: Boolean = false,
    val sourcePrompt: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "book_collection_items",
    foreignKeys = [
        ForeignKey(
            entity = BookCollectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["collectionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["collectionId"]),
        Index(value = ["bookId"]),
        Index(value = ["collectionId", "orderIndex"])
    ]
)
data class BookCollectionItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val collectionId: Long,
    val bookId: Long? = null, // null = Missing Classic / Ghost Recommendation Slot
    val orderIndex: Int = 0,
    val stepTag: String = "", // Entry | Core | Deep | Masterpiece | Bonus
    val rationale: String = "",
    val missingTitle: String = "",
    val missingAuthor: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "library_taste_profile")
data class LibraryTasteProfileEntity(
    @PrimaryKey
    val id: Int = 1,
    val archetype: String = "",
    val summaryRu: String = "",
    val summaryEn: String = "",
    val favoriteThemesJson: String = "[]",
    val blindSpotsJson: String = "[]",
    val bookCountSnapshot: Int = 0,
    val modelId: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "external_book_ratings",
    indices = [
        Index(value = ["normalizedKey"], unique = true),
        Index(value = ["rating"]),
        Index(value = ["updatedAt"])
    ]
)
data class ExternalBookRatingEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val normalizedKey: String,
    val title: String,
    val author: String,
    val year: Int? = null,
    val genres: String = "",
    val language: String = "unknown",
    val coverUrl: String = "",
    val source: String = "Manual", // OpenLibrary | FantLab | AI Curator | Series Radar | Manual
    val rating: Int = 0, // 1..5 stars
    val reviewNote: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class IndexedFileSignature(
    val id: Long,
    val filePath: String,
    val fileSize: Long,
    val lastModified: Long,
    val manualMetadata: Boolean,
    val bookFingerprint: String = ""
)
