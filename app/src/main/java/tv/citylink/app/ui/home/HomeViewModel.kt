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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tv.citylink.app.data.CatalogFilter
import tv.citylink.app.data.CatalogRepository
import tv.citylink.app.data.CatalogSection
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.Result
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.getOrNull

internal val HOME_SECTIONS = listOf(CatalogSection.CINEMA, CatalogSection.WEEK)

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
    private val catalog: CatalogRepository? = null,
) : ViewModel() {
    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Loading)
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    private val _picks = MutableStateFlow<Map<CatalogSection, List<ContentDto>>>(emptyMap())
    val picks = _picks.asStateFlow()

    private val nextPickPage = mutableMapOf<CatalogSection, Int>()
    private val pendingPicks = mutableSetOf<CatalogSection>()

    fun loadMorePicks(section: CatalogSection) {
        requestPicks(section, nextPickPage[section] ?: return)
    }

    private fun requestPicks(section: CatalogSection, page: Int) {
        val repo = catalog ?: return
        if (!pendingPicks.add(section)) return
        viewModelScope.launch {
            try {
                val batch = repo.page(CatalogFilter(section = section), page).getOrNull() ?: return@launch
                val previous = _picks.value[section].orEmpty()
                if (page == 1 && batch.items == previous.take(batch.items.size)) return@launch
                val prefix = if (page == 1) emptyList() else previous
                val items = (prefix + batch.items).distinctBy { it.sourceSite to it.sourceId }
                if (batch.isLastPage || items.size == prefix.size) nextPickPage.remove(section)
                else nextPickPage[section] = page + 1
                if (items.isEmpty()) return@launch
                _picks.update { it + (section to items) }
                if (_state.value is HomeUiState.Empty || _state.value is HomeUiState.Error) {
                    _state.value = HomeUiState.Ready(emptyList(), emptyList(), emptyList())
                    _hero.value = batch.items.first()
                }
            } finally {
                pendingPicks.remove(section)
            }
        }
    }

    private fun loadPicks() {
        if (catalog?.hasSections != true) return
        for (section in HOME_SECTIONS) {
            // Не переставляем карточки под пультом, пока пользователь листает эту подборку.
            if (lastFocusKey?.startsWith("${section.key}/") != true) requestPicks(section, 1)
        }
    }

    private val focused = MutableStateFlow<ContentDto?>(null)
    private val _hero = MutableStateFlow<ContentDto?>(null)

    /** Тайтл для hero-зоны: следует за фокусом с задержкой 300 мс (без дёрганья картинок). */
    val hero: StateFlow<ContentDto?> = _hero.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Ключ карточки, на которой был фокус — восстановление после возврата с Detail. */
    var lastFocusKey: String? = null

    private var stale = false
    private val feedLock = Mutex()
    private var updatesPage = 1
    private var updatesEnd = false
    private var loadingMore = false

    init {
        viewModelScope.launch { watch.events.collect { stale = true } }
        viewModelScope.launch { content.dataChanged.collect { onDataChanged() } }
        @OptIn(FlowPreview::class)
        viewModelScope.launch { focused.debounce(300).collect { if (it != null) _hero.value = it } }
        load()
        loadPicks()
    }

    fun retry() {
        load()
        loadPicks()
    }

    private fun load() {
        _state.value = HomeUiState.Loading
        updatesPage = 1
        updatesEnd = false
        viewModelScope.launch {
            val c = async { watch.continueWatching() }
            val u = async { content.updates(1) }
            val h = async { watch.history() }
            val results = listOf(c.await(), u.await(), h.await())
            if (results.all { it is Result.Err } && _picks.value.isEmpty()) {
                _state.value = HomeUiState.Error((results.first() as Result.Err).message)
                return@launch
            }
            val ready = HomeUiState.Ready(
                continueItems = results[0].getOrNull().orEmpty(),
                updates = results[1].getOrNull().orEmpty(),
                history = results[2].getOrNull().orEmpty(),
            )
            _state.value = if (ready.continueItems.isEmpty() && ready.updates.isEmpty() && ready.history.isEmpty() && _picks.value.isEmpty()) {
                HomeUiState.Empty
            } else ready
            if (_hero.value == null) {
                _hero.value = ready.continueItems.firstOrNull() ?: ready.updates.firstOrNull()
                    ?: ready.history.firstOrNull() ?: HOME_SECTIONS.firstNotNullOfOrNull { _picks.value[it]?.firstOrNull() }
            }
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

    /** Синхронизация закончила порцию. Сохраняем глубину прокрутки при смене ленты. */
    private fun onDataChanged() {
        loadPicks()
        when (_state.value) {
            HomeUiState.Loading -> Unit
            HomeUiState.Empty, is HomeUiState.Error -> load()
            is HomeUiState.Ready -> viewModelScope.launch {
                val c = async { watch.continueWatching() }
                val h = async { watch.history() }
                feedLock.withLock {
                    val local = catalog?.hasSections == true
                    val pages = if (local) updatesPage else 1
                    val fresh = (1..pages).flatMap { content.updates(it).getOrNull() ?: return@withLock }
                    updatesEnd = false
                    _state.update { state ->
                        if (state !is HomeUiState.Ready) return@update state
                        // На сервере читаем только первую страницу. Локально заменяем все открытые.
                        val items = if (local) fresh else fresh + state.updates
                        state.copy(updates = items.distinctBy { it.id })
                    }
                }
                val cont = c.await().getOrNull()
                val hist = h.await().getOrNull()
                _state.update { s ->
                    if (s is HomeUiState.Ready) s.copy(continueItems = cont ?: s.continueItems, history = hist ?: s.history) else s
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
            try {
                feedLock.withLock {
                    val items = content.updates(updatesPage + 1).getOrNull() ?: return@withLock
                    updatesEnd = items.isEmpty()
                    if (!updatesEnd) {
                        updatesPage++
                        _state.update { s ->
                            if (s is HomeUiState.Ready) s.copy(updates = (s.updates + items).distinctBy { it.id }) else s
                        }
                    }
                }
            } finally {
                loadingMore = false
            }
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
