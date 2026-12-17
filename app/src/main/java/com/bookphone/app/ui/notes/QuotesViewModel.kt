package com.bookphone.app.ui.notes

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bookphone.app.BookPhoneApplication
import com.bookphone.app.data.db.QuoteHighlightEntity
import com.bookphone.app.data.notes.HighlightMarkerColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class QuotesViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BookPhoneApplication
    private val dao = app.database.quoteHighlightDao()

    val allHighlights: StateFlow<List<QuoteHighlightEntity>> = dao.observeAllHighlights()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalCount: StateFlow<Int> = dao.observeTotalCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _colorFilter = MutableStateFlow<HighlightMarkerColor?>(null)
    val colorFilter: StateFlow<HighlightMarkerColor?> = _colorFilter.asStateFlow()

    private val _onlyWithNotes = MutableStateFlow(false)
    val onlyWithNotes: StateFlow<Boolean> = _onlyWithNotes.asStateFlow()

    private val _bookFilterId = MutableStateFlow<Long?>(null)
    val bookFilterId: StateFlow<Long?> = _bookFilterId.asStateFlow()

    val filteredHighlights: StateFlow<List<QuoteHighlightEntity>> = combine(
        allHighlights,
        _searchQuery,
        _colorFilter,
        _onlyWithNotes,
        _bookFilterId
    ) { list, query, color, withNotes, bookId ->
        val q = query.trim().lowercase()
        list.filter { item ->
            if (color != null && !item.colorKey.equals(color.key, ignoreCase = true)) return@filter false
            if (withNotes && item.noteText.isBlank()) return@filter false
            if (bookId != null && item.bookId != bookId) return@filter false
            if (q.isNotEmpty()) {
                val matched = item.quoteText.lowercase().contains(q) ||
                    item.noteText.lowercase().contains(q) ||
                    item.bookTitle.lowercase().contains(q) ||
                    item.bookAuthor.lowercase().contains(q) ||
                    item.tags.lowercase().contains(q) ||
                    item.chapterTitle.lowercase().contains(q)
                if (!matched) return@filter false
            }
            true
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun updateSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun selectColorFilter(color: HighlightMarkerColor?) {
        _colorFilter.value = if (_colorFilter.value == color) null else color
    }

    fun toggleOnlyWithNotes() {
        _onlyWithNotes.value = !_onlyWithNotes.value
    }

    fun selectBookFilter(bookId: Long?) {
        _bookFilterId.value = if (_bookFilterId.value == bookId) null else bookId
    }

    fun updateHighlight(
        existing: QuoteHighlightEntity,
        quoteText: String,
        noteText: String,
        color: HighlightMarkerColor,
        tags: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.upsert(
                existing.copy(
                    quoteText = quoteText.trim(),
                    noteText = noteText.trim(),
                    colorKey = color.key,
                    tags = tags.trim(),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun deleteHighlight(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.deleteById(id)
        }
    }
}
