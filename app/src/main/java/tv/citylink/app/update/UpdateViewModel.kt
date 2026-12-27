package tv.citylink.app.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tv.citylink.app.data.Result
import tv.citylink.app.data.UpdateRepository
import tv.citylink.app.data.api.dto.AppVersionDto
import java.io.File

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val version: AppVersionDto) : UpdateState
    data class Downloading(val progress: Float) : UpdateState
    data class Error(val message: String) : UpdateState
}

/** Самообновление: версия с сервера → скачать → проверить sha256 → PackageInstaller. */
class UpdateViewModel(
    private val repo: UpdateRepository,
    private val currentVersion: Int,
    private val now: () -> Long,
    private val lastCheck: suspend () -> Long,
    private val setLastCheck: suspend (Long) -> Unit,
    private val cacheDir: File,
    private val install: suspend (File) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** При старте приложения — не чаще раза в 6 часов. */
    fun checkOnStart() {
        viewModelScope.launch {
            if (now() - lastCheck() < SIX_HOURS) return@launch
            check()
        }
    }

    fun checkNow() {
        viewModelScope.launch { check() }
    }

    private suspend fun check() {
        _state.value = UpdateState.Checking
        _state.value = when (val r = repo.latest()) {
            is Result.Ok -> {
                setLastCheck(now())
                val v = r.value
                if (v != null && v.versionCode > currentVersion) UpdateState.Available(v) else UpdateState.UpToDate
            }
            is Result.Err -> UpdateState.Error(r.message)
        }
    }

    fun download() {
        val v = (_state.value as? UpdateState.Available)?.version ?: return
        viewModelScope.launch {
            _state.value = UpdateState.Downloading(0f)
            val dest = File(cacheDir, "update.apk")
            when (val r = repo.download(v, dest) { p -> _state.value = UpdateState.Downloading(p) }) {
                is Result.Ok -> {
                    install(r.value)
                    _state.value = UpdateState.Available(v)
                }
                is Result.Err -> _state.value = UpdateState.Error(r.message)
            }
        }
    }

    private companion object { const val SIX_HOURS = 6 * 3_600_000L }
}
