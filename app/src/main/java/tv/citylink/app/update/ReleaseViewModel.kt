package tv.citylink.app.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tv.citylink.app.data.AppSettings
import java.io.File

internal sealed interface ReleaseState {
    data object Idle : ReleaseState
    data object Checking : ReleaseState
    data object Current : ReleaseState
    data class Error(val message: String, val fromDialog: Boolean) : ReleaseState
    enum class Display { NOW, WHEN_READY, LATER }
    data class Offer(
        val release: Release,
        val ready: Boolean = false,
        val display: Display = Display.NOW,
        val progress: Int? = null,
        val installing: Boolean = false,
    ) : ReleaseState {
        val prompt: Boolean get() = display == Display.NOW
    }
}

/** Общая для главной и настроек проверка. Установщик вызывается только по явному действию. */
internal class ReleaseViewModel(
    private val source: ReleaseSource,
    private val settings: suspend () -> AppSettings,
    private val startInstaller: suspend (File) -> Unit,
) : ViewModel() {
    private val mutable = MutableStateFlow<ReleaseState>(ReleaseState.Idle)
    val state = mutable.asStateFlow()
    private var started = false
    private var operation: Job? = null

    fun checkOnStart() {
        if (started) return
        started = true
        check(automatic = true)
    }

    fun checkNow() = check(automatic = false)

    private fun check(automatic: Boolean) = runOnce("Не удалось проверить обновления") {
        // При первом запуске StateFlow ещё может содержать значения по умолчанию.
        if (automatic && !settings().autoCheckUpdates) return@runOnce
        mutable.value = ReleaseState.Checking
        val release = source.latest()
        val options = settings()
        when {
            automatic && !options.autoCheckUpdates -> mutable.value = ReleaseState.Idle
            release == null -> mutable.value = ReleaseState.Current
            options.autoDownloadUpdates -> fetch(release, background = true)
            else -> mutable.value = ReleaseState.Offer(release)
        }
    }

    fun later() = changeOffer { it.copy(display = ReleaseState.Display.LATER) }
    fun showOffer() = changeOffer { it.copy(display = ReleaseState.Display.NOW) }

    fun download() {
        val offer = state.value as? ReleaseState.Offer ?: return
        if (offer.ready) return
        runOnce("Не удалось скачать обновление") { fetch(offer.release, background = false) }
    }

    private suspend fun fetch(release: Release, background: Boolean) {
        val display = if (background) ReleaseState.Display.WHEN_READY else ReleaseState.Display.NOW
        mutable.value = ReleaseState.Offer(release, display = display, progress = 0)
        source.download(release) { percent -> changeOffer { it.copy(progress = percent) } }
        changeOffer {
            val after = if (it.display == ReleaseState.Display.WHEN_READY) ReleaseState.Display.NOW else it.display
            it.copy(ready = true, display = after, progress = null)
        }
    }

    fun install() {
        val offer = state.value as? ReleaseState.Offer ?: return
        if (!offer.ready || !offer.prompt) return
        runOnce("Не удалось установить обновление") {
            mutable.value = offer.copy(installing = true)
            val apk = source.verifiedApk(offer.release)
            startInstaller(apk)
            mutable.value = offer.copy(display = ReleaseState.Display.LATER)
        }
    }

    private fun changeOffer(transform: (ReleaseState.Offer) -> ReleaseState.Offer) {
        mutable.update { if (it is ReleaseState.Offer) transform(it) else it }
    }

    private fun runOnce(error: String, block: suspend () -> Unit) {
        if (operation?.isActive == true) return
        operation = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val offer = state.value as? ReleaseState.Offer
                val reason = if (offer?.progress != null) "Не удалось скачать обновление" else error
                mutable.value = ReleaseState.Error((e as? UpdateFailure)?.message ?: reason, offer?.prompt == true)
            }
        }
    }
}
