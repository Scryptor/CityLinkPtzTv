package tv.citylink.app.ui.cameras

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import tv.citylink.app.camera.Camera
import tv.citylink.app.camera.CameraListState
import tv.citylink.app.camera.CameraRepository
import tv.citylink.app.data.CameraOptions
import tv.citylink.app.data.CameraPreferences
import java.io.IOException

internal data class CameraTile(val camera: Camera, val number: Int, val favorite: Boolean) {
    val id get() = camera.id
}

internal data class CameraGridState(
    val list: CameraListState = CameraListState.Idle,
    val all: List<CameraTile> = emptyList(),
    val favoritesOnly: Boolean = false,
    val focusedId: String? = null,
    val sound: Boolean = true,
    val audioIds: Set<String> = emptySet(),
    val offline: Set<String> = emptySet(),
    val message: String? = null,
) {
    val favorites = all.filter { it.favorite }
    val visible = if (favoritesOnly) favorites else all
    val index = visible.indexOfFirst { it.id == focusedId }
}

/** Общий для сетки и просмотра. Позицию восстанавливаем по ID даже после пересортировки. */
internal class CameraGridViewModel(
    private val repository: CameraRepository,
    private val preferences: CameraPreferences,
) : ViewModel() {
    private val _state = MutableStateFlow(CameraGridState())
    val state = _state.asStateFlow()
    private var loading: Job? = null
    private var preferredId: String? = null
    private var previousIndex = 0
    private val offlineTimers = mutableMapOf<String, Job>()

    init {
        viewModelScope.launch {
            combine(repository.state, preferences.options, ::snapshot).collect { applySelection(it) }
        }
    }

    private fun snapshot(list: CameraListState, options: CameraOptions): CameraGridState {
        if (preferredId == null) preferredId = options.lastId
        val tiles = (list as? CameraListState.Ready)?.items.orEmpty().mapIndexed { index, camera ->
            CameraTile(camera, index + 1, camera.id in options.favorites)
        }
        val old = _state.value
        if (list !== old.list) {
            offlineTimers.values.forEach { it.cancel() }
            offlineTimers.clear()
        }
        return old.copy(
            list = list, all = tiles, sound = options.sound,
            audioIds = if (list === old.list) old.audioIds else emptySet(),
            offline = if (list === old.list) old.offline else emptySet(),
        )
    }

    private fun applySelection(next: CameraGridState) {
        val items = next.visible
        if (items.isEmpty()) {
            _state.value = next.copy(focusedId = null)
            return
        }
        val index = items.indexOfFirst { it.id == preferredId }.takeIf { it >= 0 }
            ?: previousIndex.coerceIn(items.indices)
        previousIndex = index
        preferredId = items[index].id
        _state.value = next.copy(focusedId = preferredId)
    }

    fun load(force: Boolean = false) {
        val list = repository.state.value
        if (!force && list != CameraListState.Idle) return
        // Смена сети уже сбросила список. Не ждём завершения отменённого запроса.
        if (loading?.isActive == true && list != CameraListState.Idle) return
        loading?.cancel()
        loading = viewModelScope.launch {
            try {
                repository.installationChanged(preferences.getOrCreateId())
                repository.refresh()
            } catch (_: IOException) {
                _state.value = CameraGridState(list = CameraListState.Failed)
            }
        }
    }

    fun showFavorites(only: Boolean) {
        applySelection(_state.value.copy(favoritesOnly = only))
    }

    fun select(id: String) {
        val index = state.value.visible.indexOfFirst { it.id == id }
        if (index < 0) return
        previousIndex = index
        preferredId = id
        _state.value = state.value.copy(focusedId = id)
    }

    fun watched(id: String) {
        select(id)
        save { preferences.setLast(id) }
    }

    suspend fun liveUrl(id: String) = repository.liveUrl(id)

    fun markLive(id: String, hasAudio: Boolean) {
        offlineTimers.remove(id)?.cancel()
        val old = state.value
        _state.value = old.copy(
            audioIds = if (hasAudio) old.audioIds + id else old.audioIds - id,
            offline = old.offline - id,
        )
    }

    fun markOffline(id: String) {
        offlineTimers.remove(id)?.cancel()
        _state.value = state.value.copy(offline = state.value.offline + id, audioIds = state.value.audioIds - id)
        offlineTimers[id] = viewModelScope.launch {
            delay(60_000)
            _state.value = state.value.copy(offline = state.value.offline - id)
            offlineTimers.remove(id)
        }
    }

    fun toggleFavorite(id: String) {
        save { preferences.toggleFavorite(id) }
    }

    private fun save(write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (_: IOException) {
                _state.value = state.value.copy(message = "Не удалось сохранить выбор")
            }
        }
    }

    fun dismissMessage() {
        _state.value = state.value.copy(message = null)
    }
}
