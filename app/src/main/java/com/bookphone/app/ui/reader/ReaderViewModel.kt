package com.bookphone.app.ui.reader

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bookphone.app.BookPhoneApplication
import com.bookphone.app.data.audio.AudioPlaybackState
import com.bookphone.app.data.audio.KokoroModelState
import com.bookphone.app.data.audio.RussianPiperPackState
import com.bookphone.app.data.companion.BookAnalysisJobState
import com.bookphone.app.data.companion.CompanionDigestProgress
import com.bookphone.app.data.companion.MysteryItem
import com.bookphone.app.data.companion.RecapLanguage
import com.bookphone.app.data.companion.RecapScope
import com.bookphone.app.data.db.BookEntity
import com.bookphone.app.data.db.BookFormat
import com.bookphone.app.data.db.BookmarkEntity
import com.bookphone.app.data.db.ChapterDigestEntity
import com.bookphone.app.data.db.CompanionChatMessageEntity
import com.bookphone.app.data.db.LoreEntity
import com.bookphone.app.data.db.ParagraphEditEntity
import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.db.ReaderTheoryEntity
import com.bookphone.app.data.db.ReadingStatus
import com.bookphone.app.data.db.VocabCardEntity
import com.bookphone.app.data.notes.HighlightMarkerColor
import com.bookphone.app.data.parser.BookDocument
import com.bookphone.app.data.parser.BookLoader
import com.bookphone.app.data.parser.DocBlock
import com.bookphone.app.data.parser.PdfPageTextLayer
import com.bookphone.app.data.parser.PdfParser
import com.bookphone.app.data.prefs.ReaderSettings
import com.bookphone.app.ui.notes.QuoteHighlightDraft
import com.bookphone.app.data.translate.ContextualWordMeaning
import com.bookphone.app.data.translate.EnglishAiCoach
import com.bookphone.app.data.translate.EnglishLemmatizer
import com.bookphone.app.data.translate.GrammarBreakdown
import com.bookphone.app.data.translate.MlKitModelState
import com.bookphone.app.data.translate.ParagraphRepairPreset
import com.bookphone.app.data.translate.SimplifyLevel
import com.bookphone.app.data.translate.TranslationResult
import com.bookphone.app.data.translate.WordMemoryEntry
import com.bookphone.app.data.translate.WordMemoryLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class PdfWordSelection(
    val pageIndex: Int,
    val startWordIndex: Int,
    val endWordIndex: Int,
    val layer: PdfPageTextLayer
) {
    val selectedText: String
        get() {
            val s = startWordIndex.coerceIn(0, layer.words.lastIndex)
            val e = endWordIndex.coerceIn(s, layer.words.lastIndex)
            return layer.words.subList(s, e + 1).joinToString(" ") { it.text }
        }

    val contextSentence: String
        get() {
            val w = layer.words.getOrNull(startWordIndex) ?: return ""
            return layer.sentences.getOrNull(w.sentenceIndex).orEmpty()
        }

    val isMultiWord: Boolean
        get() = endWordIndex > startWordIndex

    val canExpandLeft: Boolean
        get() = startWordIndex > 0 && (endWordIndex - startWordIndex) < 9

    val canExpandRight: Boolean
        get() = endWordIndex < layer.words.lastIndex && (endWordIndex - startWordIndex) < 9
}

data class ReaderUiState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val book: BookEntity? = null,
    val document: BookDocument? = null,
    val pdfFile: File? = null,
    val pdfPageCount: Int = 0,
    val pdfReflowMode: Boolean = false,
    val currentChapterIndex: Int = 0,
    val targetCharOffset: Int = 0,
    val currentPageInChapter: Int = 0,
    val totalPagesInChapter: Int = 1,
    val currentPdfPage: Int = 0,
    val nextBookInSeries: BookEntity? = null,
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val showChrome: Boolean = false,
    val oneTapTranslateActive: Boolean = true,
    val activeTextSelection: TappedWordSelection? = null,
    val activePdfSelection: PdfWordSelection? = null,
    val popupAnchorTop: Boolean = false,
    val translationResult: TranslationResult? = null,
    val isCurrentTranslationSaved: Boolean = false,
    val currentWordLookupCount: Int = 0,
    val contextualMeaning: ContextualWordMeaning? = null,
    val previousContextNotes: List<ContextualWordMeaning> = emptyList(),
    val isContextualMeaningLoading: Boolean = false,
    val contextualMeaningError: String? = null,
    val showGrammarSheet: Boolean = false,
    val grammarSentence: String = "",
    val grammarBreakdown: GrammarBreakdown? = null,
    val isGrammarLoading: Boolean = false,
    val grammarError: String? = null,
    val activeFootnoteText: String? = null,
    // v2.0 Pillar #7: "Brain-Tired" Page Simplifier & Offline Peek Original
    val pageSimplifierActive: Boolean = false,
    val simplifyLevel: SimplifyLevel = SimplifyLevel.B1,
    val isSimplifyingPage: Boolean = false,
    val pageSimplifierError: String? = null,
    val simplifiedBlocks: Map<Pair<Int, Int>, String> = emptyMap(), // (chapterIndex, blockIndex) -> simplified text
    val visibleBlockIndices: List<Int> = emptyList(),
    val activeBlockSourceText: String? = null,
    // v2.0 Pillar #8: Zero-Spoiler AI Co-Reader
    val awayDaysPrompt: Int? = null,
    val showCompanionSheet: Boolean = false,
    val recapScope: RecapScope = RecapScope.LAST_CHAPTERS,
    val recapLanguage: RecapLanguage = RecapLanguage.RU,
    val recapText: String? = null,
    val isRecapLoading: Boolean = false,
    val recapError: String? = null,
    val digestProgress: CompanionDigestProgress? = null,
    val chapterDigests: List<ChapterDigestEntity> = emptyList(),
    val loreEntities: List<LoreEntity> = emptyList(),
    val mysteries: List<MysteryItem> = emptyList(),
    val theories: List<ReaderTheoryEntity> = emptyList(),
    val isSubmittingTheory: Boolean = false,
    val chatMessages: List<CompanionChatMessageEntity> = emptyList(),
    val isSendingChat: Boolean = false,
    val chatError: String? = null,
    val matchedLoreForTap: LoreEntity? = null,
    // v2.1 Toggleable Bilingual Press-to-Peek Curtain & Single-Paragraph Repair
    val openCurtainBlocks: Set<Int> = emptySet(),
    val curtainOfflineTranslations: Map<Int, String> = emptyMap(),
    val translatingCurtainBlock: Int? = null,
    val paragraphEdits: Map<Pair<Int, Int>, ParagraphEditEntity> = emptyMap(),
    val activeRepairTarget: ParagraphRepairTarget? = null,
    val isRepairingParagraph: Boolean = false,
    val paragraphRepairError: String? = null,
    // v2.3 Colored Quote Highlights, Margin Notes & Editorial Quote Cards
    val bookHighlights: List<QuoteHighlightEntity> = emptyList(),
    val activeHighlightDraft: QuoteHighlightDraft? = null,
    val activeQuoteCardTarget: QuoteHighlightEntity? = null
)

class ReaderViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as BookPhoneApplication
    private val bookDao = app.database.bookDao()
    private val bookmarkDao = app.database.bookmarkDao()
    private val vocabDao = app.database.vocabDao()
    private val englishLearningDao = app.database.englishLearningDao()
    private val companionDao = app.database.companionDao()
    private val quoteHighlightDao = app.database.quoteHighlightDao()
    private val translationEngine = app.translationEngine
    private val englishAiCoach = app.englishAiCoach
    private val passageSimplifier = app.passageSimplifier
    private val paragraphRepairService = app.paragraphRepairService
    private val spoilerFreeCompanion = app.spoilerFreeCompanion
    private val bookAnalysisManager = app.bookAnalysisManager
    val kokoroModelManager = app.kokoroModelManager
    val russianPiperModelManager = app.russianPiperModelManager
    val immersionAudio = app.immersionAudioController
    val preferences = app.preferences
    val aiConfigPreferences = app.aiConfigPreferences
    val ttsSpeaker = app.ttsSpeaker

    val settings: StateFlow<ReaderSettings> = preferences.settings
    val mlKitModelState: StateFlow<MlKitModelState> = translationEngine.mlKitModelState
    val audioState: StateFlow<AudioPlaybackState> = immersionAudio.state
    val kokoroState: StateFlow<KokoroModelState> = kokoroModelManager.state
    val russianPiperState: StateFlow<RussianPiperPackState> = russianPiperModelManager.state
    val bookAnalysisJobs: StateFlow<Map<Long, BookAnalysisJobState>> = bookAnalysisManager.jobs

    val wordMemoryMap: StateFlow<Map<String, WordMemoryEntry>> = combine(
        englishLearningDao.observeAllWordLookups(),
        vocabDao.observeAllCards()
    ) { lookups, cards ->
        val lookupCounts = HashMap<String, Int>(lookups.size)
        val map = HashMap<String, WordMemoryEntry>(lookups.size + cards.size * 2)
        for (l in lookups) {
            if (l.lookupCount >= 1) {
                val lk = l.lemma.lowercase(Locale.ROOT)
                lookupCounts[lk] = maxOf(lookupCounts[lk] ?: 0, l.lookupCount)
                map[lk] = WordMemoryEntry(WordMemoryLevel.LOOKED_UP, l.lookupCount)
            }
        }
        for (c in cards) {
            val level = if (c.repetitions >= 4 || c.intervalDays >= 21) {
                WordMemoryLevel.MASTERED
            } else {
                WordMemoryLevel.LEARNING
            }
            val w = c.word.trim().lowercase(Locale.ROOT)
            val lem = c.lemma.trim().lowercase(Locale.ROOT)
            val count = maxOf(lookupCounts[w] ?: 0, lookupCounts[lem] ?: 0, 1)
            if (w.isNotEmpty() && !w.contains(' ')) map[w] = WordMemoryEntry(level, count)
            if (lem.isNotEmpty() && !lem.contains(' ')) map[lem] = WordMemoryEntry(level, count)
        }
        map
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _uiState = MutableStateFlow(ReaderUiState())
    val uiState: StateFlow<ReaderUiState> = _uiState.asStateFlow()

    private var saveProgressJob: Job? = null
    private var translateJob: Job? = null
    private var contextAiJob: Job? = null
    private var grammarAiJob: Job? = null
    private var bookmarksJob: Job? = null
    private var highlightsJob: Job? = null
    private var companionLoreJob: Job? = null
    private var companionDigestsJob: Job? = null
    private var companionTheoriesJob: Job? = null
    private var companionChatJob: Job? = null
    private var paragraphEditsJob: Job? = null
    private var simplifyJob: Job? = null
    private var recapJob: Job? = null
    private var digestSyncJob: Job? = null
    private var loadedBookId: Long = -1L

    fun loadBook(bookId: Long, initialChapter: Int = -1, initialCharOffset: Int = -1) {
        if (loadedBookId == bookId && !_uiState.value.isLoading) {
            if (initialChapter >= 0) {
                jumpToChapter(initialChapter, initialCharOffset.coerceAtLeast(0))
            }
            return
        }
        loadedBookId = bookId

        bookmarksJob?.cancel()
        bookmarksJob = viewModelScope.launch {
            bookmarkDao.observeForBook(bookId).collect { list ->
                _uiState.value = _uiState.value.copy(bookmarks = list)
            }
        }
        highlightsJob?.cancel()
        highlightsJob = viewModelScope.launch {
            quoteHighlightDao.observeHighlightsForBook(bookId).collect { list ->
                _uiState.value = _uiState.value.copy(bookHighlights = list)
            }
        }
        companionTheoriesJob?.cancel()
        companionTheoriesJob = viewModelScope.launch {
            companionDao.observeTheories(bookId).collect { list ->
                _uiState.value = _uiState.value.copy(theories = list)
            }
        }
        companionChatJob?.cancel()
        companionChatJob = viewModelScope.launch {
            companionDao.observeChatMessages(bookId).collect { msgs ->
                _uiState.value = _uiState.value.copy(chatMessages = msgs)
            }
        }
        paragraphEditsJob?.cancel()
        paragraphEditsJob = viewModelScope.launch {
            companionDao.observeParagraphEdits(bookId).collect { edits ->
                _uiState.value = _uiState.value.copy(
                    paragraphEdits = edits.associateBy { it.chapterIndex to it.blockIndex }
                )
            }
        }
        companionLoreJob?.cancel()
        companionLoreJob = viewModelScope.launch {
            companionDao.observeLoreUpTo(bookId, 9999).collect { allLore ->
                val maxCh = _uiState.value.currentChapterIndex
                val visibleLore = allLore.filter { it.firstChapter <= maxCh }
                _uiState.value = _uiState.value.copy(
                    loreEntities = visibleLore
                )
                immersionAudio.prepareCastForBook(bookId, visibleLore)
            }
        }
        companionDigestsJob?.cancel()
        companionDigestsJob = viewModelScope.launch {
            companionDao.observeDigests(bookId).collect { allDigests ->
                val maxCh = _uiState.value.currentChapterIndex
                _uiState.value = _uiState.value.copy(
                    chapterDigests = allDigests.filter { it.chapterIndex <= maxCh }
                )
            }
        }

        viewModelScope.launch {
            _uiState.value = ReaderUiState(isLoading = true)
            val book = bookDao.getBookById(bookId)
            if (book == null) {
                _uiState.value = ReaderUiState(isLoading = false, error = "Book not found in library.")
                return@launch
            }

            // Determine next book in same series if available
            val nextInSeries = if (!book.seriesName.isNullOrBlank()) {
                val seriesBooks = bookDao.getBooksBySeriesSync(book.seriesName)
                val myIdx = seriesBooks.indexOfFirst { it.id == book.id }
                if (myIdx >= 0 && myIdx + 1 < seriesBooks.size) seriesBooks[myIdx + 1] else null
            } else {
                null
            }

            val prefsNow = settings.value
            val initialTranslateOn = when {
                book.language.equals("en", ignoreCase = true) && prefsNow.autoEnableTranslateForEnglish -> true
                else -> prefsNow.oneTapTranslateMode
            }

            if (book.format == BookFormat.PDF) {
                val file = BookLoader.resolveReadableFile(app, book)
                if (file == null) {
                    _uiState.value = ReaderUiState(isLoading = false, error = "Unable to open PDF file.")
                    return@launch
                }
                val pageCount = withContext(Dispatchers.IO) { PdfParser.countPagesWithPdfRenderer(file) }
                val startPage = book.currentPageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
                _uiState.value = ReaderUiState(
                    isLoading = false,
                    book = book,
                    pdfFile = file,
                    pdfPageCount = pageCount,
                    currentPdfPage = startPage,
                    nextBookInSeries = nextInSeries,
                    bookmarks = _uiState.value.bookmarks,
                    oneTapTranslateActive = initialTranslateOn
                )
            } else {
                val doc = BookLoader.loadDocument(app, book)
                val requestedCh = if (initialChapter >= 0) initialChapter else book.currentChapterIndex
                val startChapter = requestedCh.coerceIn(0, (doc.chapters.size - 1).coerceAtLeast(0))
                val startOffset = if (initialChapter >= 0 && initialCharOffset >= 0) {
                    initialCharOffset
                } else {
                    book.currentCharOffset.coerceAtLeast(0)
                }
                val daysAway = if (book.lastReadAt > 0L && book.progressPercent > 0.03f && initialChapter < 0) {
                    val diffDays = ((System.currentTimeMillis() - book.lastReadAt) / (24L * 3600_000L)).toInt()
                    if (diffDays >= 3) diffDays else null
                } else {
                    null
                }
                val initialLore = companionDao.getLoreUpToSync(book.id, startChapter).ifEmpty {
                    val localCast = com.bookphone.app.data.companion.SpoilerFreeCompanion
                        .extractLocalHeuristicEntitiesUpTo(book.id, doc, startChapter, startOffset)
                    localCast.forEach { companionDao.upsertLore(it) }
                    companionDao.getLoreUpToSync(book.id, startChapter)
                }
                val initialDigests = companionDao.getDigestsUpTo(book.id, startChapter)
                val initialMysteries = spoilerFreeCompanion.loadOpenMysteriesUpTo(book.id, startChapter)
                immersionAudio.prepareCastForBook(bookId, initialLore)
                _uiState.value = ReaderUiState(
                    isLoading = false,
                    book = book,
                    document = doc,
                    currentChapterIndex = startChapter,
                    targetCharOffset = startOffset,
                    nextBookInSeries = nextInSeries,
                    bookmarks = _uiState.value.bookmarks,
                    oneTapTranslateActive = initialTranslateOn,
                    awayDaysPrompt = daysAway,
                    chapterDigests = initialDigests,
                    loreEntities = initialLore,
                    mysteries = initialMysteries,
                    theories = _uiState.value.theories,
                    chatMessages = _uiState.value.chatMessages,
                    paragraphEdits = _uiState.value.paragraphEdits,
                    bookHighlights = _uiState.value.bookHighlights
                )
            }
        }
    }

    fun togglePdfReflowMode() {
        val state = _uiState.value
        val file = state.pdfFile ?: return
        val book = state.book ?: return
        clearTranslation()
        if (!state.pdfReflowMode && state.document == null) {
            viewModelScope.launch {
                _uiState.value = state.copy(isLoading = true)
                val doc = withContext(Dispatchers.IO) {
                    PdfParser.extractReflowDocument(file, book.title, book.authorNormalized, book.language)
                }
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    document = doc,
                    pdfReflowMode = true,
                    currentChapterIndex = 0,
                    targetCharOffset = 0
                )
            }
        } else {
            _uiState.value = state.copy(pdfReflowMode = !state.pdfReflowMode)
        }
    }

    fun toggleChrome() {
        val st = _uiState.value
        if (st.translationResult != null || st.activeTextSelection != null || st.activePdfSelection != null) {
            clearTranslation()
            return
        }
        _uiState.value = st.copy(showChrome = !st.showChrome)
    }

    fun hideChrome() {
        if (_uiState.value.showChrome) {
            _uiState.value = _uiState.value.copy(showChrome = false)
        }
    }

    fun toggleOneTapTranslate() {
        val next = !_uiState.value.oneTapTranslateActive
        _uiState.value = _uiState.value.copy(oneTapTranslateActive = next)
        preferences.update { it.copy(oneTapTranslateMode = next) }
        if (!next) clearTranslation()
    }

    fun updateVisibleBlocks(blockIndices: List<Int>) {
        if (blockIndices == _uiState.value.visibleBlockIndices) return
        _uiState.value = _uiState.value.copy(visibleBlockIndices = blockIndices)
        if (_uiState.value.pageSimplifierActive) {
            simplifyVisiblePageBlocks()
        }
    }

    fun updateTextPosition(chapterIndex: Int, pageInChapter: Int, totalPagesInChapter: Int, charOffset: Int) {
        val state = _uiState.value
        val doc = state.document ?: return
        val book = state.book ?: return

        val chapterChanged = state.currentChapterIndex != chapterIndex
        _uiState.value = state.copy(
            currentChapterIndex = chapterIndex,
            currentPageInChapter = pageInChapter,
            totalPagesInChapter = totalPagesInChapter.coerceAtLeast(1),
            targetCharOffset = charOffset,
            openCurtainBlocks = if (chapterChanged) emptySet() else state.openCurtainBlocks,
            curtainOfflineTranslations = if (chapterChanged) emptyMap() else state.curtainOfflineTranslations
        )
        if (chapterChanged) {
            refreshCompanionCachesForChapter(book.id, chapterIndex)
        }

        val charsBefore = doc.chapters.take(chapterIndex).sumOf { it.estimatedCharCount }
        val total = doc.totalEstimatedChars.coerceAtLeast(1)
        val progress = ((charsBefore + charOffset).toFloat() / total.toFloat()).coerceIn(0f, 1f)
        scheduleProgressSave(book, progress, chapterIndex, pageInChapter, charOffset, doc.chapters.size, totalPagesInChapter)
    }

    private fun refreshCompanionCachesForChapter(bookId: Long, maxChapter: Int) {
        viewModelScope.launch {
            val lore = companionDao.getLoreUpToSync(bookId, maxChapter)
            val digests = companionDao.getDigestsUpTo(bookId, maxChapter)
            val mysteries = spoilerFreeCompanion.loadOpenMysteriesUpTo(bookId, maxChapter)
            _uiState.value = _uiState.value.copy(
                loreEntities = lore,
                chapterDigests = digests,
                mysteries = mysteries
            )
        }
    }

    fun startFullBookAnalysis(forceRebuild: Boolean = false) {
        val book = _uiState.value.book ?: return
        bookAnalysisManager.startFullBookAnalysis(
            book = book,
            config = aiConfigPreferences.config.value,
            forceRebuild = forceRebuild
        )
    }

    fun cancelFullBookAnalysis() {
        val book = _uiState.value.book ?: return
        bookAnalysisManager.cancelAnalysis(book.id)
    }

    // ---- v2.1 Toggleable Bilingual Press-to-Peek Curtain & Single-Paragraph Repair ----

    fun toggleBilingualPeekMode() {
        val next = !settings.value.bilingualPeekMode
        preferences.update { it.copy(bilingualPeekMode = next) }
        if (!next) {
            _uiState.value = _uiState.value.copy(openCurtainBlocks = emptySet())
        }
    }

    fun toggleBilingualShowAllSubtitles() {
        val next = !settings.value.bilingualShowAllSubtitles
        preferences.update { it.copy(bilingualShowAllSubtitles = next) }
    }

    fun toggleParagraphCurtain(blockIndex: Int) {
        if (blockIndex < 0) return
        val cur = _uiState.value.openCurtainBlocks
        val next = if (blockIndex in cur) cur - blockIndex else cur + blockIndex
        _uiState.value = _uiState.value.copy(openCurtainBlocks = next)
    }

    fun translateCurtainParagraphOffline(blockIndex: Int, paragraphText: String) {
        if (blockIndex < 0 || paragraphText.isBlank()) return
        if (_uiState.value.translatingCurtainBlock == blockIndex) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(translatingCurtainBlock = blockIndex)
            val (translated, _) = translationEngine.translateSentence(paragraphText.take(1200))
            val updated = _uiState.value.curtainOfflineTranslations.toMutableMap()
            updated[blockIndex] = translated?.takeIf { it.isNotBlank() }
                ?: "Download the offline ML Kit model in Settings to translate full paragraphs without an embedded original."
            _uiState.value = _uiState.value.copy(
                curtainOfflineTranslations = updated,
                translatingCurtainBlock = null
            )
        }
    }

    fun openParagraphRepairSheet(blockIndex: Int, currentText: String, sourceText: String?) {
        val st = _uiState.value
        val chIdx = st.currentChapterIndex
        val existingEdit = st.paragraphEdits[chIdx to blockIndex]
        val baseBlock = st.document?.chapters?.getOrNull(chIdx)?.blocks?.getOrNull(blockIndex)
        val rawOriginal = existingEdit?.originalText?.takeIf { it.isNotBlank() }
            ?: when (baseBlock) {
                is DocBlock.Paragraph -> baseBlock.text
                is DocBlock.Quote -> baseBlock.text
                else -> currentText
            }
        _uiState.value = st.copy(
            activeRepairTarget = ParagraphRepairTarget(
                chapterIndex = chIdx,
                blockIndex = blockIndex,
                originalBeforeEdit = rawOriginal,
                currentText = existingEdit?.editedText ?: rawOriginal,
                sourceText = sourceText ?: existingEdit?.sourceText,
                hasSavedEdit = existingEdit != null
            ),
            paragraphRepairError = null
        )
    }

    fun dismissParagraphRepairSheet() {
        _uiState.value = _uiState.value.copy(
            activeRepairTarget = null,
            isRepairingParagraph = false,
            paragraphRepairError = null
        )
    }

    fun repairActiveParagraphWithAi(preset: ParagraphRepairPreset, customInstruction: String) {
        val st = _uiState.value
        val book = st.book ?: return
        val target = st.activeRepairTarget ?: return
        if (st.isRepairingParagraph) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isRepairingParagraph = true, paragraphRepairError = null)
            val res = paragraphRepairService.repairWithAi(
                bookId = book.id,
                chapterIndex = target.chapterIndex,
                blockIndex = target.blockIndex,
                originalBeforeEdit = target.originalBeforeEdit,
                currentText = target.currentText,
                sourceText = target.sourceText,
                preset = preset,
                customInstruction = customInstruction,
                config = aiConfigPreferences.config.value
            )
            res.onSuccess { saved ->
                _uiState.value = _uiState.value.copy(
                    isRepairingParagraph = false,
                    activeRepairTarget = target.copy(
                        currentText = saved.editedText,
                        hasSavedEdit = true
                    ),
                    paragraphRepairError = null
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isRepairingParagraph = false,
                    paragraphRepairError = err.message ?: "Could not refine paragraph"
                )
            }
        }
    }

    fun saveManualParagraphEdit(newText: String) {
        val st = _uiState.value
        val book = st.book ?: return
        val target = st.activeRepairTarget ?: return
        viewModelScope.launch {
            paragraphRepairService.saveManualEdit(
                bookId = book.id,
                chapterIndex = target.chapterIndex,
                blockIndex = target.blockIndex,
                originalBeforeEdit = target.originalBeforeEdit,
                editedText = newText,
                sourceText = target.sourceText
            )
            _uiState.value = _uiState.value.copy(activeRepairTarget = null, paragraphRepairError = null)
        }
    }

    fun restoreActiveParagraphOriginal() {
        val st = _uiState.value
        val book = st.book ?: return
        val target = st.activeRepairTarget ?: return
        viewModelScope.launch {
            paragraphRepairService.restoreOriginal(book.id, target.chapterIndex, target.blockIndex)
            _uiState.value = _uiState.value.copy(activeRepairTarget = null, paragraphRepairError = null)
        }
    }

    // ---- Pillar #7: "Brain-Tired" On-the-Fly Page Simplifier ----

    fun togglePageSimplifier() {
        val st = _uiState.value
        if (st.pageSimplifierActive) {
            simplifyJob?.cancel()
            _uiState.value = st.copy(
                pageSimplifierActive = false,
                isSimplifyingPage = false,
                pageSimplifierError = null
            )
        } else {
            _uiState.value = st.copy(
                pageSimplifierActive = true,
                pageSimplifierError = null
            )
            simplifyVisiblePageBlocks()
        }
    }

    fun setSimplifyLevel(level: SimplifyLevel) {
        _uiState.value = _uiState.value.copy(
            simplifyLevel = level,
            simplifiedBlocks = emptyMap(),
            pageSimplifierError = null
        )
        if (_uiState.value.pageSimplifierActive) {
            simplifyVisiblePageBlocks()
        }
    }

    private fun simplifyVisiblePageBlocks() {
        val st = _uiState.value
        val book = st.book ?: return
        val doc = st.document ?: return
        val chIdx = st.currentChapterIndex
        val chapter = doc.chapters.getOrNull(chIdx) ?: return
        val targets = st.visibleBlockIndices
            .ifEmpty { chapter.blocks.indices.take(5).toList() }
            .filter { idx -> !st.simplifiedBlocks.containsKey(chIdx to idx) }
            .mapNotNull { idx ->
                when (val blk = chapter.blocks.getOrNull(idx)) {
                    is DocBlock.Paragraph -> idx to blk.text
                    is DocBlock.Quote -> idx to blk.text
                    else -> null
                }
            }
        if (targets.isEmpty()) return

        simplifyJob?.cancel()
        simplifyJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSimplifyingPage = true, pageSimplifierError = null)
            val res = passageSimplifier.simplifyBlocks(
                bookId = book.id,
                chapterIndex = chIdx,
                blocks = targets,
                level = _uiState.value.simplifyLevel,
                config = aiConfigPreferences.config.value
            )
            res.onSuccess { map ->
                val merged = _uiState.value.simplifiedBlocks.toMutableMap()
                map.forEach { (bIdx, text) -> merged[chIdx to bIdx] = text }
                _uiState.value = _uiState.value.copy(
                    isSimplifyingPage = false,
                    simplifiedBlocks = merged
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isSimplifyingPage = false,
                    pageSimplifierActive = false,
                    pageSimplifierError = err.message ?: "Could not simplify page"
                )
            }
        }
    }

    fun dismissPageSimplifierError() {
        _uiState.value = _uiState.value.copy(pageSimplifierError = null)
    }

    // ---- Pillar #8: Zero-Spoiler AI Co-Reader ----

    fun dismissAwayBanner() {
        _uiState.value = _uiState.value.copy(awayDaysPrompt = null)
    }

    fun openCompanionSheet(initialAutoRecap: Boolean = false) {
        _uiState.value = _uiState.value.copy(
            showCompanionSheet = true,
            showChrome = false,
            awayDaysPrompt = null
        )
        val st = _uiState.value
        val book = st.book
        if (book != null) {
            refreshCompanionCachesForChapter(book.id, st.currentChapterIndex)
        }
        if (initialAutoRecap && st.recapText.isNullOrBlank()) {
            generateRecap()
        }
    }

    fun dismissCompanionSheet() {
        _uiState.value = _uiState.value.copy(showCompanionSheet = false)
    }

    fun selectRecapScope(scope: RecapScope) {
        _uiState.value = _uiState.value.copy(recapScope = scope, recapText = null, recapError = null)
    }

    fun selectRecapLanguage(lang: RecapLanguage) {
        _uiState.value = _uiState.value.copy(recapLanguage = lang, recapText = null, recapError = null)
    }

    fun syncCompanionDigests() {
        val st = _uiState.value
        val book = st.book ?: return
        val doc = st.document ?: return
        if (digestSyncJob?.isActive == true) return
        digestSyncJob = viewModelScope.launch {
            val res = spoilerFreeCompanion.ensureDigestsUpTo(
                book = book,
                document = doc,
                currentChapterIndex = st.currentChapterIndex,
                currentCharOffset = st.targetCharOffset,
                config = aiConfigPreferences.config.value,
                onProgress = { prog ->
                    _uiState.value = _uiState.value.copy(digestProgress = prog)
                }
            )
            _uiState.value = _uiState.value.copy(digestProgress = null)
            refreshCompanionCachesForChapter(book.id, _uiState.value.currentChapterIndex)
            res.onFailure { err ->
                _uiState.value = _uiState.value.copy(recapError = err.message)
            }
        }
    }

    fun generateRecap() {
        val st = _uiState.value
        val book = st.book ?: return
        val doc = st.document ?: return
        recapJob?.cancel()
        recapJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isRecapLoading = true, recapError = null)
            val res = spoilerFreeCompanion.generateRecap(
                book = book,
                document = doc,
                currentChapterIndex = st.currentChapterIndex,
                currentCharOffset = st.targetCharOffset,
                scope = st.recapScope,
                language = st.recapLanguage,
                config = aiConfigPreferences.config.value
            )
            res.onSuccess { text ->
                _uiState.value = _uiState.value.copy(
                    isRecapLoading = false,
                    recapText = text,
                    recapError = null
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isRecapLoading = false,
                    recapError = err.message ?: "Could not generate catch-up"
                )
            }
        }
    }

    fun submitTheory(theoryText: String) {
        val st = _uiState.value
        val book = st.book ?: return
        val doc = st.document ?: return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSubmittingTheory = true)
            spoilerFreeCompanion.submitReaderTheory(
                book = book,
                document = doc,
                currentChapterIndex = st.currentChapterIndex,
                currentCharOffset = st.targetCharOffset,
                theoryText = theoryText,
                config = aiConfigPreferences.config.value
            )
            _uiState.value = _uiState.value.copy(isSubmittingTheory = false)
        }
    }

    fun deleteTheory(id: Long) {
        viewModelScope.launch { companionDao.deleteTheory(id) }
    }

    // ---- v2.3 Colored Quote Highlights, Margin Notes & Editorial Quote Cards ----

    fun openHighlightEditorForBlock(
        blockIndex: Int,
        paragraphText: String,
        charOffset: Int,
        sentenceOption: String = ""
    ) {
        val st = _uiState.value
        val book = st.book ?: return
        val ch = st.document?.chapters?.getOrNull(st.currentChapterIndex)
        val chTitle = ch?.title.orEmpty().ifBlank { "Chapter ${st.currentChapterIndex + 1}" }
        val existing = st.bookHighlights.firstOrNull {
            it.chapterIndex == st.currentChapterIndex && it.blockIndex == blockIndex
        }
        val cleanPara = paragraphText.trim()
        val cleanSent = sentenceOption.trim()
        val initialText = existing?.quoteText ?: cleanSent.ifBlank { cleanPara }
        if (initialText.isBlank()) return

        _uiState.value = st.copy(
            showChrome = false,
            activeHighlightDraft = QuoteHighlightDraft(
                existingId = existing?.id ?: 0L,
                bookId = book.id,
                bookTitle = book.title,
                bookAuthor = book.authorNormalized,
                chapterIndex = st.currentChapterIndex,
                chapterTitle = chTitle,
                blockIndex = blockIndex,
                charOffset = charOffset.coerceAtLeast(0),
                sentenceOption = cleanSent,
                paragraphOption = cleanPara,
                initialQuoteText = initialText,
                initialNoteText = existing?.noteText.orEmpty(),
                initialColor = HighlightMarkerColor.fromKey(existing?.colorKey),
                initialTags = existing?.tags.orEmpty()
            )
        )
    }

    fun openHighlightEditorFromCurrentSelection() {
        val st = _uiState.value
        val doc = st.document
        val ch = doc?.chapters?.getOrNull(st.currentChapterIndex)
        val sel = st.activeTextSelection
        val res = st.translationResult
        val sentence = sel?.contextSentence?.trim().orEmpty().ifBlank { res?.contextSentence?.trim().orEmpty() }
        val rawBlock = sel?.rawBlockText?.trim().orEmpty().ifBlank { sentence }
        val resolvedBlockIdx = if (ch != null && rawBlock.isNotBlank()) {
            val idTail = sel?.blockId?.substringAfterLast('_')?.toIntOrNull()
            if (idTail != null && idTail in ch.blocks.indices) {
                idTail
            } else {
                ch.blocks.indexOfFirst { blk ->
                    val txt = when (blk) {
                        is DocBlock.Paragraph -> blk.text
                        is DocBlock.Quote -> blk.text
                        else -> ""
                    }
                    txt.contains(sentence.take(32), ignoreCase = true)
                }.takeIf { it >= 0 } ?: (st.visibleBlockIndices.firstOrNull() ?: 0)
            }
        } else {
            st.visibleBlockIndices.firstOrNull() ?: 0
        }
        clearTranslation()
        openHighlightEditorForBlock(
            blockIndex = resolvedBlockIdx,
            paragraphText = rawBlock.ifBlank { sentence },
            charOffset = st.targetCharOffset,
            sentenceOption = sentence
        )
    }

    fun openHighlightEditorForVisibleParagraph() {
        val st = _uiState.value
        val ch = st.document?.chapters?.getOrNull(st.currentChapterIndex) ?: return
        val candidateIdx = st.visibleBlockIndices.firstOrNull { idx ->
            val b = ch.blocks.getOrNull(idx)
            (b is DocBlock.Paragraph && b.text.isNotBlank()) || (b is DocBlock.Quote && b.text.isNotBlank())
        } ?: ch.blocks.indexOfFirst { b ->
            (b is DocBlock.Paragraph && b.text.isNotBlank()) || (b is DocBlock.Quote && b.text.isNotBlank())
        }
        if (candidateIdx < 0) return
        val raw = when (val b = ch.blocks[candidateIdx]) {
            is DocBlock.Paragraph -> b.text
            is DocBlock.Quote -> b.text
            else -> ""
        }
        if (raw.isBlank()) return
        openHighlightEditorForBlock(
            blockIndex = candidateIdx,
            paragraphText = raw,
            charOffset = st.targetCharOffset
        )
    }

    fun editExistingHighlight(entity: QuoteHighlightEntity) {
        _uiState.value = _uiState.value.copy(
            activeHighlightDraft = QuoteHighlightDraft(
                existingId = entity.id,
                bookId = entity.bookId,
                bookTitle = entity.bookTitle,
                bookAuthor = entity.bookAuthor,
                chapterIndex = entity.chapterIndex,
                chapterTitle = entity.chapterTitle,
                blockIndex = entity.blockIndex,
                charOffset = entity.charOffset,
                initialQuoteText = entity.quoteText,
                initialNoteText = entity.noteText,
                initialColor = HighlightMarkerColor.fromKey(entity.colorKey),
                initialTags = entity.tags
            )
        )
    }

    fun saveActiveHighlight(
        quoteText: String,
        noteText: String,
        color: HighlightMarkerColor,
        tags: String
    ) {
        val draft = _uiState.value.activeHighlightDraft ?: return
        val now = System.currentTimeMillis()
        viewModelScope.launch(Dispatchers.IO) {
            val existing = if (draft.existingId > 0L) {
                _uiState.value.bookHighlights.firstOrNull { it.id == draft.existingId }
            } else {
                quoteHighlightDao.findAtBlock(draft.bookId, draft.chapterIndex, draft.blockIndex)
            }
            quoteHighlightDao.upsert(
                QuoteHighlightEntity(
                    id = existing?.id ?: 0L,
                    bookId = draft.bookId,
                    bookTitle = draft.bookTitle,
                    bookAuthor = draft.bookAuthor,
                    chapterIndex = draft.chapterIndex,
                    chapterTitle = draft.chapterTitle,
                    blockIndex = draft.blockIndex,
                    charOffset = draft.charOffset,
                    quoteText = quoteText.trim(),
                    noteText = noteText.trim(),
                    colorKey = color.key,
                    tags = tags.trim(),
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
            )
        }
        _uiState.value = _uiState.value.copy(activeHighlightDraft = null)
    }

    fun deleteHighlight(id: Long) {
        if (id <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            quoteHighlightDao.deleteById(id)
        }
        val curDraft = _uiState.value.activeHighlightDraft
        if (curDraft?.existingId == id) {
            _uiState.value = _uiState.value.copy(activeHighlightDraft = null)
        }
    }

    fun dismissHighlightEditor() {
        _uiState.value = _uiState.value.copy(activeHighlightDraft = null)
    }

    fun openQuoteCardStudio(entity: QuoteHighlightEntity) {
        _uiState.value = _uiState.value.copy(activeQuoteCardTarget = entity)
    }

    fun dismissQuoteCardStudio() {
        _uiState.value = _uiState.value.copy(activeQuoteCardTarget = null)
    }

    fun sendCompanionChat(question: String) {
        val st = _uiState.value
        val book = st.book ?: return
        val doc = st.document ?: return
        if (st.isSendingChat || question.isBlank()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSendingChat = true, chatError = null)
            val res = spoilerFreeCompanion.askBookFreeChat(
                book = book,
                document = doc,
                currentChapterIndex = st.currentChapterIndex,
                currentCharOffset = st.targetCharOffset,
                question = question,
                config = aiConfigPreferences.config.value
            )
            res.onSuccess {
                _uiState.value = _uiState.value.copy(isSendingChat = false, chatError = null)
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isSendingChat = false,
                    chatError = err.message ?: "Unable to answer right now"
                )
            }
        }
    }

    fun clearCompanionChat() {
        val bookId = _uiState.value.book?.id ?: return
        viewModelScope.launch {
            companionDao.clearChatForBook(bookId)
            _uiState.value = _uiState.value.copy(chatError = null)
        }
    }

    // ---- Pillar #11: Offline Neural Immersion Reading ----

    fun startOrToggleImmersionAudio() {
        val doc = _uiState.value.document ?: return
        val st = audioState.value
        if (st.isActive) {
            immersionAudio.togglePlayPause()
        } else {
            val book = _uiState.value.book
            val firstVisibleBlock = _uiState.value.visibleBlockIndices.firstOrNull() ?: 0
            immersionAudio.startFrom(
                bookId = book?.id ?: -1L,
                document = doc,
                chapterIndex = _uiState.value.currentChapterIndex,
                startBlockIndex = firstVisibleBlock,
                wordMemoryProvider = { wordMemoryMap.value.mapValues { it.value.level } },
                loreEntities = _uiState.value.loreEntities,
                bookTitle = book?.title.orEmpty(),
                bookAuthor = book?.authorNormalized.orEmpty(),
                coverPath = book?.coverPath
            )
            _uiState.value = _uiState.value.copy(showChrome = false)
        }
    }

    fun stopAudioIfLeaving() {
        if (audioState.value.isActive) {
            immersionAudio.stop()
        }
    }

    fun updatePdfPage(pageIndex: Int) {
        val state = _uiState.value
        val book = state.book ?: return
        val total = state.pdfPageCount.coerceAtLeast(1)
        val clamped = pageIndex.coerceIn(0, total - 1)
        _uiState.value = state.copy(currentPdfPage = clamped)
        clearTranslation()
        val progress = if (total <= 1) 1f else (clamped.toFloat() / (total - 1).toFloat()).coerceIn(0f, 1f)
        scheduleProgressSave(book, progress, 0, clamped, 0, 0, total)
    }

    fun jumpToChapter(chapterIndex: Int, charOffset: Int = 0) {
        val doc = _uiState.value.document ?: return
        val clamped = chapterIndex.coerceIn(0, (doc.chapters.size - 1).coerceAtLeast(0))
        clearTranslation()
        _uiState.value = _uiState.value.copy(
            currentChapterIndex = clamped,
            currentPageInChapter = 0,
            targetCharOffset = charOffset,
            showChrome = false,
            openCurtainBlocks = emptySet(),
            curtainOfflineTranslations = emptyMap()
        )
    }

    fun jumpToBookFraction(fraction: Float) {
        val state = _uiState.value
        if (state.pdfFile != null && !state.pdfReflowMode) {
            val targetPage = ((state.pdfPageCount - 1).coerceAtLeast(0) * fraction).toInt()
            updatePdfPage(targetPage)
            return
        }
        val doc = state.document ?: return
        val targetTotalChar = (doc.totalEstimatedChars * fraction.coerceIn(0f, 1f)).toInt()
        var acc = 0
        for (ch in doc.chapters) {
            val len = ch.estimatedCharCount
            if (acc + len >= targetTotalChar || ch.index == doc.chapters.lastIndex) {
                val localOffset = (targetTotalChar - acc).coerceIn(0, (len - 1).coerceAtLeast(0))
                jumpToChapter(ch.index, localOffset)
                return
            }
            acc += len
        }
    }

    fun onTextWordTapped(
        blockId: String,
        rawText: String,
        charOffset: Int,
        tapYFraction: Float = 0.4f,
        sourceText: String? = null
    ) {
        val state = _uiState.value
        if (state.activeTextSelection != null || state.activePdfSelection != null || state.translationResult != null) {
            // First tap outside an open popup only closes it instead of translating the next word.
            clearTranslation()
            return
        }
        if (state.showChrome) {
            hideChrome()
            return
        }

        val fresh = TextSelectionHelper.selectWordAtOffset(blockId, rawText, charOffset) ?: run {
            clearTranslation()
            return
        }

        // Auto-duck Immersion Audio immediately when user taps a word to look it up!
        immersionAudio.pauseForLookup()
        _uiState.value = _uiState.value.copy(activeBlockSourceText = sourceText)
        selectAndTranslateText(fresh, anchorTop = tapYFraction >= 0.58f)
    }

    fun onTextPhraseRangeSelected(
        blockId: String,
        rawText: String,
        startOffset: Int,
        endOffset: Int,
        tapYFraction: Float = 0.4f
    ) {
        val startSel = TextSelectionHelper.selectWordAtOffset(blockId, rawText, startOffset) ?: return
        val extended = TextSelectionHelper.extendSelectionToOffset(startSel, blockId, endOffset) ?: startSel
        selectAndTranslateText(extended, anchorTop = tapYFraction >= 0.58f)
    }

    fun expandSelectionLeft() {
        val state = _uiState.value
        state.activeTextSelection?.let { sel ->
            if (sel.canExpandLeft) selectAndTranslateText(TextSelectionHelper.expandLeft(sel), state.popupAnchorTop)
            return
        }
        state.activePdfSelection?.let { sel ->
            if (sel.canExpandLeft) selectAndTranslatePdf(sel.copy(startWordIndex = sel.startWordIndex - 1), state.popupAnchorTop)
        }
    }

    fun expandSelectionRight() {
        val state = _uiState.value
        state.activeTextSelection?.let { sel ->
            if (sel.canExpandRight) selectAndTranslateText(TextSelectionHelper.expandRight(sel), state.popupAnchorTop)
            return
        }
        state.activePdfSelection?.let { sel ->
            if (sel.canExpandRight) selectAndTranslatePdf(sel.copy(endWordIndex = sel.endWordIndex + 1), state.popupAnchorTop)
        }
    }

    fun selectPhrasalSuggestion(phrase: String) {
        val sentence = _uiState.value.translationResult?.contextSentence.orEmpty()
        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            val res = translationEngine.translatePhrase(phrase, sentence)
            applyTranslationResult(res)
        }
    }

    fun onPdfWordTapped(layer: PdfPageTextLayer, wordIndex: Int, tapYFraction: Float = 0.4f) {
        val state = _uiState.value
        if (state.activePdfSelection != null || state.activeTextSelection != null || state.translationResult != null) {
            clearTranslation()
            return
        }
        if (state.showChrome) {
            hideChrome()
            return
        }
        val anchorTop = tapYFraction >= 0.58f
        selectAndTranslatePdf(PdfWordSelection(layer.pageIndex, wordIndex, wordIndex, layer), anchorTop)
    }

    private fun selectAndTranslateText(selection: TappedWordSelection, anchorTop: Boolean) {
        _uiState.value = _uiState.value.copy(
            activeTextSelection = selection,
            activePdfSelection = null,
            popupAnchorTop = anchorTop,
            showChrome = false
        )
        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            val res = if (selection.isMultiWord) {
                translationEngine.translatePhrase(selection.selectedText, selection.contextSentence)
            } else {
                translationEngine.translateSingleWord(
                    rawWord = selection.selectedText,
                    sentenceWords = selection.sentenceTokens,
                    tappedWordIndex = selection.tappedIndexInSentence,
                    contextSentence = selection.contextSentence
                )
            }
            applyTranslationResult(res)
        }
    }

    private fun selectAndTranslatePdf(selection: PdfWordSelection, anchorTop: Boolean) {
        _uiState.value = _uiState.value.copy(
            activePdfSelection = selection,
            activeTextSelection = null,
            popupAnchorTop = anchorTop,
            showChrome = false
        )
        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            val sentence = selection.contextSentence
            val res = if (selection.isMultiWord) {
                translationEngine.translatePhrase(selection.selectedText, sentence)
            } else {
                val sentenceIdx = selection.layer.words[selection.startWordIndex].sentenceIndex
                val sentWords = selection.layer.words.filter { it.sentenceIndex == sentenceIdx }
                val idxInSent = sentWords.indexOfFirst { it.wordIndex == selection.startWordIndex }.coerceAtLeast(0)
                translationEngine.translateSingleWord(
                    rawWord = selection.selectedText,
                    sentenceWords = sentWords.map { it.text },
                    tappedWordIndex = idxInSent,
                    contextSentence = sentence
                )
            }
            applyTranslationResult(res)
        }
    }

    private suspend fun findMatchingVocabCard(res: TranslationResult): VocabCardEntity? {
        val key = res.sourceText.trim().lowercase()
        val exact = if (key.isNotEmpty()) vocabDao.findByWord(key) else null
        if (exact != null) return exact
        val keys = EnglishAiCoach.collectLookupKeys(res.sourceText, res.lemma)
        return if (keys.isNotEmpty()) vocabDao.findByWordOrLemma(keys) else null
    }

    private suspend fun applyTranslationResult(res: TranslationResult) {
        val existingCard = findMatchingVocabCard(res)
        var isSaved = existingCard != null
        val matchedLore = _uiState.value.book?.let { b ->
            spoilerFreeCompanion.findLoreForTap(b.id, res.sourceText, _uiState.value.currentChapterIndex)
        }
        val cleanedSingleToken = res.sourceText.trim()
        val isCharacterTap = !res.isPhrase && cleanedSingleToken.isNotBlank() && (
            matchedLore?.category.equals("CHARACTER", ignoreCase = true) == true ||
                (cleanedSingleToken[0].isUpperCase() &&
                    com.bookphone.app.data.companion.CharacterSemanticPalette.buildCharacterHighlightMap(
                        entities = _uiState.value.loreEntities,
                        maxChapter = _uiState.value.currentChapterIndex,
                        isDark = false
                    ).containsKey(normalizeCharacterTokenKey(cleanedSingleToken)))
        )
        // Tapping a recognized character opens their Zero-Spoiler Lore card without polluting vocabulary lookups.
        val lookupCount = if (!res.isPhrase && !isCharacterTap && cleanedSingleToken.isNotBlank()) {
            preferences.recordWordLookupToday()
            _uiState.value.book?.let { b ->
                val chChars = _uiState.value.document?.chapters?.getOrNull(_uiState.value.currentChapterIndex)?.estimatedCharCount ?: 10000
                passageSimplifier.recordChapterLookup(b.id, _uiState.value.currentChapterIndex, (chChars / 6).coerceAtLeast(250))
            }
            englishAiCoach.recordWordLookup(res.sourceText, res.lemma)
        } else {
            0
        }

        // Auto-hydrate cached contextual meaning & sentence translation in 0ms (zero wasted API tokens!)
        val normCurrentSent = EnglishAiCoach.normalizeSentence(res.contextSentence)
        var cachedContext = englishAiCoach.getCachedContextMeaning(res.sourceText, res.lemma, res.contextSentence)
        val prevNotes = englishAiCoach.getPreviousContextNotesForWord(res.sourceText, res.lemma, res.contextSentence).toMutableList()
        if (existingCard != null && existingCard.contextualTranslation.isNotBlank()) {
            val cardSameSentence = normCurrentSent.isNotBlank() &&
                EnglishAiCoach.normalizeSentence(existingCard.contextSentence).equals(normCurrentSent, ignoreCase = true)
            if (cachedContext == null && cardSameSentence) {
                cachedContext = ContextualWordMeaning(
                    word = res.sourceText.trim(),
                    sentence = res.contextSentence,
                    contextualTranslation = existingCard.contextualTranslation,
                    nuanceExplanation = existingCard.contextualNuance,
                    modelId = "",
                    fromCache = true
                )
            } else if (cachedContext == null && !cardSameSentence) {
                val alreadyListed = prevNotes.any {
                    it.contextualTranslation.equals(existingCard.contextualTranslation, ignoreCase = true)
                }
                if (!alreadyListed) {
                    prevNotes.add(
                        0,
                        ContextualWordMeaning(
                            word = existingCard.displayWord,
                            sentence = existingCard.contextSentence,
                            contextualTranslation = existingCard.contextualTranslation,
                            nuanceExplanation = existingCard.contextualNuance,
                            modelId = "",
                            fromCache = true
                        )
                    )
                }
            }
        }

        val cachedSentenceTr = englishAiCoach.getCachedSentenceTranslation(res.contextSentence)
            ?: existingCard?.takeIf {
                it.sentenceTranslation.isNotBlank() &&
                    normCurrentSent.isNotBlank() &&
                    EnglishAiCoach.normalizeSentence(it.contextSentence).equals(normCurrentSent, ignoreCase = true)
            }?.sentenceTranslation
        val hydratedRes = if (!cachedSentenceTr.isNullOrBlank() && res.sentenceTranslation.isNullOrBlank()) {
            res.copy(sentenceTranslation = cachedSentenceTr)
        } else {
            res
        }

        if (!isSaved && !isCharacterTap && settings.value.autoSaveTranslatedWords &&
            (hydratedRes.bestShortTranslation.isNotBlank() || cachedContext != null)
        ) {
            saveTranslationInternal(hydratedRes, cachedContext)
            isSaved = true
        }
        contextAiJob?.cancel()
        _uiState.value = _uiState.value.copy(
            translationResult = hydratedRes,
            isCurrentTranslationSaved = isSaved,
            currentWordLookupCount = lookupCount,
            contextualMeaning = cachedContext,
            previousContextNotes = prevNotes.take(2),
            isContextualMeaningLoading = false,
            contextualMeaningError = null,
            matchedLoreForTap = matchedLore
        )
    }

    fun explainCurrentWordInContext(forceRefresh: Boolean = false) {
        val res = _uiState.value.translationResult ?: return
        if (res.contextSentence.isBlank() || _uiState.value.isContextualMeaningLoading) return
        contextAiJob?.cancel()
        _uiState.value = _uiState.value.copy(
            isContextualMeaningLoading = true,
            contextualMeaningError = null
        )
        contextAiJob = viewModelScope.launch {
            val result = englishAiCoach.explainWordInContext(
                wordOrPhrase = res.sourceText,
                sentence = res.contextSentence,
                config = aiConfigPreferences.config.value,
                forceRefresh = forceRefresh
            )
            result.onSuccess { meaning ->
                val latestRes = _uiState.value.translationResult ?: res
                val existingCard = findMatchingVocabCard(latestRes)
                if (existingCard != null) {
                    saveTranslationInternal(latestRes, meaning, replaceContext = forceRefresh)
                }
                _uiState.value = _uiState.value.copy(
                    contextualMeaning = meaning,
                    isCurrentTranslationSaved = existingCard != null || _uiState.value.isCurrentTranslationSaved,
                    isContextualMeaningLoading = false,
                    contextualMeaningError = null
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isContextualMeaningLoading = false,
                    contextualMeaningError = err.message ?: "Could not load contextual meaning"
                )
            }
        }
    }

    fun openGrammarAnalysis(forceRefresh: Boolean = false) {
        val sentence = _uiState.value.translationResult?.contextSentence?.trim().orEmpty()
            .ifBlank { _uiState.value.grammarSentence }
        if (sentence.isBlank()) return
        val book = _uiState.value.book

        grammarAiJob?.cancel()
        _uiState.value = _uiState.value.copy(
            showGrammarSheet = true,
            grammarSentence = sentence,
            isGrammarLoading = true,
            grammarError = null,
            grammarBreakdown = if (forceRefresh) null else _uiState.value.grammarBreakdown?.takeIf { it.sentence == sentence }
        )

        grammarAiJob = viewModelScope.launch {
            val result = englishAiCoach.analyzeSentenceGrammar(
                sentence = sentence,
                bookId = book?.id,
                bookTitle = book?.title.orEmpty(),
                config = aiConfigPreferences.config.value,
                forceRefresh = forceRefresh
            )
            result.onSuccess { breakdown ->
                val natTr = breakdown.naturalTranslation.trim()
                if (natTr.isNotBlank()) {
                    englishAiCoach.cacheSentenceTranslation(sentence, natTr, source = "AI_GRAMMAR")
                }
                val curRes = _uiState.value.translationResult
                val sameSentence = curRes != null &&
                    EnglishAiCoach.normalizeSentence(curRes.contextSentence)
                        .equals(EnglishAiCoach.normalizeSentence(sentence), ignoreCase = true)
                val updatedRes = if (sameSentence && natTr.isNotBlank()) {
                    curRes.copy(sentenceTranslation = natTr)
                } else {
                    curRes
                }
                if (updatedRes != null && sameSentence && natTr.isNotBlank()) {
                    val existingCard = findMatchingVocabCard(updatedRes)
                    if (existingCard != null) {
                        saveTranslationInternal(updatedRes, _uiState.value.contextualMeaning)
                    }
                }
                _uiState.value = _uiState.value.copy(
                    translationResult = updatedRes,
                    grammarBreakdown = breakdown,
                    isGrammarLoading = false,
                    grammarError = null
                )
            }.onFailure { err ->
                _uiState.value = _uiState.value.copy(
                    isGrammarLoading = false,
                    grammarError = err.message ?: "Could not analyze sentence"
                )
            }
        }
    }

    fun dismissGrammarSheet() {
        grammarAiJob?.cancel()
        _uiState.value = _uiState.value.copy(
            showGrammarSheet = false,
            isGrammarLoading = false
        )
    }

    fun translateCurrentSentence() {
        val current = _uiState.value.translationResult ?: return
        if (current.contextSentence.isBlank() || current.isTranslatingSentence) return
        _uiState.value = _uiState.value.copy(
            translationResult = current.copy(isTranslatingSentence = true)
        )
        viewModelScope.launch {
            val cached = englishAiCoach.getCachedSentenceTranslation(current.contextSentence)
            val (translated, needsModel) = if (!cached.isNullOrBlank()) {
                cached to false
            } else {
                val resPair = translationEngine.translateSentence(current.contextSentence)
                val freshTr = resPair.first?.trim().orEmpty()
                if (freshTr.isNotBlank()) {
                    englishAiCoach.cacheSentenceTranslation(current.contextSentence, freshTr, source = "MLKIT")
                }
                resPair
            }
            val latest = _uiState.value.translationResult ?: return@launch
            val updatedRes = latest.copy(
                isTranslatingSentence = false,
                sentenceTranslation = translated,
                needsModelDownload = latest.needsModelDownload || needsModel
            )
            if (!translated.isNullOrBlank()) {
                val existingCard = findMatchingVocabCard(updatedRes)
                if (existingCard != null) {
                    saveTranslationInternal(updatedRes, _uiState.value.contextualMeaning)
                }
            }
            _uiState.value = _uiState.value.copy(translationResult = updatedRes)
        }
    }

    fun downloadOfflineModelAndRetry() {
        viewModelScope.launch {
            val ok = translationEngine.downloadOfflineModel(wifiOnly = false)
            if (ok) {
                val state = _uiState.value
                state.activeTextSelection?.let { selectAndTranslateText(it, state.popupAnchorTop) }
                state.activePdfSelection?.let { selectAndTranslatePdf(it, state.popupAnchorTop) }
            }
        }
    }

    fun saveCurrentTranslationToVocab() {
        val res = _uiState.value.translationResult ?: return
        val ctx = _uiState.value.contextualMeaning
        if (res.bestShortTranslation.isBlank() && ctx?.contextualTranslation.isNullOrBlank()) return
        viewModelScope.launch {
            saveTranslationInternal(res, ctx)
            _uiState.value = _uiState.value.copy(isCurrentTranslationSaved = true)
        }
    }

    fun unmarkCurrentWord() {
        val res = _uiState.value.translationResult ?: return
        val keys = EnglishAiCoach.collectLookupKeys(res.sourceText, res.lemma)
        clearTranslation()
        if (keys.isEmpty()) return
        viewModelScope.launch {
            englishLearningDao.deleteWordLookups(keys)
            vocabDao.deleteByWordsOrLemmas(keys)
        }
    }

    private suspend fun saveTranslationInternal(
        res: TranslationResult,
        contextual: ContextualWordMeaning? = null,
        replaceContext: Boolean = false
    ) {
        val key = res.sourceText.trim().lowercase()
        val existing = findMatchingVocabCard(res)
        val book = _uiState.value.book

        val sameSentence = existing != null &&
            res.contextSentence.isNotBlank() &&
            EnglishAiCoach.normalizeSentence(existing.contextSentence)
                .equals(EnglishAiCoach.normalizeSentence(res.contextSentence), ignoreCase = true)

        val baseTranslation = res.bestShortTranslation
            .ifBlank { existing?.translation.orEmpty() }
            .ifBlank { contextual?.contextualTranslation.orEmpty() }

        val mergedCtxTr = if (contextual != null && contextual.contextualTranslation.isNotBlank()) {
            EnglishAiCoach.mergeContextualTranslation(
                existing = existing?.contextualTranslation.orEmpty(),
                incoming = contextual.contextualTranslation,
                replaceExisting = replaceContext || sameSentence
            )
        } else {
            existing?.contextualTranslation.orEmpty()
        }

        val mergedCtxNuance = contextual?.nuanceExplanation?.trim()?.takeIf { it.isNotBlank() }
            ?: existing?.contextualNuance.orEmpty()

        val mergedSentence = when {
            contextual != null && contextual.sentence.isNotBlank() -> contextual.sentence
            res.contextSentence.isNotBlank() -> res.contextSentence
            else -> existing?.contextSentence.orEmpty()
        }

        val mergedSentenceTr = res.sentenceTranslation?.trim()?.takeIf { it.isNotBlank() }
            ?: existing?.sentenceTranslation.orEmpty()

        val card = VocabCardEntity(
            id = existing?.id ?: 0L,
            word = existing?.word?.ifBlank { key } ?: key,
            displayWord = existing?.displayWord?.ifBlank { res.sourceText.trim() } ?: res.sourceText.trim(),
            lemma = res.lemma.ifBlank { existing?.lemma.orEmpty() },
            ipa = res.ipa.ifBlank { existing?.ipa.orEmpty() },
            partOfSpeech = res.bestPartOfSpeech.ifBlank { existing?.partOfSpeech.orEmpty() },
            translation = baseTranslation,
            contextualTranslation = mergedCtxTr,
            contextualNuance = mergedCtxNuance,
            contextSentence = mergedSentence,
            sentenceTranslation = mergedSentenceTr,
            bookId = book?.id ?: existing?.bookId,
            bookTitle = book?.title ?: existing?.bookTitle.orEmpty(),
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            repetitions = existing?.repetitions ?: 0,
            intervalDays = existing?.intervalDays ?: 0,
            easeFactor = existing?.easeFactor ?: 2.5f,
            nextReviewAt = existing?.nextReviewAt ?: System.currentTimeMillis(),
            lastReviewedAt = existing?.lastReviewedAt ?: 0L,
            lapses = existing?.lapses ?: 0
        )
        vocabDao.upsert(card)
    }

    fun clearTranslation() {
        translateJob?.cancel()
        contextAiJob?.cancel()
        _uiState.value = _uiState.value.copy(
            activeTextSelection = null,
            activePdfSelection = null,
            translationResult = null,
            isCurrentTranslationSaved = false,
            currentWordLookupCount = 0,
            contextualMeaning = null,
            previousContextNotes = emptyList(),
            isContextualMeaningLoading = false,
            contextualMeaningError = null,
            matchedLoreForTap = null,
            activeBlockSourceText = null
        )
        // Auto-resume Immersion Audio smoothly from the start of the interrupted sentence!
        immersionAudio.resumeAfterLookup()
    }

    fun openFootnote(refId: String) {
        val note = _uiState.value.document?.footnotes?.get(refId)
            ?: _uiState.value.document?.footnotes?.entries?.firstOrNull { it.key.equals(refId, true) }?.value
            ?: "Footnote text not found."
        _uiState.value = _uiState.value.copy(activeFootnoteText = note)
    }

    fun dismissFootnote() {
        _uiState.value = _uiState.value.copy(activeFootnoteText = null)
    }

    fun addBookmarkAtCurrentPosition(excerpt: String) {
        val state = _uiState.value
        val book = state.book ?: return
        viewModelScope.launch {
            bookmarkDao.insert(
                BookmarkEntity(
                    bookId = book.id,
                    chapterIndex = state.currentChapterIndex,
                    charOffset = state.targetCharOffset,
                    pageIndex = if (state.pdfFile != null && !state.pdfReflowMode) state.currentPdfPage else state.currentPageInChapter,
                    excerpt = excerpt.take(140)
                )
            )
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { bookmarkDao.deleteById(id) }
    }

    fun rateCurrentBook(rating: Int) {
        val book = _uiState.value.book ?: return
        val clamped = rating.coerceIn(0, 5)
        val ts = if (clamped > 0 || book.userReviewNote.isNotBlank()) System.currentTimeMillis() else 0L
        val updated = book.copy(userRating = clamped, ratedAt = ts)
        _uiState.value = _uiState.value.copy(book = updated)
        viewModelScope.launch(Dispatchers.IO) {
            bookDao.updateBookRating(book.id, clamped, updated.userReviewNote, ts)
        }
    }

    private fun scheduleProgressSave(
        book: BookEntity,
        progress: Float,
        chapterIndex: Int,
        pageIndex: Int,
        charOffset: Int,
        totalChapters: Int,
        totalPages: Int
    ) {
        saveProgressJob?.cancel()
        saveProgressJob = viewModelScope.launch {
            delay(450)
            val status = when {
                progress >= 0.98f -> ReadingStatus.FINISHED
                progress > 0.005f || pageIndex > 0 || chapterIndex > 0 -> ReadingStatus.READING
                else -> book.readingStatus
            }
            bookDao.updateReadingProgress(
                bookId = book.id,
                progress = progress,
                chapterIndex = chapterIndex,
                pageIndex = pageIndex,
                charOffset = charOffset,
                totalChapters = totalChapters,
                totalPages = totalPages,
                lastReadAt = System.currentTimeMillis(),
                status = status
            )
        }
    }
}
