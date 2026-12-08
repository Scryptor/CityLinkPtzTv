package tv.citylink.app.ui.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.citylink.app.data.CatalogFilter
import tv.citylink.app.data.CatalogRepository
import tv.citylink.app.data.Result
import tv.citylink.app.data.api.dto.ContentDto

data class CatalogUiState(
    val items: List<ContentDto> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val endReached: Boolean = false,
    val panelOpen: Boolean = false,
    val activeCount: Int = 0,
)

/** Фильтры панели (жанр, год, рейтинг, качество) — для бейджа «Фильтры (N)». */
fun CatalogFilter.activeCount(): Int =
    listOf(genres.isNotEmpty(), yearFrom > 0 || yearTo > 0, kpFrom > 0, quality.isNotEmpty()).count { it }

class CatalogViewModel(private val repo: CatalogRepository) : ViewModel() {
    private val _filter = MutableStateFlow(CatalogFilter())
    val filter: StateFlow<CatalogFilter> = _filter.asStateFlow()
    private val _state = MutableStateFlow(CatalogUiState())
    val state: StateFlow<CatalogUiState> = _state.asStateFlow()

    var lastFocusKey: String? = null
    private var page = 0
    private var job: Job? = null

    init { reload() }

    /** Смена фильтра: сброс на стр. 1, текущая загрузка отменяется. */
    fun update(transform: (CatalogFilter) -> CatalogFilter) {
        val f = transform(_filter.value)
        if (f == _filter.value) return
        _filter.value = f
        lastFocusKey = null
        reload()
    }

    fun retry() = reload()

    private fun reload() {
        job?.cancel()
        page = 0
        _state.update { it.copy(items = emptyList(), loading = true, error = null, endReached = false, activeCount = _filter.value.activeCount()) }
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
        when (val r = repo.page(f, page + 1)) {
            is Result.Ok -> {
                page++
                val end = r.value.isLastPage || r.value.items.isEmpty()
                _state.update { it.copy(items = it.items + r.value.items, loading = false, endReached = end) }
            }
            is Result.Err -> _state.update { it.copy(loading = false, error = if (it.items.isEmpty()) r.message else null, endReached = it.items.isNotEmpty()) }
        }
    }

    fun togglePanel() = _state.update { it.copy(panelOpen = !it.panelOpen) }
    fun closePanel() = _state.update { it.copy(panelOpen = false) }
}
