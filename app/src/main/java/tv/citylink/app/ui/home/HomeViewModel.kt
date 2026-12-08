package tv.citylink.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.Result
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.getOrNull

sealed interface HomeUiState {
    data object Loading : HomeUiState
    data object Empty : HomeUiState
    data class Error(val message: String) : HomeUiState
    data class Ready(
        val continueItems: List<ContentDto>,
        val updates: List<ContentDto>,
        val history: List<ContentDto>,
    ) : HomeUiState
}

class HomeViewModel(
    private val watch: WatchRepository,
    private val content: ContentRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val focused = MutableStateFlow<ContentDto?>(null)
    private val _hero = MutableStateFlow<ContentDto?>(null)

    /** Тайтл для hero-зоны: следует за фокусом с задержкой 300 мс (без дёрганья картинок). */
    val hero: StateFlow<ContentDto?> = _hero.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Ключ карточки, на которой был фокус — восстановление после возврата с Detail. */
    var lastFocusKey: String? = null

    private var stale = false
    private var updatesPage = 1
    private var updatesEnd = false
    private var loadingMore = false

    init {
        viewModelScope.launch { watch.events.collect { stale = true } }
        viewModelScope.launch { content.dataChanged.collect { onDataChanged() } }
        @OptIn(FlowPreview::class)
        viewModelScope.launch { focused.debounce(300).collect { if (it != null) _hero.value = it } }
        load()
    }

    fun retry() = load()

    private fun load() {
        _state.value = HomeUiState.Loading
        updatesPage = 1
        updatesEnd = false
        viewModelScope.launch {
            val c = async { watch.continueWatching() }
            val u = async { content.updates(1) }
            val h = async { watch.history() }
            val results = listOf(c.await(), u.await(), h.await())
            if (results.all { it is Result.Err }) {
                _state.value = HomeUiState.Error((results.first() as Result.Err).message)
                return@launch
            }
            val ready = HomeUiState.Ready(
                continueItems = results[0].getOrNull().orEmpty(),
                updates = results[1].getOrNull().orEmpty(),
                history = results[2].getOrNull().orEmpty(),
            )
            _state.value = if (ready.continueItems.isEmpty() && ready.updates.isEmpty() && ready.history.isEmpty()) {
                HomeUiState.Empty
            } else ready
            if (_hero.value == null) _hero.value = (ready.continueItems + ready.updates).firstOrNull()
        }
    }

    /** Возврат на экран: после просмотра обновить «Продолжить» и «Недавно просмотренные». */
    fun onResume() {
        if (!stale) return
        stale = false
        viewModelScope.launch {
            val c = async { watch.continueWatching() }
            val h = async { watch.history() }
            val cont = c.await().getOrNull()
            val hist = h.await().getOrNull()
            _state.update { s ->
                if (s is HomeUiState.Ready) s.copy(continueItems = cont ?: s.continueItems, history = hist ?: s.history) else s
            }
        }
    }

    /**
     * Фоновая синхронизация закончила порцию. Пустой/ошибочный экран — загрузить заново;
     * готовый — подмешать свежие «Обновления» в начало, не теряя догруженные страницы и фокус.
     */
    private fun onDataChanged() {
        when (_state.value) {
            HomeUiState.Loading -> Unit
            HomeUiState.Empty, is HomeUiState.Error -> load()
            is HomeUiState.Ready -> viewModelScope.launch {
                val c = async { watch.continueWatching() }
                val u = async { content.updates(1) }
                val h = async { watch.history() }
                val cont = c.await().getOrNull()
                val fresh = u.await().getOrNull()
                val hist = h.await().getOrNull()
                _state.update { s ->
                    if (s !is HomeUiState.Ready) s
                    else s.copy(
                        continueItems = cont ?: s.continueItems,
                        updates = fresh?.let { f ->
                            val ids = f.mapTo(HashSet()) { it.id }
                            f + s.updates.filterNot { it.id in ids }
                        } ?: s.updates,
                        history = hist ?: s.history,
                    )
                }
            }
        }
    }

    fun onFocus(item: ContentDto, key: String) {
        lastFocusKey = key
        focused.value = item
    }

    fun loadMoreUpdates() {
        if (loadingMore || updatesEnd || _state.value !is HomeUiState.Ready) return
        loadingMore = true
        viewModelScope.launch {
            when (val r = content.updates(updatesPage + 1)) {
                is Result.Ok -> {
                    if (r.value.isEmpty()) updatesEnd = true
                    else {
                        updatesPage++
                        _state.update { s -> if (s is HomeUiState.Ready) s.copy(updates = s.updates + r.value) else s }
                    }
                }
                is Result.Err -> Unit
            }
            loadingMore = false
        }
    }

    fun dismiss(contentId: Int) {
        viewModelScope.launch {
            if (watch.dismiss(contentId) is Result.Ok) {
                _state.update { s ->
                    if (s is HomeUiState.Ready) s.copy(continueItems = s.continueItems.filterNot { it.id == contentId }) else s
                }
            }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            _message.value = when (val r = content.syncNow()) {
                is Result.Ok -> if (r.value) "Синхронизация запущена" else "Синхронизация уже идёт"
                is Result.Err -> r.message
            }
        }
    }

    fun clearMessage() { _message.value = null }
}
