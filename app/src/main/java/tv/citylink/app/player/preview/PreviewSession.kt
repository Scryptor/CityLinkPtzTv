package tv.citylink.app.player.preview

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** Пульт публикует позицию. Планирование и выдача результата на Main, сама загрузка в фоне. */
internal class PreviewSession(targetMs: Long, positionMs: Long, private val clock: () -> Long) {
    private data class Cursor(
        val ms: Long,
        val at: Long,
        val direction: Int,
        val turn: Int = 0,
        val delta: Long = 0,
        val period: Long = 0,
        val repeats: Int = 0,
    ) {
        fun predict(now: Long, latency: Long): Long {
            // Только после нескольких равномерных шагов. Позиция плеера от прогноза не зависит.
            val age = now - at
            if (repeats < 3 || period !in 30..200 || age > period) return ms
            // На X4Q между готовностью картинки и её отрисовкой проходит ещё примерно один кадр.
            val drawMs = 20
            val steps = ((age + latency + drawMs + period / 2) / period).coerceAtMost(8)
            return (ms + steps * delta).coerceAtLeast(0)
        }
    }

    private val cursor = MutableStateFlow(Cursor(targetMs, clock(), targetMs.compareTo(positionMs)))

    fun moveTo(ms: Long) {
        val old = cursor.value
        if (ms == old.ms) return
        val dir = ms.compareTo(old.ms)
        val reversed = old.direction != 0 && dir != old.direction
        val now = clock()
        val delta = ms - old.ms
        val interval = now - old.at
        val steady = delta == old.delta && interval in 15..250
        val period = if (steady) (old.period * 3 + interval) / 4 else interval
        cursor.value = Cursor(ms, now, dir, old.turn + if (reversed) 1 else 0, delta,
            period, if (steady) old.repeats + 1 else 1)
    }

    suspend fun <T : Any> run(load: suspend (Long) -> T?, show: (Long, T) -> Unit) {
        // Не отменяем на каждом повторе кнопки: иначе в движении ни один запрос не успеет.
        cursor.map { it.turn }.distinctUntilChanged().collectLatest { turn ->
            var nextAt = 0L
            var last: Cursor? = null
            var latency = 140L
            var failures = 0
            while (true) {
                cursor.first { it != last }
                delay(nextAt - clock())
                val request = cursor.value
                if (request.turn != turn) return@collectLatest
                val start = clock()
                val aim = request.predict(start, latency)
                last = request
                val frame = try {
                    load(aim)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                currentCoroutineContext().ensureActive()
                if (frame == null) {
                    // У края фильма прогноз может выйти за границу индекса.
                    // Дадим фактической позиции шанс и без следующего нажатия.
                    if (aim != request.ms) last = null
                    failures++
                    nextAt = start + when (failures) {
                        1 -> 180
                        2 -> 450
                        3 -> 1000
                        else -> 2000
                    }
                    continue
                }
                failures = 0
                nextAt = start + 180
                val elapsed = clock() - start
                if (elapsed >= 15) latency = ((latency + 2 * elapsed) / 3).coerceIn(60, 400)
                // Не обгоняем пульт. Если пользователь уже остановился, запрашиваем точную цель.
                if (aim != request.ms) {
                    withTimeoutOrNull(90) {
                        cursor.first { it.turn != turn || (it.ms - aim) * request.direction >= 0 }
                    }
                }
                val latest = cursor.value
                if (latest.turn != turn) return@collectLatest
                val behind = (latest.ms - aim) * request.direction
                if (latest.ms == aim) {
                    last = latest
                    show(aim, frame)
                } else if (behind < 0) {
                    last = null
                } else if (behind <= 3 * abs(latest.delta) && (elapsed <= 240 || aim != request.ms)) {
                    show(aim, frame)
                }
            }
        }
    }
}
