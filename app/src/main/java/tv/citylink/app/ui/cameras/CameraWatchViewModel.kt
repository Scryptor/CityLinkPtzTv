package tv.citylink.app.ui.cameras

import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tv.citylink.app.camera.CameraListState
import tv.citylink.app.camera.CameraStreamHealth
import tv.citylink.app.camera.StreamHealth
import tv.citylink.app.player.CameraAudio
import tv.citylink.app.player.CameraEvent
import tv.citylink.app.player.CameraPlayback

internal enum class CameraPhase { Connecting, Live, Unavailable, Offline, Denied, Missing, Failed }

internal data class CameraWatchState(
    val playingId: String,
    val grid: CameraGridState = CameraGridState(),
    val stripId: String? = null,
    val phase: CameraPhase = CameraPhase.Connecting,
    val sound: Boolean = true,
    val audio: CameraAudio = CameraAudio.Checking,
    val frame: Boolean = false,
) {
    val playing get() = grid.all.firstOrNull { it.id == playingId }
    val failed get() = phase != CameraPhase.Live && phase != CameraPhase.Connecting
    val keepScreenOn get() = frame && !failed
}

internal class CameraWatchViewModel(
    private val grid: CameraGridViewModel,
    initialId: String,
    favoritesOnly: Boolean,
    val engine: CameraPlayback,
    private val saved: SavedStateHandle,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : ViewModel() {
    private val _state = MutableStateFlow(CameraWatchState(saved.get<String>("camera") ?: initialId))
    val state = _state.asStateFlow()
    private val current get() = _state.value
    private var onlyFavorites = saved.get<Boolean>("favorites") ?: favoritesOnly
    private var active = false
    private var request: Job? = null
    private var generation = 0L
    private var soundEnabled = false

    init {
        viewModelScope.launch { grid.state.collect { sync(it) } }
    }

    fun start() {
        if (active) return
        active = true
        sync(grid.state.value, resume = true)
    }

    fun stop() {
        if (!active) return
        active = false
        disconnect()
        _state.value = current.copy(
            phase = if (current.failed) current.phase else CameraPhase.Connecting,
            frame = false, audio = CameraAudio.Checking,
        )
    }

    override fun onCleared() {
        stop()
        engine.release()
    }

    private fun sync(snapshot: CameraGridState, resume: Boolean = false) {
        val changed = current.grid.list !== snapshot.list
        if (changed) disconnect()
        val playing = snapshot.all.firstOrNull { it.id == current.playingId }
        if (snapshot.list !is CameraListState.Ready || playing == null) {
            val phase = when (snapshot.list) {
                CameraListState.Offline -> CameraPhase.Offline
                CameraListState.Denied -> CameraPhase.Denied
                CameraListState.Failed -> CameraPhase.Failed
                CameraListState.Idle, CameraListState.Loading -> CameraPhase.Connecting
                else -> CameraPhase.Missing
            }
            _state.value = current.copy(
                grid = snapshot, stripId = null, phase = phase, audio = CameraAudio.Checking, frame = false,
            )
            if (active && snapshot.list == CameraListState.Idle) grid.load()
            return
        }
        if (onlyFavorites && !playing.favorite) {
            onlyFavorites = false
            saved["favorites"] = false
        }
        if (snapshot.favoritesOnly != onlyFavorites) {
            grid.showFavorites(onlyFavorites)
            grid.select(playing.id)
            return
        }
        val strip = current.stripId?.let { id ->
            if (snapshot.visible.any { it.id == id }) id else playing.id
        }
        val sound = saved.get<Boolean>("sound") ?: snapshot.sound
        _state.value = current.copy(
            grid = snapshot, stripId = strip, sound = sound,
            phase = if (changed) CameraPhase.Connecting else current.phase,
        )
        if (active && (changed || (resume && !current.failed))) {
            saved["sound"] = sound
            select(playing.id)
        }
    }

    private fun disconnect() {
        generation++
        request?.cancel()
        request = null
        soundEnabled = false
        engine.stop()
    }

    private fun select(id: String) {
        if (!active || current.grid.visible.none { it.id == id }) return
        saved["camera"] = id
        _state.value = current.copy(playingId = id, stripId = null)
        grid.watched(id)
        connect(retrying = false)
    }

    private fun connect(retrying: Boolean) {
        disconnect()
        val token = generation
        val id = current.playingId
        _state.value = current.copy(phase = CameraPhase.Connecting, frame = false, audio = CameraAudio.Checking)
        request = viewModelScope.launch(start = CoroutineStart.LAZY) {
            if (retrying) delay(750)
            val health = CameraStreamHealth(now)
            val url = grid.liveUrl(id)
            if (token != generation || !isActive) return@launch
            if (url == null) {
                failed(retrying, denied = false)
                return@launch
            }
            engine.load(url) { event ->
                if (token != generation || !active) return@load
                when (event) {
                    is CameraEvent.Failure -> {
                        failed(retrying, event.denied)
                        return@load
                    }
                    CameraEvent.Frame -> health.frame()
                    is CameraEvent.Buffering -> health.buffering(event.active)
                    is CameraEvent.Playlist -> health.playlist(event.sequence, event.count, event.targetMs, event.ended)
                    is CameraEvent.Tracks -> _state.value = current.copy(audio = event.audio)
                    CameraEvent.Noisy -> if (current.sound) toggleSound()
                }
                checkHealth(health, retrying)
            }
            while (isActive && token == generation) {
                delay(500)
                checkHealth(health, retrying)
            }
        }
        request?.start()
    }

    private fun checkHealth(health: CameraStreamHealth, retrying: Boolean) {
        val phase = when (health.status()) {
            StreamHealth.Ended, StreamHealth.Stalled -> return failed(retrying, denied = false)
            StreamHealth.Connecting -> CameraPhase.Connecting
            StreamHealth.Live -> CameraPhase.Live
        }
        val available = current.audio == CameraAudio.Available
        val wasLive = current.phase == CameraPhase.Live
        if (phase == CameraPhase.Live && (!wasLive || (current.playingId in current.grid.audioIds) != available)) {
            grid.markLive(current.playingId, available)
        }
        _state.value = current.copy(phase = phase, frame = health.hasFrame)
        applySound()
    }

    private fun failed(retrying: Boolean, denied: Boolean) {
        if (!denied && !retrying) {
            connect(retrying = true)
            return
        }
        disconnect()
        if (!denied) grid.markOffline(current.playingId)
        _state.value = current.copy(
            phase = if (denied) CameraPhase.Denied else CameraPhase.Unavailable,
            frame = false, audio = CameraAudio.Checking,
        )
    }

    fun retry() {
        if (!active) return
        if (current.playing == null) grid.load(force = true)
        else connect(retrying = false)
    }

    fun step(delta: Int) {
        val items = current.grid.visible
        val index = items.indexOfFirst { it.id == current.playingId }
        if (index < 0) return
        for (i in 1 until items.size) {
            val next = items[Math.floorMod(index + delta * i, items.size)]
            if (next.id !in current.grid.offline) return select(next.id)
        }
    }

    fun openStrip() {
        if (current.grid.visible.isEmpty()) return
        _state.value = current.copy(stripId = current.playing?.id ?: current.grid.visible.first().id)
    }

    fun closeStrip() { _state.value = current.copy(stripId = null) }

    fun moveStrip(delta: Int) {
        val items = current.grid.visible
        val index = items.indexOfFirst { it.id == current.stripId }
        if (index >= 0) _state.value = current.copy(stripId = items[Math.floorMod(index + delta, items.size)].id)
    }

    fun confirmStrip(id: String? = current.stripId) {
        if (id == null) return
        if (id == current.playingId && !current.failed) closeStrip() else select(id)
    }

    fun toggleSound() {
        if (!active || current.audio != CameraAudio.Available) return
        _state.value = current.copy(sound = !current.sound)
        saved["sound"] = current.sound
        applySound()
    }

    private fun applySound() {
        val enabled = current.frame && current.audio == CameraAudio.Available && current.sound
        if (enabled == soundEnabled) return
        soundEnabled = enabled
        engine.setSound(enabled)
    }

    fun toggleFavorite(id: String) = grid.toggleFavorite(id)
}
