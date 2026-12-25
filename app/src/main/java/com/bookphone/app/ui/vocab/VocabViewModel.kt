package com.bookphone.app.ui.vocab

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bookphone.app.BookPhoneApplication
import com.bookphone.app.data.db.VocabCardEntity
import com.bookphone.app.data.db.WordLookupEntity
import com.bookphone.app.data.prefs.DailyReadingStats
import com.bookphone.app.data.srs.AnkiExporter
import com.bookphone.app.data.srs.ReviewGrade
import com.bookphone.app.data.srs.Sm2Scheduler
import com.bookphone.app.data.translate.EnglishAiCoach
import com.bookphone.app.data.translate.GrammarBreakdown
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReviewSessionState(
    val queue: List<VocabCardEntity> = emptyList(),
    val currentIndex: Int = 0,
    val showAnswer: Boolean = false,
    val completedCount: Int = 0,
    val isFinished: Boolean = false
) {
    val currentCard: VocabCardEntity?
        get() = queue.getOrNull(currentIndex)
}

class VocabViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BookPhoneApplication
    private val vocabDao = app.database.vocabDao()
    private val englishLearningDao = app.database.englishLearningDao()
    val ttsSpeaker = app.ttsSpeaker
    val dailyStats: StateFlow<DailyReadingStats> = app.preferences.dailyStats

    val allCards: StateFlow<List<VocabCardEntity>> = vocabDao.observeAllCards()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val underlinedLookups: StateFlow<List<WordLookupEntity>> = combine(
        englishLearningDao.observeAllWordLookups(),
        allCards
    ) { lookups, cards ->
        val savedKeys = HashSet<String>(cards.size * 2)
        for (c in cards) {
            val w = c.word.trim().lowercase()
            if (w.isNotEmpty()) savedKeys += w
            val lem = c.lemma.trim().lowercase()
            if (lem.isNotEmpty()) savedKeys += lem
        }
        lookups.filter { item ->
            val lem = item.lemma.trim().lowercase()
            val disp = item.displayWord.trim().lowercase()
            item.lookupCount >= 1 &&
                lem.length >= 3 &&
                lem !in EnglishAiCoach.PASSIVE_UNDERLINE_STOPWORDS &&
                disp !in EnglishAiCoach.PASSIVE_UNDERLINE_STOPWORDS &&
                lem !in savedKeys &&
                disp !in savedKeys
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedGrammarAnalyses: StateFlow<List<GrammarBreakdown>> = englishLearningDao
        .observeAllGrammarAnalyses()
        .map { list -> list.map { EnglishAiCoach.entityToBreakdown(it, fromCache = true) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cachedContextByWord: StateFlow<Map<String, String>> = englishLearningDao
        .observeAllContextMeanings()
        .map { list ->
            val out = LinkedHashMap<String, String>()
            for (item in list) {
                val tr = item.contextualTranslation.trim()
                if (tr.isBlank()) continue
                val keys = EnglishAiCoach.collectLookupKeys(item.word, "")
                for (k in keys) {
                    if (k !in out) out[k] = tr
                }
            }
            out
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun deleteGrammarAnalysis(sentenceHash: String) {
        viewModelScope.launch { englishLearningDao.deleteGrammarAnalysis(sentenceHash) }
    }

    val dueCount: StateFlow<Int> = vocabDao.observeDueCount(System.currentTimeMillis() + 60_000L)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedBookFilter = MutableStateFlow<String?>(null)
    val selectedBookFilter: StateFlow<String?> = _selectedBookFilter.asStateFlow()

    val filteredCards: StateFlow<List<VocabCardEntity>> = combine(
        allCards,
        _searchQuery,
        _selectedBookFilter
    ) { cards, query, bookFilter ->
        val q = query.trim().lowercase()
        cards.filter { card ->
            val matchesBook = bookFilter == null || card.bookTitle == bookFilter
            val matchesQuery = q.isEmpty() ||
                card.displayWord.lowercase().contains(q) ||
                card.translation.lowercase().contains(q) ||
                card.contextualTranslation.lowercase().contains(q) ||
                card.contextualNuance.lowercase().contains(q) ||
                card.contextSentence.lowercase().contains(q) ||
                card.sentenceTranslation.lowercase().contains(q)
            matchesBook && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _reviewSession = MutableStateFlow(ReviewSessionState())
    val reviewSession: StateFlow<ReviewSessionState> = _reviewSession.asStateFlow()

    fun updateSearch(query: String) {
        _searchQuery.value = query
    }

    fun selectBookFilter(bookTitle: String?) {
        _selectedBookFilter.value = if (_selectedBookFilter.value == bookTitle) null else bookTitle
    }

    fun deleteCard(id: Long) {
        viewModelScope.launch {
            val card = vocabDao.findById(id)
            vocabDao.deleteById(id)
            if (card != null) {
                val keys = EnglishAiCoach.collectLookupKeys(card.displayWord, card.lemma)
                if (keys.isNotEmpty()) {
                    englishLearningDao.deleteWordLookups(keys)
                }
            }
        }
    }

    fun deleteUnderlinedLookup(item: WordLookupEntity) {
        viewModelScope.launch {
            val keys = EnglishAiCoach.collectLookupKeys(item.displayWord, item.lemma)
            if (keys.isNotEmpty()) {
                englishLearningDao.deleteWordLookups(keys)
            } else {
                englishLearningDao.deleteWordLookup(item.lemma)
            }
        }
    }

    fun clearAllUnderlinedLookups() {
        viewModelScope.launch {
            englishLearningDao.clearAllWordLookups()
        }
    }

    fun startReviewSession(
        practiceAllIfNoneDue: Boolean = true,
        bookTitleFilter: String? = _selectedBookFilter.value
    ) {
        viewModelScope.launch {
            val dueAll = vocabDao.getDueCardsSync(System.currentTimeMillis(), limit = 60)
            val due = if (bookTitleFilter.isNullOrBlank()) dueAll else dueAll.filter { it.bookTitle == bookTitleFilter }
            val queue = if (due.isNotEmpty()) {
                due.take(40)
            } else if (practiceAllIfNoneDue) {
                val all = vocabDao.getAllCardsSync()
                val scoped = if (bookTitleFilter.isNullOrBlank()) all else all.filter { it.bookTitle == bookTitleFilter }
                scoped.take(25)
            } else {
                emptyList()
            }
            _reviewSession.value = ReviewSessionState(
                queue = queue,
                currentIndex = 0,
                showAnswer = false,
                completedCount = 0,
                isFinished = queue.isEmpty()
            )
        }
    }

    fun revealAnswer() {
        _reviewSession.value = _reviewSession.value.copy(showAnswer = true)
    }

    fun submitGrade(grade: ReviewGrade) {
        val state = _reviewSession.value
        val card = state.currentCard ?: return
        val updated = Sm2Scheduler.schedule(card, grade)

        app.preferences.recordCardReviewedToday()
        viewModelScope.launch {
            vocabDao.update(updated)
        }

        val nextQueue = state.queue.toMutableList()
        if (grade == ReviewGrade.AGAIN) {
            // Re-queue failed card a few slots later inside this session
            val insertAt = minOf(state.currentIndex + 3, nextQueue.size)
            nextQueue.add(insertAt, updated)
        }
        val nextIdx = state.currentIndex + 1
        _reviewSession.value = state.copy(
            queue = nextQueue,
            currentIndex = nextIdx,
            showAnswer = false,
            completedCount = state.completedCount + if (grade != ReviewGrade.AGAIN) 1 else 0,
            isFinished = nextIdx >= nextQueue.size
        )
    }

    suspend fun exportAnkiFile(): Uri? = withContext(Dispatchers.IO) {
        val cards = vocabDao.getAllCardsSync()
        if (cards.isEmpty()) return@withContext null
        AnkiExporter.writeExportFile(app, cards).second
    }
}
