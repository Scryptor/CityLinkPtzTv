package tv.citylink.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tv.citylink.app.data.AppSettings
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.Result
import tv.citylink.app.data.SettingsStore
import java.io.IOException

internal enum class CameraIdChange { Idle, Confirm, Saving }

class SettingsViewModel(
    private val store: SettingsStore,
    private val content: ContentRepository,
    private val clearImages: () -> Unit,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = store.settings
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    internal val cameraOptions = store.cameras.options
    private val _cameraIdChange = MutableStateFlow(CameraIdChange.Idle)
    internal val cameraIdChange = _cameraIdChange.asStateFlow()

    fun requestCameraIdChange() {
        _cameraIdChange.compareAndSet(CameraIdChange.Idle, CameraIdChange.Confirm)
    }

    fun cancelCameraIdChange() {
        _cameraIdChange.compareAndSet(CameraIdChange.Confirm, CameraIdChange.Idle)
    }

    fun confirmCameraIdChange() {
        if (!_cameraIdChange.compareAndSet(CameraIdChange.Confirm, CameraIdChange.Saving)) return
        viewModelScope.launch {
            try {
                store.cameras.regenerateId()
                _message.value = "Создан новый идентификатор"
            } catch (_: IOException) {
                _message.value = "Не удалось сохранить идентификатор. Повторите попытку"
            } finally {
                _cameraIdChange.value = CameraIdChange.Idle
            }
        }
    }

    fun setCameraSound(enabled: Boolean) {
        viewModelScope.launch {
            try {
                store.cameras.setSound(enabled)
            } catch (_: IOException) {
                _message.value = "Не удалось сохранить настройку звука"
            }
        }
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { store.update(transform) }
    }

    fun clearImageCache() {
        clearImages()
        _message.value = "Кеш картинок очищен"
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
