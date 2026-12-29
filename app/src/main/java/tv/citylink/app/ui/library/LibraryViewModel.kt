package tv.citylink.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.citylink.app.data.LibraryRepository
import tv.citylink.app.data.LibraryTab
import tv.citylink.app.data.Result
import tv.citylink.app.data.api.dto.ContentDto

data class LibraryUiState(
    val tab: LibraryTab = LibraryTab.ALL,
    val items: List<ContentDto> = emptyList(),
    val counts: Map<LibraryTab, Int> = emptyMap(),
    val loading: Boolean = true,
    val error: String? = null,
    val endReached: Boolean = false,
)

class LibraryViewModel(private val repo: LibraryRepository) : ViewModel() {
    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    var lastFocusKey: String? = null
    private var page = 0
    private var job: Job? = null

    init { reload() }

    fun selectTab(tab: LibraryTab) {
        if (tab == _state.value.tab) return
        _state.update { it.copy(tab = tab) }
        lastFocusKey = null
        reload()
    }

    /** При возобновлении приложения не заменяем прокрученную сетку первой страницей. */
    fun onResume() {
        if (page > 1 && lastFocusKey != null) return
        reload(keepItems = true)
    }

    /**
     * В сетке телефона позицию хранит LazyGridState. При возврате из карточки
     * обновляем загруженные страницы за один раз, иначе сетка успеет прыгнуть к началу.
     */
    internal fun refreshLoadedPages() {
        if (page <= 1) return reload(keepItems = true)
        val depth = page
        val tab = _state.value.tab
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            val rows = mutableListOf<ContentDto>()
            for (number in 1..depth) {
                val result = repo.list(tab, number)
                ensureActive()
                val data = when (result) {
                    is Result.Ok -> result.value
                    is Result.Err -> {
                        _state.update { it.copy(loading = false, error = result.message) }
                        return@launch
                    }
                }
                rows += data.items
                val end = number >= data.pages || data.items.isEmpty()
                if (end || number == depth) {
                    page = number
                    val counts = LibraryTab.entries.associateWith { data.counts[it.countKey] ?: 0 }
                    _state.update { it.copy(items = rows, counts = counts, loading = false, endReached = end) }
                    break
                }
            }
        }
    }

    fun retry() = reload()

    private fun reload(keepItems: Boolean = false) {
        job?.cancel()
        page = 0
        _state.update { it.copy(items = if (keepItems) it.items else emptyList(), loading = true, error = null, endReached = false) }
        job = viewModelScope.launch { loadNext(replace = true) }
    }

    fun loadMore() {
        val s = _state.value
        if (s.loading || s.endReached || s.error != null) return
        _state.update { it.copy(loading = true) }
        job = viewModelScope.launch { loadNext(replace = false) }
    }

    private suspend fun loadNext(replace: Boolean) {
        when (val r = repo.list(_state.value.tab, page + 1)) {
            is Result.Ok -> {
                page++
                val counts = LibraryTab.entries.associateWith { r.value.counts[it.countKey] ?: 0 }
                _state.update {
                    it.copy(
                        items = if (replace) r.value.items else it.items + r.value.items,
                        counts = counts,
                        loading = false,
                        endReached = page >= r.value.pages || r.value.items.isEmpty(),
                    )
                }
            }
            is Result.Err -> _state.update { it.copy(loading = false, error = r.message) }
        }
    }
}
