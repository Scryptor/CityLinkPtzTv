package tv.citylink.app.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Сохранение прогресса просмотра: раз в [intervalMs] во время воспроизведения
 * и принудительно через [flush] (пауза, seek, смена серии, выход, Home/сон).
 * Запросы строго последовательные (Mutex) и схлопываются до последнего значения.
 */
class ProgressSaver(
    scope: CoroutineScope,
    private val intervalMs: () -> Long,
    private val now: () -> Long = System::currentTimeMillis,
    /** true — сохранено; false — не удалось (повторим при следующем flush). */
    private val save: suspend (episodeId: Int, positionSec: Int, durationSec: Int, filmCompleted: Boolean?) -> Boolean,
) {
    private data class Snapshot(val episodeId: Int, val positionSec: Int, val durationSec: Int, val filmCompleted: Boolean?)

    private val mutex = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var latest: Snapshot? = null
    private var lastSaved: Snapshot? = null
    private var lastSaveAt = now()

    init {
        scope.launch { for (r in requests) saveLatest() }
    }

    fun onTick(episodeId: Int, positionSec: Int, durationSec: Int, playing: Boolean, filmCompleted: Boolean? = null) {
        if (positionSec <= 0) return
        latest = Snapshot(episodeId, positionSec, durationSec, filmCompleted)
        val t = now()
        if (playing && t - lastSaveAt >= intervalMs()) {
            lastSaveAt = t
            requests.trySend(Unit)
        }
    }

    /** Сохранить последнее значение сейчас и дождаться ответа. */
    suspend fun flush(): Boolean {
        lastSaveAt = now()
        return saveLatest()
    }

    private suspend fun saveLatest(): Boolean = mutex.withLock {
        val s = latest ?: return@withLock true
        if (s == lastSaved) return@withLock true
        val saved = runCatching { save(s.episodeId, s.positionSec, s.durationSec, s.filmCompleted) }.getOrDefault(false)
        if (saved) lastSaved = s
        saved
    }
}
