package tv.citylink.app.ui.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Отложенная перемотка: ←/→ двигают целевую позицию (превью на полосе),
 * реальный seek — через [commitDelayMs] тишины или по Enter ([commitNow]).
 */
class DeferredSeek(
    private val scope: CoroutineScope,
    private val commitDelayMs: Long = 700,
    private val onCommit: (Long) -> Unit,
) {
    private val _target = MutableStateFlow<Long?>(null)
    val target: StateFlow<Long?> = _target.asStateFlow()
    private var job: Job? = null

    val pending: Boolean get() = _target.value != null

    fun nudge(deltaSec: Int, currentMs: Long, durationMs: Long) {
        if (durationMs <= 0) return // длительность ещё не известна (буферизация) — не прыгать в 0
        val base = _target.value ?: currentMs
        val max = (durationMs - 1000).coerceAtLeast(0)
        _target.value = (base + deltaSec * 1000L).coerceIn(0, max)
        job?.cancel()
        job = scope.launch {
            delay(commitDelayMs)
            commitNow()
        }
    }

    fun commitNow() {
        job?.cancel()
        job = null
        val t = _target.value ?: return
        _target.value = null
        onCommit(t)
    }

    fun cancel() {
        job?.cancel()
        job = null
        _target.value = null
    }
}
