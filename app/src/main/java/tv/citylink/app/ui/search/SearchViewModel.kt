package tv.citylink.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tv.citylink.app.data.RecentSearch
import tv.citylink.app.data.Result
import tv.citylink.app.data.SearchRepository
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.components.cardKey

sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data object Empty : SearchUiState
    data class Error(val message: String) : SearchUiState
    // В течение debounce на экране ещё старая выдача. При клике сохраняем именно её запрос.
    data class Results(
        val items: List<ContentDto>,
        val query: String,
        val type: String,
        val focusKey: String? = null,
    ) : SearchUiState
}

val SEARCH_TYPES = listOf("" to "Все", "film" to "Фильмы", "series" to "Сериалы", "anime" to "Аниме", "cartoon" to "Мультфильмы")

/** Живой поиск: debounce 400 мс, от 2 символов, устаревшие запросы отменяются. */
class SearchViewModel(private val repo: SearchRepository) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val _type = MutableStateFlow("")
    val type: StateFlow<String> = _type.asStateFlow()
    private val _results = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val results: StateFlow<SearchUiState> = _results.asStateFlow()

    /** Ключ карточки с фокусом — восстановление после возврата с Detail. */
    var lastFocusKey: String? = null
        private set
    var lastRecentKey: String? = null
        private set
    private var searchJob: Job? = null

    private fun search(repeat: RecentSearch? = null) {
        searchJob?.cancel()
        lastFocusKey = null
        lastRecentKey = null
        val q = _query.value.trim()
        val t = _type.value
        if (q.length < 2) {
            _results.value = SearchUiState.Idle
            return
        }
        searchJob = viewModelScope.launch {
            if (repeat == null) delay(400)
            _results.value = SearchUiState.Loading
            val result = repo.search(q, t)
            ensureActive()
            _results.value = when (result) {
                is Result.Err -> SearchUiState.Error(result.message)
                is Result.Ok -> if (result.value.isEmpty()) SearchUiState.Empty else {
                    val target = repeat?.takeIf { lastRecentKey == null }?.let { entry ->
                        result.value.firstOrNull { it.sourceSite == entry.sourceSite && it.sourceId == entry.sourceId }
                            ?: result.value.first()
                    }
                    SearchUiState.Results(result.value, q, t, target?.cardKey())
                }
            }
        }
    }

    fun repeatSearch(entry: RecentSearch) {
        _query.value = entry.query
        _type.value = entry.type
        search(entry)
    }

    fun resultFocused(key: String) {
        lastFocusKey = key
        lastRecentKey = null
        val shown = _results.value as? SearchUiState.Results ?: return
        if (shown.focusKey == key) _results.value = shown.copy(focusKey = null)
    }

    fun recentOpened(entry: RecentSearch) {
        lastFocusKey = null
        lastRecentKey = entry.key
        val shown = _results.value as? SearchUiState.Results ?: return
        if (shown.focusKey != null) _results.value = shown.copy(focusKey = null)
    }

    fun input(ch: Char) = setQuery(_query.value + ch)

    /** false — запрос пуст, экран должен выполнить Back. */
    fun backspace(): Boolean {
        if (_query.value.isEmpty()) return false
        setQuery(_query.value.dropLast(1))
        return true
    }

    fun clear() = setQuery("")

    fun setQuery(q: String) {
        val changed = _query.value.trim() != q.trim()
        _query.value = q
        if (changed) search()
    }

    fun setType(t: String) {
        if (_type.value == t) return
        _type.value = t
        search()
    }
}
