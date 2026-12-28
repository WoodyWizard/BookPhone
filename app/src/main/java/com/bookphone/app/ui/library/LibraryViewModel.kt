package com.bookphone.app.ui.library

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bookphone.app.BookPhoneApplication
import com.bookphone.app.data.booktranslate.BookTransformMode
import com.bookphone.app.data.booktranslate.BookTranslationJobState
import com.bookphone.app.data.companion.BookAnalysisJobState
import com.bookphone.app.data.db.AuthorSummary
import com.bookphone.app.data.db.BookCollectionEntity
import com.bookphone.app.data.db.BookCollectionItemEntity
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.ExternalBookRatingEntity
import com.bookphone.app.data.db.LibraryTasteProfileEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.db.ScanRootEntity
import com.bookphone.app.data.db.SeriesBibliographyEntity
import com.bookphone.app.data.lexical.BookCompassScore
import com.bookphone.app.data.lexical.CompassScanProgress
import com.bookphone.app.data.lexical.LexicalBucket
import com.bookphone.app.data.lexical.PersonalVocabModel
import com.bookphone.app.data.parser.MetadataNormalizer
import com.bookphone.app.data.prefs.AiTranslatorConfig
import com.bookphone.app.data.prefs.BookTranslationStyle
import com.bookphone.app.data.prefs.DailyReadingStats
import com.bookphone.app.data.prefs.ReaderSettings
import com.bookphone.app.data.scanner.ScanProgress
import com.bookphone.app.data.search.FullTextHit
import com.bookphone.app.data.search.FullTextIndexProgress
import com.bookphone.app.data.smartlib.AuthorAliasGroup
import com.bookphone.app.data.smartlib.ConciergeScope
import com.bookphone.app.data.smartlib.CuratedRoadmapDraft
import com.bookphone.app.data.smartlib.CuratorTemplate
import com.bookphone.app.data.smartlib.FoldedBookEntry
import com.bookphone.app.data.smartlib.LengthPreference
import com.bookphone.app.data.smartlib.LibraryCuratorEngine
import com.bookphone.app.data.smartlib.LibraryHygieneReport
import com.bookphone.app.data.smartlib.LibraryIntelligence
import com.bookphone.app.data.smartlib.LocalTasteDna
import com.bookphone.app.data.smartlib.MetadataEnricher
import com.bookphone.app.data.smartlib.OnlineBookCandidate
import com.bookphone.app.data.smartlib.ReadingVibe
import com.bookphone.app.data.smartlib.SeriesTrackerEngine
import com.bookphone.app.data.smartlib.VibeMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

enum class LibraryTab(val label: String) {
    AUTHORS("Authors"),
    SERIES("Series"),
    ALL_BOOKS("Books"),
    COLLECTIONS("Collections"),
    TRANSLATED("Translated"),
    SHELVES("Shelves")
}

enum class LibrarySearchMode(val label: String) {
    TITLE("Title"),
    FULL_TEXT("Text"),
    VIBE("Vibe")
}

enum class LibraryLanguageFilter(val code: String?, val label: String) {
    ALL(null, "All"),
    EN("en", "English"),
    RU("ru", "Russian"),
    OTHER("other", "Other")
}

enum class BookSortOption(val label: String) {
    TITLE("Title"),
    AUTHOR("Author"),
    RATING("Rating"),
    I_PLUS_1("i+1 Match"),
    ADDED_AT("Date Added"),
    LAST_READ("Recently Read"),
    PROGRESS("Progress"),
    FORMAT("Format")
}

enum class AuthorSortOption(val label: String) {
    NAME("Name"),
    BOOK_COUNT("Book Count"),
    SERIES_COUNT("Series Count"),
    FINISHED_COUNT("Finished")
}

enum class SeriesSortOption(val label: String) {
    NAME("Title"),
    AUTHOR("Author"),
    BOOK_COUNT("Book Count"),
    PROGRESS("Progress")
}

data class LanguageBucketCount(
    val filter: LibraryLanguageFilter,
    val count: Int
)

data class SeriesCatalogItem(
    val seriesName: String,
    val authorName: String,
    val bookCount: Int,
    val finishedCount: Int,
    val sampleCoverPath: String?,
    val sampleColorSeed: Int,
    val languages: Set<String>,
    val overallProgress: Float = 0f,
    val missingVolumeNumbers: List<Int> = emptyList(),
    val missingBadgeLabel: String? = null,
    val nextBookActionLabel: String? = null
) {
    val languagesBadge: String?
        get() {
            val clean = languages.filter { it.isNotBlank() && it != "unknown" }.map { it.uppercase(Locale.ROOT) }.sorted()
            return if (clean.size > 1) clean.joinToString(" · ") else null
        }
}

data class TonightsPickState(
    val selectedVibe: ReadingVibe = ReadingVibe.ANY,
    val selectedLength: LengthPreference = LengthPreference.ANY,
    val selectedLanguage: String? = null,
    val selectedScope: ConciergeScope = ConciergeScope.UNREAD_AND_STARTED,
    val moodNote: String = "",
    val picks: List<VibeMatch> = emptyList(),
    val isAiCurating: Boolean = false,
    val aiCurated: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BookPhoneApplication
    private val bookDao = app.database.bookDao()
    private val vocabDao = app.database.vocabDao()
    private val englishLearningDao = app.database.englishLearningDao()
    private val scanRootDao = app.database.scanRootDao()
    private val companionDao = app.database.companionDao()
    private val collectionDao = app.database.collectionDao()
    private val externalRatingDao = app.database.externalRatingDao()
    private val quoteHighlightDao = app.database.quoteHighlightDao()
    private val scanner = app.scanner
    val lexicalCompass = app.lexicalCompassEngine
    val fullTextSearchEngine = app.fullTextSearchEngine
    val backupSyncManager = app.backupSyncManager
    val translationManager = app.bookTranslationManager
    val bookAnalysisManager = app.bookAnalysisManager
    val libraryCurator = app.libraryCuratorEngine
    val aiConfigPreferences = app.aiConfigPreferences
    val preferences = app.preferences

    val scanProgress: StateFlow<ScanProgress> = scanner.progress
    val compassScanProgress: StateFlow<CompassScanProgress> = lexicalCompass.scanProgress
    val fullTextIndexProgress: StateFlow<FullTextIndexProgress> = fullTextSearchEngine.progress
    val translationJobs: StateFlow<Map<Long, BookTranslationJobState>> = translationManager.jobs
    val bookAnalysisJobs: StateFlow<Map<Long, BookAnalysisJobState>> = bookAnalysisManager.jobs
    val aiConfig: StateFlow<AiTranslatorConfig> = aiConfigPreferences.config
    val readerSettings: StateFlow<ReaderSettings> = preferences.settings
    val dailyStats: StateFlow<DailyReadingStats> = preferences.dailyStats

    val totalBookCount: StateFlow<Int> = bookDao.observeTotalBookCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val recentBooks: StateFlow<List<BookEntity>> = bookDao.observeRecentBooks(14)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBooks: StateFlow<List<BookEntity>> = bookDao.observeAllBooks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val booksById: StateFlow<Map<Long, BookEntity>> = allBooks
        .map { list -> list.associateBy { it.id } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val collections: StateFlow<List<BookCollectionEntity>> = collectionDao.observeAllCollections()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allCollectionItems: StateFlow<List<BookCollectionItemEntity>> = collectionDao.observeAllItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val collectionItemsByCollection: StateFlow<Map<Long, List<BookCollectionItemEntity>>> = allCollectionItems
        .map { list -> list.groupBy { it.collectionId } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val tasteProfile: StateFlow<LibraryTasteProfileEntity?> = collectionDao.observeTasteProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val externalRatings: StateFlow<List<ExternalBookRatingEntity>> = externalRatingDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val externalRatingsByKey: StateFlow<Map<String, ExternalBookRatingEntity>> = externalRatings
        .map { list -> list.associateBy { it.normalizedKey } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _onlineSearchResults = MutableStateFlow<List<OnlineBookCandidate>>(emptyList())
    val onlineSearchResults: StateFlow<List<OnlineBookCandidate>> = _onlineSearchResults.asStateFlow()

    private val _isSearchingOnline = MutableStateFlow(false)
    val isSearchingOnline: StateFlow<Boolean> = _isSearchingOnline.asStateFlow()

    private val _onlineSearchError = MutableStateFlow<String?>(null)
    val onlineSearchError: StateFlow<String?> = _onlineSearchError.asStateFlow()

    val allQuotes = quoteHighlightDao.observeAllHighlights()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localTasteDna: StateFlow<LocalTasteDna> = combine(
        allBooks,
        allQuotes,
        vocabDao.observeTotalCount(),
        readerSettings,
        externalRatings
    ) { books, quotes, vocabCount, st, extRatings ->
        LibraryCuratorEngine.computeLocalTasteDna(
            allBooks = books,
            quotes = quotes,
            vocabCardsCount = vocabCount,
            estimatedVocabSize = st.estimatedVocabSize,
            externalRatings = extRatings
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LocalTasteDna())

    private val _curatorDraft = MutableStateFlow<CuratedRoadmapDraft?>(null)
    val curatorDraft: StateFlow<CuratedRoadmapDraft?> = _curatorDraft.asStateFlow()

    private val _isCuratingRoadmap = MutableStateFlow(false)
    val isCuratingRoadmap: StateFlow<Boolean> = _isCuratingRoadmap.asStateFlow()

    private val _curatorError = MutableStateFlow<String?>(null)
    val curatorError: StateFlow<String?> = _curatorError.asStateFlow()

    private val _isGeneratingTasteAi = MutableStateFlow(false)
    val isGeneratingTasteAi: StateFlow<Boolean> = _isGeneratingTasteAi.asStateFlow()

    private val _tasteAiError = MutableStateFlow<String?>(null)
    val tasteAiError: StateFlow<String?> = _tasteAiError.asStateFlow()

    val aiTranslatedBooks: StateFlow<List<BookEntity>> = bookDao.observeAiTranslatedBooks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val scanRoots: StateFlow<List<ScanRootEntity>> = scanRootDao.observeRoots()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dueCardsCount: StateFlow<Int> = vocabDao.observeDueCount(System.currentTimeMillis() + 60_000L)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val totalVocabCount: StateFlow<Int> = vocabDao.observeTotalCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // Root Library language filter (applies BEFORE Authors / Series / All books!)
    private val _languageFilter = MutableStateFlow(LibraryLanguageFilter.ALL)
    val languageFilter: StateFlow<LibraryLanguageFilter> = _languageFilter.asStateFlow()

    val languageCounts: StateFlow<List<LanguageBucketCount>> = allBooks
        .map { books ->
            val ru = books.count { it.language.equals("ru", true) }
            val en = books.count { it.language.equals("en", true) }
            val other = books.size - ru - en
            buildList {
                add(LanguageBucketCount(LibraryLanguageFilter.ALL, books.size))
                add(LanguageBucketCount(LibraryLanguageFilter.EN, en))
                add(LanguageBucketCount(LibraryLanguageFilter.RU, ru))
                if (other > 0) add(LanguageBucketCount(LibraryLanguageFilter.OTHER, other))
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedTab = MutableStateFlow(LibraryTab.AUTHORS)
    val selectedTab: StateFlow<LibraryTab> = _selectedTab.asStateFlow()

    private val _selectedShelfStatus = MutableStateFlow(ReadingStatus.READING)
    val selectedShelfStatus: StateFlow<String> = _selectedShelfStatus.asStateFlow()

    private val _bookSort = MutableStateFlow(BookSortOption.TITLE)
    val bookSort: StateFlow<BookSortOption> = _bookSort.asStateFlow()

    private val _authorSort = MutableStateFlow(AuthorSortOption.NAME)
    val authorSort: StateFlow<AuthorSortOption> = _authorSort.asStateFlow()

    private val _seriesSort = MutableStateFlow(SeriesSortOption.NAME)
    val seriesSort: StateFlow<SeriesSortOption> = _seriesSort.asStateFlow()

    private val _sortAscending = MutableStateFlow(true)
    val sortAscending: StateFlow<Boolean> = _sortAscending.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchMode = MutableStateFlow(LibrarySearchMode.TITLE)
    val searchMode: StateFlow<LibrarySearchMode> = _searchMode.asStateFlow()

    val vibeSearchMode: StateFlow<Boolean> = _searchMode
        .map { it == LibrarySearchMode.VIBE }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _foldEditions = MutableStateFlow(true)
    val foldEditions: StateFlow<Boolean> = _foldEditions.asStateFlow()

    private val _sweetSpotOnly = MutableStateFlow(false)
    val sweetSpotOnly: StateFlow<Boolean> = _sweetSpotOnly.asStateFlow()

    val personalVocabModel: StateFlow<PersonalVocabModel> = combine(
        readerSettings,
        allBooks,
        vocabDao.observeAllCards(),
        englishLearningDao.observeAllWordLookups()
    ) { prefs, books, cards, lookups ->
        lexicalCompass.buildPersonalVocabModel(
            baselineVocabSize = prefs.estimatedVocabSize,
            allBooks = books,
            vocabCards = cards,
            wordLookups = lookups
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            PersonalVocabModel(3500, 0, emptySet(), emptySet())
        )

    val compassScores: StateFlow<Map<Long, BookCompassScore>> = combine(
        companionDao.observeAllLexicalProfiles(),
        personalVocabModel
    ) { profiles, vocabModel ->
        val out = HashMap<Long, BookCompassScore>(profiles.size * 2)
        for (p in profiles) {
            out[p.bookId] = lexicalCompass.scoreProfile(p, vocabModel)
        }
        out
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _gridView = MutableStateFlow(true)
    val gridView: StateFlow<Boolean> = _gridView.asStateFlow()

    private val _tonightsPick = MutableStateFlow(TonightsPickState())
    val tonightsPick: StateFlow<TonightsPickState> = _tonightsPick.asStateFlow()

    private val _enrichingBookIds = MutableStateFlow<Set<Long>>(emptySet())
    val enrichingBookIds: StateFlow<Set<Long>> = _enrichingBookIds.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    private val _fetchingSeriesRadar = MutableStateFlow(false)
    val fetchingSeriesRadar: StateFlow<Boolean> = _fetchingSeriesRadar.asStateFlow()

    private val _seriesRadarMessage = MutableStateFlow<String?>(null)
    val seriesRadarMessage: StateFlow<String?> = _seriesRadarMessage.asStateFlow()

    // Series that contain at least one book in the chosen root language.
    // A cross-language series (e.g., RU original + EN translation) appears under BOTH RU and EN!
    val filteredSeries: StateFlow<List<SeriesCatalogItem>> = combine(
        allBooks,
        _languageFilter,
        _seriesSort,
        _sortAscending
    ) { books, lang, sort, asc ->
        val grouped = books
            .filter { !it.seriesName.isNullOrBlank() }
            .groupBy { it.seriesName!! }

        val items = grouped.mapNotNull { (seriesName, seriesBooks) ->
            val matchesLang = lang == LibraryLanguageFilter.ALL || seriesBooks.any { matchesLanguage(it, lang) }
            if (!matchesLang) return@mapNotNull null

            val matchingBookForCover = seriesBooks.firstOrNull { matchesLanguage(it, lang) && !it.coverPath.isNullOrBlank() }
                ?: seriesBooks.firstOrNull { !it.coverPath.isNullOrBlank() }
                ?: seriesBooks.first()
            val tracker = SeriesTrackerEngine.analyzeSeries(seriesName, seriesBooks)

            SeriesCatalogItem(
                seriesName = seriesName,
                authorName = seriesBooks.first().authorNormalized,
                bookCount = seriesBooks.size,
                finishedCount = tracker.finishedCount,
                sampleCoverPath = matchingBookForCover.coverPath,
                sampleColorSeed = matchingBookForCover.coverColorSeed,
                languages = seriesBooks.mapTo(HashSet()) { it.language.lowercase(Locale.ROOT) },
                overallProgress = tracker.overallProgressFraction,
                missingVolumeNumbers = tracker.missingVolumeNumbers,
                missingBadgeLabel = tracker.missingBadgeLabel,
                nextBookActionLabel = tracker.nextBookActionLabel
            )
        }

        val cmp: Comparator<SeriesCatalogItem> = when (sort) {
            SeriesSortOption.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.seriesName }
            SeriesSortOption.AUTHOR -> compareBy<SeriesCatalogItem, String>(String.CASE_INSENSITIVE_ORDER) { it.authorName }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.seriesName }
            SeriesSortOption.BOOK_COUNT -> compareBy<SeriesCatalogItem> { it.bookCount }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.seriesName }
            SeriesSortOption.PROGRESS -> compareBy<SeriesCatalogItem> { it.overallProgress }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.seriesName }
        }
        items.sortedWith(if (asc) cmp else cmp.reversed())
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredAuthors: StateFlow<List<AuthorSummary>> = combine(
        allBooks,
        _languageFilter,
        _authorSort,
        _sortAscending
    ) { books, lang, sort, asc ->
        // Include an author if they have at least one book in the chosen language
        val seriesMatchingLang = books
            .filter { !it.seriesName.isNullOrBlank() && matchesLanguage(it, lang) }
            .mapTo(HashSet()) { it.seriesName!! }

        val grouped = books.groupBy { it.authorNormalized }
        val list = grouped.mapNotNull { (authorName, authorBooks) ->
            val relevantBooks = if (lang == LibraryLanguageFilter.ALL) {
                authorBooks
            } else {
                // Keep books in chosen language PLUS books in cross-language series that touch this language
                authorBooks.filter { b ->
                    matchesLanguage(b, lang) || (b.seriesName != null && b.seriesName in seriesMatchingLang)
                }
            }
            if (relevantBooks.isEmpty()) return@mapNotNull null

            val seriesCount = relevantBooks
                .mapNotNull { it.seriesName?.takeIf { s -> s.isNotBlank() } }
                .distinct()
                .size
            val coverBook = relevantBooks.firstOrNull { matchesLanguage(it, lang) && !it.coverPath.isNullOrBlank() }
                ?: relevantBooks.firstOrNull { !it.coverPath.isNullOrBlank() }
                ?: relevantBooks.first()

            AuthorSummary(
                authorName = authorName,
                sortKey = authorBooks.first().authorSortKey,
                bookCount = relevantBooks.size,
                seriesCount = seriesCount,
                finishedCount = relevantBooks.count { it.readingStatus == ReadingStatus.FINISHED },
                sampleCoverPath = coverBook.coverPath,
                sampleColorSeed = coverBook.coverColorSeed
            )
        }

        val cmp: Comparator<AuthorSummary> = when (sort) {
            AuthorSortOption.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.sortKey }
            AuthorSortOption.BOOK_COUNT -> compareBy<AuthorSummary> { it.bookCount }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.sortKey }
            AuthorSortOption.SERIES_COUNT -> compareBy<AuthorSummary> { it.seriesCount }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.sortKey }
            AuthorSortOption.FINISHED_COUNT -> compareBy<AuthorSummary> { it.finishedCount }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.sortKey }
        }
        list.sortedWith(if (asc) cmp else cmp.reversed())
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredBooks: StateFlow<List<BookEntity>> = combine(
        allBooks,
        _languageFilter,
        _bookSort,
        _sortAscending,
        _sweetSpotOnly,
        compassScores
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        val books = arr[0] as List<BookEntity>
        val lang = arr[1] as LibraryLanguageFilter
        val sort = arr[2] as BookSortOption
        val asc = arr[3] as Boolean
        val sweetOnly = arr[4] as Boolean
        @Suppress("UNCHECKED_CAST")
        val scores = arr[5] as Map<Long, BookCompassScore>

        // Include books in chosen language PLUS cross-language companions inside a series that contains this language
        val seriesMatchingLang = if (lang == LibraryLanguageFilter.ALL) {
            emptySet()
        } else {
            books
                .filter { !it.seriesName.isNullOrBlank() && matchesLanguage(it, lang) }
                .mapTo(HashSet()) { it.seriesName!! }
        }
        var matching = if (lang == LibraryLanguageFilter.ALL) {
            books
        } else {
            books.filter { b ->
                matchesLanguage(b, lang) || (b.seriesName != null && b.seriesName in seriesMatchingLang)
            }
        }
        if (sweetOnly) {
            matching = matching.filter { b ->
                val sc = scores[b.id]
                sc != null && sc.bucket == LexicalBucket.SWEET_SPOT
            }
        }
        sortBookList(matching, sort, asc, scores)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val foldedFilteredBooks: StateFlow<List<FoldedBookEntry>> = combine(
        filteredBooks,
        _foldEditions,
        _languageFilter,
        _bookSort,
        _sortAscending
    ) { books, fold, lang, sort, asc ->
        val entries = if (!fold) {
            books.map { FoldedBookEntry(it, listOf(it)) }
        } else {
            LibraryIntelligence.foldEditions(books, preferredLanguage = lang.code)
        }
        if (sort == BookSortOption.RATING) {
            val cmp = compareBy<FoldedBookEntry> { it.effectiveRating }
                .thenBy { it.effectiveRatedAt }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.primary.title }
            entries.sortedWith(if (asc) cmp else cmp.reversed())
        } else {
            entries
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hygieneReport: StateFlow<LibraryHygieneReport> = allBooks
        .map { books -> LibraryIntelligence.analyzeLibraryHygiene(books) }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            LibraryHygieneReport(emptyList(), emptyList(), emptyList())
        )

    val vibeSearchResults: StateFlow<List<VibeMatch>> = combine(
        allBooks,
        _searchQuery,
        _searchMode,
        _languageFilter,
        externalRatings
    ) { books, query, mode, lang, extRatings ->
        if (mode != LibrarySearchMode.VIBE || query.trim().length < 2) {
            emptyList()
        } else {
            LibraryIntelligence.scoreBooksForVibe(
                books = books,
                query = query,
                languageCode = lang.code,
                scope = ConciergeScope.ALL,
                limit = 25,
                externalRatings = extRatings
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val fullTextSearchResults: StateFlow<List<Pair<BookEntity, FullTextHit>>> = combine(
        _searchQuery,
        _searchMode,
        _languageFilter,
        allBooks,
        fullTextIndexProgress.map { it.indexedBooks }
    ) { query, mode, lang, books, indexedCount ->
        Triple(Triple(query.trim(), mode, lang), books, indexedCount)
    }.flatMapLatest { (params, books, _) ->
        val (query, mode, lang) = params
        if (mode != LibrarySearchMode.FULL_TEXT || query.length < 2) {
            flowOf(emptyList())
        } else {
            flow {
                val hits = fullTextSearchEngine.search(query, limit = 80)
                val byId = books.associateBy { it.id }
                val matched = hits.mapNotNull { hit ->
                    val book = byId[hit.bookId] ?: return@mapNotNull null
                    if (lang == LibraryLanguageFilter.ALL || matchesLanguage(book, lang)) {
                        book to hit
                    } else {
                        null
                    }
                }
                emit(matched)
            }.flowOn(Dispatchers.IO)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            allBooks.collect { books ->
                if (books.isNotEmpty()) {
                    fullTextSearchEngine.refreshStats(books.size)
                }
            }
        }
    }

    val sortedTranslatedBooks: StateFlow<List<BookEntity>> = combine(
        aiTranslatedBooks,
        _bookSort,
        _sortAscending
    ) { books, sort, asc ->
        sortBookList(books, sort, asc)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val shelfBooks: StateFlow<List<BookEntity>> = combine(
        _selectedShelfStatus.flatMapLatest { status -> bookDao.observeBooksByStatus(status) },
        _languageFilter,
        _bookSort,
        _sortAscending
    ) { books, lang, sort, asc ->
        val filtered = if (lang == LibraryLanguageFilter.ALL) books else books.filter { matchesLanguage(it, lang) }
        sortBookList(filtered, sort, asc)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val searchResults: StateFlow<List<BookEntity>> = combine(
        _searchQuery.flatMapLatest { q ->
            val trimmed = q.trim()
            if (trimmed.isEmpty()) {
                flowOf(emptyList())
            } else {
                val fts = MetadataNormalizer.buildFtsQuery(trimmed)
                if (fts.isNotBlank() && trimmed.length >= 2) {
                    bookDao.searchBooksFts(fts).flatMapLatest { ftsHits ->
                        if (ftsHits.isNotEmpty()) flowOf(ftsHits) else bookDao.searchBooksLike(trimmed)
                    }
                } else {
                    bookDao.searchBooksLike(trimmed)
                }
            }
        },
        _languageFilter
    ) { results, lang ->
        if (lang == LibraryLanguageFilter.ALL) results else results.filter { matchesLanguage(it, lang) }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun selectLanguageFilter(filter: LibraryLanguageFilter) {
        _languageFilter.value = filter
    }

    fun selectTab(tab: LibraryTab) {
        _selectedTab.value = tab
    }

    fun selectShelfStatus(status: String) {
        _selectedShelfStatus.value = status
    }

    fun selectBookSort(option: BookSortOption) {
        if (_bookSort.value == option) {
            _sortAscending.value = !_sortAscending.value
        } else {
            _bookSort.value = option
            _sortAscending.value = option in setOf(
                BookSortOption.TITLE,
                BookSortOption.AUTHOR,
                BookSortOption.FORMAT,
                BookSortOption.I_PLUS_1
            )
        }
    }

    fun selectAuthorSort(option: AuthorSortOption) {
        if (_authorSort.value == option) {
            _sortAscending.value = !_sortAscending.value
        } else {
            _authorSort.value = option
            _sortAscending.value = option == AuthorSortOption.NAME
        }
    }

    fun selectSeriesSort(option: SeriesSortOption) {
        if (_seriesSort.value == option) {
            _sortAscending.value = !_sortAscending.value
        } else {
            _seriesSort.value = option
            _sortAscending.value = option in setOf(SeriesSortOption.NAME, SeriesSortOption.AUTHOR)
        }
    }

    fun toggleSortDirection() {
        _sortAscending.value = !_sortAscending.value
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSearchMode(mode: LibrarySearchMode) {
        _searchMode.value = mode
        if (mode == LibrarySearchMode.FULL_TEXT) {
            val books = allBooks.value
            fullTextSearchEngine.refreshStats(books.size)
            val prog = fullTextIndexProgress.value
            if (!prog.isIndexing && prog.indexedBooks < books.count { it.format != com.bookphone.app.data.db.BookFormat.PDF } && books.isNotEmpty()) {
                fullTextSearchEngine.startBackgroundIndex(books, forceRebuild = false)
            }
        }
    }

    fun cycleSearchMode() {
        val next = when (_searchMode.value) {
            LibrarySearchMode.TITLE -> LibrarySearchMode.FULL_TEXT
            LibrarySearchMode.FULL_TEXT -> LibrarySearchMode.VIBE
            LibrarySearchMode.VIBE -> LibrarySearchMode.TITLE
        }
        setSearchMode(next)
    }

    fun setVibeSearchMode(enabled: Boolean) {
        setSearchMode(if (enabled) LibrarySearchMode.VIBE else LibrarySearchMode.TITLE)
    }

    fun startFullTextIndex(forceRebuild: Boolean = false) {
        fullTextSearchEngine.startBackgroundIndex(allBooks.value, forceRebuild = forceRebuild)
    }

    fun cancelFullTextIndex() {
        fullTextSearchEngine.cancelIndexing()
    }

    fun clearFullTextIndex() {
        viewModelScope.launch {
            fullTextSearchEngine.clearIndex()
        }
    }

    fun setFoldEditions(enabled: Boolean) {
        _foldEditions.value = enabled
    }

    fun toggleSweetSpotOnly() {
        val next = !_sweetSpotOnly.value
        _sweetSpotOnly.value = next
        if (next && compassScores.value.isEmpty()) {
            startCompassLibraryScan(forceRescan = false)
        }
    }

    fun startCompassLibraryScan(forceRescan: Boolean = false) {
        lexicalCompass.profileAllEnglishBooks(allBooks.value, forceRescan = forceRescan)
    }

    fun ensureBookProfiled(book: BookEntity) {
        if (!book.language.equals("en", ignoreCase = true)) return
        if (compassScores.value.containsKey(book.id)) return
        viewModelScope.launch {
            lexicalCompass.profileSingleBookNow(book)
        }
    }

    fun setEstimatedVocabSize(wordCount: Int) {
        preferences.update { it.copy(estimatedVocabSize = wordCount.coerceIn(800, 20000)) }
    }

    fun toggleGridView() {
        _gridView.value = !_gridView.value
    }

    fun clearStatusBanner() {
        _statusBannerMessage.value = null
    }

    fun clearSeriesRadarMessage() {
        _seriesRadarMessage.value = null
    }

    fun updateTonightsPickFilters(
        vibe: ReadingVibe = _tonightsPick.value.selectedVibe,
        length: LengthPreference = _tonightsPick.value.selectedLength,
        language: String? = _tonightsPick.value.selectedLanguage,
        scope: ConciergeScope = _tonightsPick.value.selectedScope,
        moodNote: String = _tonightsPick.value.moodNote
    ) {
        val updated = _tonightsPick.value.copy(
            selectedVibe = vibe,
            selectedLength = length,
            selectedLanguage = language,
            selectedScope = scope,
            moodNote = moodNote,
            aiCurated = false
        )
        _tonightsPick.value = updated
        computeLocalTonightsPicks(shuffleOffset = 0)
    }

    fun computeLocalTonightsPicks(shuffleOffset: Int = 0) {
        val state = _tonightsPick.value
        val books = allBooks.value
        val scored = LibraryIntelligence.scoreBooksForVibe(
            books = books,
            query = state.moodNote,
            vibe = state.selectedVibe,
            lengthPreference = state.selectedLength,
            languageCode = state.selectedLanguage,
            scope = state.selectedScope,
            limit = 18,
            externalRatings = externalRatings.value
        )
        val picks = if (shuffleOffset > 0 && scored.size > 3) {
            val rotated = scored.drop(shuffleOffset % scored.size) + scored.take(shuffleOffset % scored.size)
            rotated.take(3)
        } else {
            scored.take(3)
        }
        _tonightsPick.value = state.copy(picks = picks, aiCurated = false)
    }

    fun curateTonightsPicksWithAi() {
        val state = _tonightsPick.value
        val cfg = aiConfig.value
        if (!cfg.isConfigured) {
            computeLocalTonightsPicks(shuffleOffset = 3)
            return
        }
        viewModelScope.launch {
            _tonightsPick.value = _tonightsPick.value.copy(isAiCurating = true)
            val candidates = LibraryIntelligence.scoreBooksForVibe(
                books = allBooks.value,
                query = state.moodNote,
                vibe = state.selectedVibe,
                lengthPreference = state.selectedLength,
                languageCode = state.selectedLanguage,
                scope = state.selectedScope,
                limit = 12,
                externalRatings = externalRatings.value
            )
            val ratingTasteCtx = LibraryCuratorEngine
                .buildRatingTasteProfile(allBooks.value, externalRatings.value)
                .formatPromptBlock(maxLoved = 8, maxDisliked = 5)
            val moodDesc = buildString {
                if (state.selectedVibe != ReadingVibe.ANY) append(state.selectedVibe.label).append(" (${state.selectedVibe.description}). ")
                if (state.selectedLength != LengthPreference.ANY) append("Length: ${state.selectedLength.label}. ")
                if (state.moodNote.isNotBlank()) append(state.moodNote)
            }.trim()
            val aiPicks = LibraryIntelligence.enhanceTonightsPickWithAi(candidates, moodDesc, cfg, ratingTasteCtx)
            _tonightsPick.value = _tonightsPick.value.copy(
                picks = aiPicks,
                isAiCurating = false,
                aiCurated = aiPicks.any { !it.aiPitch.isNullOrBlank() }
            )
        }
    }

    fun observeEditionsForBook(book: BookEntity): Flow<List<BookEntity>> {
        val groupId = book.workGroupId?.takeIf { it.isNotBlank() } ?: LibraryIntelligence.computeWorkGroupId(book)
        return allBooks.map { list ->
            list.filter { candidate ->
                candidate.id == book.id ||
                    candidate.workGroupId == groupId ||
                    LibraryIntelligence.computeWorkGroupId(candidate) == groupId ||
                    candidate.sourceBookId == book.id ||
                    (book.sourceBookId != null && (candidate.id == book.sourceBookId || candidate.sourceBookId == book.sourceBookId))
            }.distinctBy { it.id }
                .sortedWith(compareBy<BookEntity> { LibraryIntelligence.formatRank(it.format) }.thenBy { it.language })
        }
    }

    fun observeSeriesBibliography(seriesName: String, authorName: String): Flow<List<SeriesBibliographyEntity>> {
        val key = LibraryIntelligence.canonicalSeriesKey(seriesName, authorName)
        return companionDao.observeSeriesBibliography(key)
    }

    fun fetchSeriesBibliography(seriesName: String, authorName: String) {
        if (_fetchingSeriesRadar.value) return
        viewModelScope.launch {
            _fetchingSeriesRadar.value = true
            _seriesRadarMessage.value = null
            val res = MetadataEnricher.fetchSeriesBibliography(seriesName, authorName)
            res.onSuccess { entries ->
                val key = LibraryIntelligence.canonicalSeriesKey(seriesName, authorName)
                companionDao.clearSeriesBibliography(key)
                companionDao.upsertSeriesBibliography(entries)
                _seriesRadarMessage.value = "Loaded ${entries.size} titles from ${entries.firstOrNull()?.source ?: "catalog"}"
            }.onFailure { err ->
                _seriesRadarMessage.value = err.message ?: "Unable to fetch full cycle online"
            }
            _fetchingSeriesRadar.value = false
        }
    }

    fun enrichBookMetadataOnline(book: BookEntity) {
        if (book.id in _enrichingBookIds.value) return
        viewModelScope.launch {
            _enrichingBookIds.value = _enrichingBookIds.value + book.id
            _statusBannerMessage.value = null
            val res = MetadataEnricher.enrichBook(app, book)
            res.onSuccess { info ->
                bookDao.enrichBookMetadata(
                    bookId = book.id,
                    annotation = if (book.annotation.length < 40) info.annotation else "",
                    coverPath = if (book.coverPath.isNullOrBlank()) info.coverPath else null,
                    genres = if (book.genres.isBlank()) info.genres else "",
                    year = book.publicationYear ?: info.publicationYear,
                    originalTitle = book.originalTitle ?: info.originalTitle
                )
                _statusBannerMessage.value = "Updated metadata from ${info.source}"
            }.onFailure { err ->
                _statusBannerMessage.value = err.message ?: "No matching online metadata found"
            }
            _enrichingBookIds.value = _enrichingBookIds.value - book.id
        }
    }

    fun mergeDuplicateBook(duplicateId: Long, keepId: Long) {
        if (duplicateId == keepId) return
        viewModelScope.launch(Dispatchers.IO) {
            val dup = bookDao.getBookById(duplicateId) ?: return@launch
            val keep = bookDao.getBookById(keepId) ?: return@launch
            bookDao.migrateBookmarksToBook(duplicateId, keepId)
            bookDao.migrateVocabToBook(duplicateId, keepId)
            if (dup.progressPercent > keep.progressPercent) {
                bookDao.updateReadingProgress(
                    bookId = keepId,
                    progress = dup.progressPercent,
                    chapterIndex = dup.currentChapterIndex,
                    pageIndex = dup.currentPageIndex,
                    charOffset = dup.currentCharOffset,
                    totalChapters = dup.totalChapters,
                    totalPages = dup.totalPages,
                    lastReadAt = maxOf(dup.lastReadAt, keep.lastReadAt),
                    status = dup.readingStatus
                )
            }
            if (dup.userRating > 0 && (keep.userRating == 0 || dup.ratedAt > keep.ratedAt)) {
                bookDao.updateBookRating(
                    bookId = keepId,
                    rating = dup.userRating,
                    note = dup.userReviewNote.ifBlank { keep.userReviewNote },
                    ratedAt = maxOf(dup.ratedAt, keep.ratedAt)
                )
            }
            bookDao.deleteByIds(listOf(duplicateId))
            _statusBannerMessage.value = "Merged duplicate into \"${keep.title}\""
        }
    }

    fun unifyAuthorAliasGroup(group: AuthorAliasGroup) {
        viewModelScope.launch(Dispatchers.IO) {
            val norm = MetadataNormalizer.normalizeAuthor(group.canonicalName)
            for (alias in group.aliases) {
                bookDao.unifyAuthorName(alias, norm.displayName, norm.sortKey)
            }
            _statusBannerMessage.value = "Unified ${group.aliases.size + 1} spellings as ${norm.displayName}"
        }
    }

    fun observeBook(bookId: Long): Flow<BookEntity?> = bookDao.observeBook(bookId)

    fun observeTranslationForBook(sourceBookId: Long): Flow<BookEntity?> =
        bookDao.observeTranslationForBook(sourceBookId)

    fun observeBooksByAuthor(authorName: String): Flow<List<BookEntity>> = bookDao.observeBooksByAuthor(authorName)

    fun observeBooksBySeries(seriesName: String): Flow<List<BookEntity>> = bookDao.observeBooksBySeries(seriesName)

    fun startBookTranslation(
        book: BookEntity,
        style: BookTranslationStyle,
        mode: BookTransformMode = BookTransformMode.RU_TO_EN,
        bilingualInline: Boolean = true
    ) {
        translationManager.startTranslation(book, aiConfig.value, style, mode, bilingualInline)
    }

    fun cancelBookTranslation(sourceBookId: Long) {
        translationManager.cancelTranslation(sourceBookId)
    }

    fun dismissBookTranslationJob(sourceBookId: Long) {
        translationManager.dismissJob(sourceBookId)
    }

    fun updateBookStatus(bookId: Long, status: String) {
        viewModelScope.launch {
            bookDao.updateReadingStatus(bookId, status)
        }
    }

    // ---- v3.2 Personal Book Ratings (Library + Online / External) ----

    fun rateLibraryBook(bookId: Long, rating: Int, note: String? = null) {
        val clamped = rating.coerceIn(0, 5)
        viewModelScope.launch(Dispatchers.IO) {
            val cur = bookDao.getBookById(bookId) ?: return@launch
            val finalNote = if (clamped == 0 && note == null) "" else (note ?: cur.userReviewNote)
            val ts = if (clamped > 0 || finalNote.isNotBlank()) System.currentTimeMillis() else 0L
            bookDao.updateBookRating(bookId, clamped, finalNote.trim(), ts)
        }
    }

    fun rateExternalBook(
        title: String,
        author: String,
        rating: Int,
        reviewNote: String = "",
        year: Int? = null,
        genres: String = "",
        language: String = "unknown",
        coverUrl: String = "",
        source: String = "Online"
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return
        val cleanAuthor = author.trim().ifBlank { "Unknown Author" }
        val key = MetadataEnricher.canonicalExternalKey(cleanTitle, cleanAuthor)
        if (key.isBlank()) return
        val clamped = rating.coerceIn(0, 5)

        viewModelScope.launch(Dispatchers.IO) {
            // If this book is actually in the user's device library, rate the library entry directly
            val matchingLocal = allBooks.value.firstOrNull {
                MetadataEnricher.canonicalExternalKey(it.title, it.authorNormalized) == key
            }
            if (matchingLocal != null) {
                val ts = if (clamped > 0 || reviewNote.isNotBlank()) System.currentTimeMillis() else 0L
                bookDao.updateBookRating(matchingLocal.id, clamped, reviewNote.trim(), ts)
                externalRatingDao.deleteByKey(key)
                return@launch
            }

            if (clamped == 0) {
                externalRatingDao.deleteByKey(key)
                return@launch
            }

            val existing = externalRatingDao.findByKey(key)
            val now = System.currentTimeMillis()
            externalRatingDao.upsert(
                ExternalBookRatingEntity(
                    id = existing?.id ?: 0L,
                    normalizedKey = key,
                    title = cleanTitle,
                    author = cleanAuthor,
                    year = year ?: existing?.year,
                    genres = genres.trim().ifBlank { existing?.genres.orEmpty() },
                    language = language.takeIf { it != "unknown" } ?: existing?.language ?: "unknown",
                    coverUrl = coverUrl.trim().ifBlank { existing?.coverUrl.orEmpty() },
                    source = source.ifBlank { existing?.source ?: "Online" },
                    rating = clamped,
                    reviewNote = reviewNote.trim(),
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
            )
        }
    }

    fun deleteExternalRating(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            externalRatingDao.deleteById(id)
        }
    }

    fun searchBooksOnline(query: String) {
        if (_isSearchingOnline.value) return
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        viewModelScope.launch {
            _isSearchingOnline.value = true
            _onlineSearchError.value = null
            val res = MetadataEnricher.searchBooksOnline(trimmed)
            res.onSuccess { list ->
                _onlineSearchResults.value = list
                if (list.isEmpty()) {
                    _onlineSearchError.value = "No matches found online. You can still add it manually."
                }
            }.onFailure { err ->
                _onlineSearchError.value = err.message ?: "Online search failed"
            }
            _isSearchingOnline.value = false
        }
    }

    fun clearOnlineSearch() {
        _onlineSearchResults.value = emptyList()
        _onlineSearchError.value = null
    }

    fun updateBookMetadata(
        bookId: Long,
        title: String,
        author: String,
        seriesName: String?,
        seriesIndex: Float?,
        language: String
    ) {
        viewModelScope.launch {
            val normAuthor = MetadataNormalizer.normalizeAuthor(author)
            val normSeries = MetadataNormalizer.normalizeSeries(seriesName)
            bookDao.updateBookMetadata(
                bookId = bookId,
                title = title.trim().ifBlank { "Untitled" },
                authorNormalized = normAuthor.displayName,
                authorSortKey = normAuthor.sortKey,
                seriesName = normSeries,
                seriesIndex = seriesIndex,
                language = language
            )
        }
    }

    fun handlePickedTreeUri(uri: Uri) {
        try {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Throwable) {
        }

        val directPath = resolveDirectPathIfAccessible(uri)
        viewModelScope.launch {
            if (directPath != null) {
                scanner.addAndScanDirectFolder(directPath)
            } else {
                scanner.addAndScanTreeUri(uri)
            }
        }
    }

    fun addAndScanDirectPath(path: String) {
        viewModelScope.launch {
            scanner.addAndScanDirectFolder(path)
        }
    }

    fun rescanAll() {
        viewModelScope.launch {
            scanner.rescanAllRoots()
        }
    }

    fun removeScanRoot(rootId: Long) {
        viewModelScope.launch {
            bookDao.deleteByRoot(rootId)
            scanRootDao.deleteById(rootId)
        }
    }

    // ---- v3.0 Full-Book AI Analysis, Collections, AI Library Curator & Taste DNA ----

    fun startFullBookAnalysis(book: BookEntity, forceRebuild: Boolean = false) {
        bookAnalysisManager.startFullBookAnalysis(
            book = book,
            config = aiConfigPreferences.config.value,
            forceRebuild = forceRebuild
        )
    }

    fun cancelFullBookAnalysis(bookId: Long) {
        bookAnalysisManager.cancelAnalysis(bookId)
    }

    fun dismissBookAnalysisJob(bookId: Long) {
        bookAnalysisManager.dismissJob(bookId)
    }

    fun observeBookAnalysisChapterCount(bookId: Long): Flow<Int> =
        companionDao.observeDigests(bookId).map { it.size }

    fun createManualCollection(
        title: String,
        description: String,
        accentKey: String,
        isOrdered: Boolean,
        initialBookId: Long? = null
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val colId = collectionDao.upsertCollection(
                BookCollectionEntity(
                    title = title.trim(),
                    description = description.trim(),
                    accentColorKey = accentKey,
                    isOrderedRoadmap = isOrdered,
                    isAiGenerated = false,
                    createdAt = now,
                    updatedAt = now
                )
            )
            if (initialBookId != null) {
                collectionDao.upsertItem(
                    BookCollectionItemEntity(
                        collectionId = colId,
                        bookId = initialBookId,
                        orderIndex = 0,
                        addedAt = now
                    )
                )
            }
        }
    }

    fun deleteCollection(collectionId: Long) {
        viewModelScope.launch {
            collectionDao.deleteCollectionById(collectionId)
        }
    }

    fun addBookToCollection(collectionId: Long, bookId: Long, rationale: String = "", stepTag: String = "") {
        viewModelScope.launch {
            val existing = collectionDao.getItemsForCollectionSync(collectionId)
            if (existing.any { it.bookId == bookId }) return@launch
            val nextOrder = (existing.maxOfOrNull { it.orderIndex } ?: -1) + 1
            collectionDao.upsertItem(
                BookCollectionItemEntity(
                    collectionId = collectionId,
                    bookId = bookId,
                    orderIndex = nextOrder,
                    stepTag = stepTag,
                    rationale = rationale
                )
            )
            collectionDao.touchCollection(collectionId)
        }
    }

    fun toggleBookInCollection(collectionId: Long, bookId: Long, currentlyMember: Boolean) {
        if (currentlyMember) {
            viewModelScope.launch {
                collectionDao.deleteBookFromCollection(collectionId, bookId)
                collectionDao.touchCollection(collectionId)
            }
        } else {
            addBookToCollection(collectionId, bookId)
        }
    }

    fun removeCollectionItem(collectionId: Long, itemId: Long) {
        viewModelScope.launch {
            collectionDao.deleteItemById(itemId)
            collectionDao.touchCollection(collectionId)
        }
    }

    fun moveCollectionItem(collectionId: Long, itemId: Long, moveUp: Boolean) {
        viewModelScope.launch {
            val items = collectionDao.getItemsForCollectionSync(collectionId).toMutableList()
            val idx = items.indexOfFirst { it.id == itemId }
            if (idx < 0) return@launch
            val targetIdx = if (moveUp) idx - 1 else idx + 1
            if (targetIdx !in items.indices) return@launch
            val tmp = items[idx]
            items[idx] = items[targetIdx]
            items[targetIdx] = tmp
            items.forEachIndexed { newOrd, it ->
                collectionDao.updateItemOrder(it.id, newOrd)
            }
            collectionDao.touchCollection(collectionId)
        }
    }

    fun updateCollectionItemNote(collectionId: Long, itemId: Long, rationale: String, stepTag: String) {
        viewModelScope.launch {
            collectionDao.updateItemNote(itemId, rationale, stepTag)
            collectionDao.touchCollection(collectionId)
        }
    }

    fun generateCuratedRoadmap(
        template: CuratorTemplate?,
        customQuestion: String,
        languageFilter: String?,
        includeMissing: Boolean
    ) {
        if (_isCuratingRoadmap.value) return
        viewModelScope.launch {
            _isCuratingRoadmap.value = true
            _curatorError.value = null
            val res = libraryCurator.curateRoadmap(
                allBooks = allBooks.value,
                externalRatings = externalRatings.value,
                compassScores = compassScores.value,
                quotes = allQuotes.value,
                tasteDna = localTasteDna.value,
                tasteProfile = tasteProfile.value,
                template = template,
                customQuestion = customQuestion,
                languageFilter = languageFilter,
                includeMissingSuggestions = includeMissing,
                config = aiConfigPreferences.config.value
            )
            res.onSuccess { draft ->
                _curatorDraft.value = draft
                _isCuratingRoadmap.value = false
            }.onFailure { err ->
                _curatorError.value = err.message ?: "Could not build roadmap"
                _isCuratingRoadmap.value = false
            }
        }
    }

    fun saveCuratedRoadmap(draft: CuratedRoadmapDraft) {
        viewModelScope.launch {
            libraryCurator.saveRoadmapAsCollection(draft)
            _curatorDraft.value = null
            _curatorError.value = null
        }
    }

    fun clearCuratorDraft() {
        _curatorDraft.value = null
        _curatorError.value = null
    }

    fun generateAiTastePortrait() {
        if (_isGeneratingTasteAi.value) return
        viewModelScope.launch {
            _isGeneratingTasteAi.value = true
            _tasteAiError.value = null
            val res = libraryCurator.generateAiTastePortrait(
                allBooks = allBooks.value,
                externalRatings = externalRatings.value,
                quotes = allQuotes.value,
                dna = localTasteDna.value,
                config = aiConfigPreferences.config.value
            )
            res.onFailure { err ->
                _tasteAiError.value = err.message ?: "Could not generate AI taste portrait"
            }
            _isGeneratingTasteAi.value = false
        }
    }

    fun hasFastFileAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    private fun resolveDirectPathIfAccessible(treeUri: Uri): String? {
        if (!hasFastFileAccess()) return null
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            if (docId.startsWith("primary:", ignoreCase = true)) {
                val rel = docId.substringAfter(':')
                val dir = if (rel.isEmpty()) {
                    Environment.getExternalStorageDirectory()
                } else {
                    File(Environment.getExternalStorageDirectory(), rel)
                }
                if (dir.exists() && dir.isDirectory && dir.canRead()) dir.absolutePath else null
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        fun matchesLanguage(book: BookEntity, filter: LibraryLanguageFilter): Boolean {
            return when (filter) {
                LibraryLanguageFilter.ALL -> true
                LibraryLanguageFilter.RU -> book.language.equals("ru", ignoreCase = true)
                LibraryLanguageFilter.EN -> book.language.equals("en", ignoreCase = true)
                LibraryLanguageFilter.OTHER -> !book.language.equals("ru", ignoreCase = true) &&
                    !book.language.equals("en", ignoreCase = true)
            }
        }

        fun sortBookList(
            books: List<BookEntity>,
            sort: BookSortOption,
            asc: Boolean,
            compassScores: Map<Long, BookCompassScore> = emptyMap()
        ): List<BookEntity> {
            val cmp: Comparator<BookEntity> = when (sort) {
                BookSortOption.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                BookSortOption.AUTHOR -> compareBy<BookEntity, String>(String.CASE_INSENSITIVE_ORDER) { it.authorSortKey }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.seriesName ?: "" }
                    .thenBy { it.seriesIndex ?: Float.MAX_VALUE }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                BookSortOption.RATING -> compareBy<BookEntity> { it.userRating }
                    .thenBy { it.ratedAt }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                BookSortOption.I_PLUS_1 -> compareBy<BookEntity> {
                    compassScores[it.id]?.sweetSpotDistance ?: 999f
                }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                BookSortOption.ADDED_AT -> compareBy<BookEntity> { it.addedAt }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                BookSortOption.LAST_READ -> compareBy<BookEntity> { it.lastReadAt }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                BookSortOption.PROGRESS -> compareBy<BookEntity> { it.progressPercent }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                BookSortOption.FORMAT -> compareBy<BookEntity, String>(String.CASE_INSENSITIVE_ORDER) { it.format }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
            }
            return books.sortedWith(if (asc) cmp else cmp.reversed())
        }
    }
}
