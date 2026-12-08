package tv.citylink.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import tv.citylink.app.data.Result
import tv.citylink.app.data.SearchRepository
import tv.citylink.app.data.api.dto.ContentDto

sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data object Empty : SearchUiState
    data class Error(val message: String) : SearchUiState
    data class Results(val items: List<ContentDto>) : SearchUiState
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

    init {
        @OptIn(FlowPreview::class)
        viewModelScope.launch {
            combine(_query, _type) { q, t -> q.trim() to t }
                .debounce(400)
                .distinctUntilChanged()
                .collectLatest { (q, t) ->
                    if (q.length < 2) {
                        _results.value = SearchUiState.Idle
                        return@collectLatest
                    }
                    _results.value = SearchUiState.Loading
                    _results.value = when (val r = repo.search(q, t)) {
                        is Result.Ok -> if (r.value.isEmpty()) SearchUiState.Empty else SearchUiState.Results(r.value)
                        is Result.Err -> SearchUiState.Error(r.message)
                    }
                }
        }
    }

    fun input(ch: Char) { _query.value += ch }

    /** false — запрос пуст, экран должен выполнить Back. */
    fun backspace(): Boolean {
        if (_query.value.isEmpty()) return false
        _query.value = _query.value.dropLast(1)
        return true
    }

    fun clear() { _query.value = "" }
    fun setQuery(q: String) { _query.value = q }
    fun setType(t: String) { _type.value = t }
}
