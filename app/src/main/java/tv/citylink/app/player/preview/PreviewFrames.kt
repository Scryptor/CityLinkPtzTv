package tv.citylink.app.player.preview

import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** Кеш живёт только на экране данного файла, декодер — только во время перемотки. */
internal class PreviewFrames(url: String, client: OkHttpClient) {
    private val source by lazy { PreviewSource.create(url, client) }
    private val mutex = Mutex()
    private var index: PreviewIndex? = null
    private val cache = object : LruCache<Long, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount
    }

    suspend fun prepare(): PreviewIndex? = withContext(Dispatchers.Default) {
        mutex.withLock {
            try {
                index ?: source?.index()?.also { index = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun display(session: PreviewSession, show: (Long, Bitmap) -> Unit) {
        val keys = prepare() ?: run {
            if (source == null) return
            // При коротком нажатии слой исчезнет раньше. Во время длинного
            // удержания один раз проверим, восстановилась ли связь.
            delay(1_000)
            prepare()
        } ?: return
        val decoder = PreviewDecoder()
        try {
            session.run(
                load = { ms ->
                    withContext(Dispatchers.Default) {
                        if (ms !in 0..keys.durationMs) return@withContext null
                        val key = keys.nearest(ms)
                        cache.get(key.timeMs) ?: decode(decoder, key)
                    }
                },
                show = show,
            )
        } finally {
            withContext(NonCancellable + Dispatchers.Default) { runCatching { decoder.close() } }
        }
    }

    private suspend fun decode(decoder: PreviewDecoder, key: PreviewFrame): Bitmap? {
        val bytes = source?.load(key) ?: return null
        currentCoroutineContext().ensureActive()
        val bitmap = try {
            decoder.decode(bytes, key.bytes)
        } catch (e: Exception) {
            decoder.close()
            throw e
        } ?: return null
        currentCoroutineContext().ensureActive()
        bitmap.prepareToDraw()
        cache.put(key.timeMs, bitmap)
        return bitmap
    }
}
