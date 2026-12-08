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

class SettingsViewModel(
    private val store: SettingsStore,
    private val content: ContentRepository,
    private val clearImages: () -> Unit,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = store.settings
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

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
