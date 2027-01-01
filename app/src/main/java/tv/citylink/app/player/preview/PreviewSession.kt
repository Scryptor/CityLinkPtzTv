package tv.citylink.app.player.preview

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Пульт лишь публикует позицию. Отдельная корутина обслуживает один жест. */
internal class PreviewSession(targetMs: Long, positionMs: Long) {
    private data class Cursor(val ms: Long, val direction: Int, val turn: Int, val step: Int)

    private val cursor = MutableStateFlow(Cursor(targetMs, targetMs.compareTo(positionMs), 0, 0))

    fun moveTo(ms: Long) {
        val old = cursor.value
        if (ms == old.ms) return
        val dir = ms.compareTo(old.ms)
        val reversed = old.direction != 0 && dir != old.direction
        cursor.value = Cursor(ms, dir, old.turn + if (reversed) 1 else 0, old.step + 1)
    }

    suspend fun <T : Any> run(clock: () -> Long, load: suspend (Long) -> T?, show: (T) -> Unit) {
        // Отмена на каждом повторе пульта оставила бы экран без кадров при медленной сети.
        // При развороте отменяем сразу, внутри одного направления пропускаем промежуточные цели.
        cursor.map { it.turn }.distinctUntilChanged().collectLatest { turn ->
            var nextAt = 0L
            var last: Cursor? = null
            cursor.collect {
                delay(nextAt - clock())
                val request = cursor.value
                if (request.turn != turn || request == last) return@collect
                last = request
                val start = clock()
                nextAt = start + 180
                val frame = try {
                    load(request.ms)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } ?: return@collect
                currentCoroutineContext().ensureActive()
                val latest = cursor.value
                if (latest.turn != turn) return@collect
                if (latest.ms == request.ms || (clock() - start <= 240 && latest.step - request.step <= 4)) {
                    show(frame)
                }
            }
        }
    }
}
