package tv.citylink.app.ui.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.citylink.app.data.CatalogFilter
import tv.citylink.app.data.CatalogRepository
import tv.citylink.app.data.CatalogSection
import tv.citylink.app.data.Result
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.components.cardKey

data class CatalogUiState(
    val items: List<ContentDto> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val endReached: Boolean = false,
    val panelOpen: Boolean = false,
    val total: Int? = null,
    val activeCount: Int = 0,
    val genres: List<Pair<Int, String>> = CatalogFilters.GENRES,
)

/** Количество условий отбора, независимо от типа, подборки и порядка. */
fun CatalogFilter.activeCount(): Int = listOf(
    hasGenreFilter, country != 0, yearFrom > 0 || yearTo > 0, kpFrom > 0 || kpTo > 0, quality.isNotEmpty(),
).count { it }

class CatalogViewModel(private val repo: CatalogRepository) : ViewModel() {
    private val _filter = MutableStateFlow(CatalogFilter())
    val filter: StateFlow<CatalogFilter> = _filter.asStateFlow()
    private val _state = MutableStateFlow(CatalogUiState())
    val state: StateFlow<CatalogUiState> = _state.asStateFlow()

    var lastFocusKey: String? = null
    private var page = 0
    // Учитываем и скрытые фильмы, чтобы отличить отфильтрованную страницу от повтора.
    private val seenKeys = mutableSetOf<String>()
    private var job: Job? = null
    private var genreJob: Job? = null
    val hasSections: Boolean get() = repo.hasSections

    init { reload() }

    /** Смена фильтра: сброс на стр. 1, текущая загрузка отменяется. */
    fun update(transform: (CatalogFilter) -> CatalogFilter) {
        val old = _filter.value
        var f = transform(old)
        if (!f.section.supports(f.type)) f = f.copy(section = CatalogSection.CATALOG)
        if (f == old) return
        if (old.type != f.type) {
            if (hasSections && f.genres == old.genres && f.excludedGenres == old.excludedGenres) {
                f = f.clearGenres()
            }
            genreJob?.cancel()
            _state.update { it.copy(genres = CatalogFilters.GENRES) }
        }
        _filter.value = f
        if (old.type != f.type && _state.value.panelOpen) loadGenres(f.type)
        lastFocusKey = null
        reload()
    }

    fun selectSection(section: CatalogSection) = update {
        if (section == it.section) it else it.copy(section = section, sorting = "", ascending = false)
    }

    fun resetFilters() = update { CatalogFilter(type = it.type) }

    private fun loadGenres(type: String) {
        if (!repo.hasSections) return
        genreJob?.cancel()
        genreJob = viewModelScope.launch {
            val options = repo.genres(type)
            if (options.isNotEmpty() && type == _filter.value.type) _state.update { it.copy(genres = options) }
        }
    }

    internal fun onNetworkLost() {
        if (!_state.value.loading) return
        job?.cancel()
        _state.update { it.copy(loading = false, error = "Нет подключения к сети") }
    }

    fun retry() {
        _state.update { it.copy(error = null) }
        loadMore()
    }

    private fun reload() {
        job?.cancel()
        page = 0
        seenKeys.clear()
        _state.update {
            it.copy(items = emptyList(), loading = true, total = null, error = null,
                endReached = false, activeCount = _filter.value.activeCount())
        }
        job = viewModelScope.launch { loadNext() }
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.endReached || s.error != null) return
        _state.update { it.copy(loading = true) }
        job = viewModelScope.launch { loadNext() }
    }

    private suspend fun loadNext() {
        val f = _filter.value
        val target = _state.value.items.size + PAGE_SIZE
        do {
            val result = repo.page(f, page + 1)
            currentCoroutineContext().ensureActive()
            val source = when (result) {
                is Result.Ok -> result.value
                is Result.Err -> {
                    _state.update { it.copy(loading = false, error = result.message) }
                    return
                }
            }
            page++
            val fresh = source.items.filter { seenKeys.add(it.cardKey()) }
            val visible = if (f.excludedGenres.isEmpty()) fresh else fresh.filter { item ->
                item.genres.none { it.id in f.excludedGenres }
            }
            val items = _state.value.items + visible
            val end = source.isLastPage || fresh.isEmpty() ||
                (source.pages > 0 && page >= source.pages) || (source.total > 0 && seenKeys.size >= source.total)
            // Сразу показываем найденное. При исключениях порция может занять несколько страниц источника.
            val refill = !end && f.excludedGenres.isNotEmpty() && items.size < target
            val total = when {
                f.excludedGenres.isEmpty() -> source.total.takeIf { it > 0 } ?: _state.value.total ?: items.size.takeIf { end }
                end -> items.size
                else -> (_state.value.total ?: repo.cachedExcludedCount(f)?.let { source.total - it })
                    ?.takeIf { it >= items.size && source.total > 0 }
            }
            _state.update { it.copy(items = items, total = total, loading = refill, endReached = end) }
        } while (refill)
    }

    fun togglePanel() {
        _state.update { it.copy(panelOpen = !it.panelOpen) }
        if (_state.value.panelOpen) loadGenres(_filter.value.type)
    }
    fun closePanel() = _state.update { it.copy(panelOpen = false) }

    private companion object { const val PAGE_SIZE = 20 }
}
