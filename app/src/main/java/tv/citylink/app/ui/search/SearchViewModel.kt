package tv.citylink.app.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tv.citylink.app.data.RecentSearch
import tv.citylink.app.data.Result
import tv.citylink.app.data.SearchPage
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
        val next: Map<String, Int> = emptyMap(),
        val loadingMore: Boolean = false,
        val moreError: String? = null,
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
            val first = repo.search(q, t)
            val result = if (repeat != null && first is Result.Ok) Result.Ok(restorePoster(first.value, repeat)) else first
            ensureActive()
            _results.value = when (result) {
                is Result.Err -> SearchUiState.Error(result.message)
                is Result.Ok -> if (result.value.items.isEmpty()) SearchUiState.Empty else {
                    val target = repeat?.takeIf { lastRecentKey == null }?.let { entry ->
                        result.value.items.firstOrNull { it.sourceSite == entry.sourceSite && it.sourceId == entry.sourceId }
                            ?: result.value.items.first()
                    }
                    SearchUiState.Results(result.value.items, q, t, target?.cardKey(), result.value.next)
                }
            }
        }
    }

    /** Повтор запроса из истории: ищем выбранный постер только в его разделе.
     * Ограничиваем ожидание, если тайтл уже исчез или у запроса сотни страниц. */
    private suspend fun restorePoster(first: SearchPage, entry: RecentSearch): SearchPage {
        var shown = first
        withTimeoutOrNull(1_500) {
            repeat(2) {
                if (shown.items.any { it.sourceSite == entry.sourceSite && it.sourceId == entry.sourceId }) return@withTimeoutOrNull
                val page = shown.next[entry.sourceSite] ?: return@withTimeoutOrNull
                if (page < 2) return@withTimeoutOrNull
                val more = repo.search(entry.query.trim(), entry.type, mapOf(entry.sourceSite to page))
                if (more !is Result.Ok) return@withTimeoutOrNull
                shown = SearchPage(
                    (shown.items + more.value.items).distinctBy { it.cardKey() },
                    (shown.next - entry.sourceSite) + more.value.next,
                )
            }
        }
        return shown
    }

    internal fun onNetworkLost() {
        val state = _results.value
        val message = "Нет подключения к сети"
        val interrupted = when (state) {
            SearchUiState.Loading -> SearchUiState.Error(message)
            is SearchUiState.Results -> when {
                !state.loadingMore -> return
                // Пока идёт задержка ввода, на экране ещё может быть старая выдача.
                state.query != _query.value.trim() || state.type != _type.value -> SearchUiState.Error(message)
                else -> state.copy(loadingMore = false, moreError = message)
            }
            else -> return
        }
        searchJob?.cancel()
        _results.value = interrupted
    }

    fun retry() = search()

    fun repeatSearch(entry: RecentSearch) {
        _query.value = entry.query
        _type.value = entry.type
        search(entry)
    }

    /** При смене запроса это задание отменяется вместе с обычным поиском. */
    fun loadMore() {
        val shown = _results.value as? SearchUiState.Results ?: return
        if (shown.next.isEmpty() || shown.loadingMore || searchJob?.isActive == true) return
        if (shown.query != _query.value.trim() || shown.type != _type.value) return
        _results.value = shown.copy(loadingMore = true, moreError = null)
        searchJob = viewModelScope.launch {
            val result = repo.search(shown.query, shown.type, shown.next)
            ensureActive()
            _results.update { state ->
                if (state !is SearchUiState.Results || state.query != shown.query || state.type != shown.type) {
                    return@update state
                }
                when (result) {
                    is Result.Err -> state.copy(loadingMore = false, moreError = result.message)
                    is Result.Ok -> {
                        val items = (state.items + result.value.items).distinctBy { it.cardKey() }
                        state.copy(items = items, loadingMore = false, next = result.value.next)
                    }
                }
            }
        }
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
