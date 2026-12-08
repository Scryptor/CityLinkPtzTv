package tv.citylink.app.local

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Фоновая синхронизация, пока приложение на экране (процесс в STARTED): старт не ждёт сети —
 * экраны сразу читают БД, а первая синхронизация идёт через [startDelayMs], если прошлая была
 * давнее [startStaleMs]; дальше — каждые [intervalMs]. Свернули приложение — цикл остановлен.
 */
class SyncScheduler(
    private val engine: SyncEngine,
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val startDelayMs: Long = 3_000,
    private val startStaleMs: Long = 10 * 60_000L,
    private val intervalMs: Long = 30 * 60_000L,
    private val retryMs: Long = 2 * 60_000L,
) : DefaultLifecycleObserver {
    private var job: Job? = null

    override fun onStart(owner: LifecycleOwner) {
        if (job?.isActive != true) job = scope.launch { loop() }
    }

    override fun onStop(owner: LifecycleOwner) {
        job?.cancel()
        job = null
    }

    internal suspend fun loop() {
        delay(startDelayMs)
        var threshold = startStaleMs
        while (true) {
            val wait = engine.lastSyncAt() + threshold - clock.wall()
            if (wait > 0) delay(wait)
            when (val r = engine.syncUpdates()) {
                // Ручная синхронизация уже идёт — она и обновит last_sync.
                SyncEngine.Outcome.Busy -> delay(retryMs)
                // Сеть недоступна целиком — повторить скоро, а не через полчаса.
                is SyncEngine.Outcome.Done -> if (r.sitesOk == 0) delay(retryMs)
            }
            threshold = intervalMs
        }
    }
}
