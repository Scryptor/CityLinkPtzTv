package tv.citylink.app.player.preview

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** Кеш живёт только на экране данного файла, декодер — только во время перемотки. */
internal class PreviewFrames(url: String, client: OkHttpClient) {
    private val source by lazy { PreviewSource.create(url, client) }
    @Volatile private var index: PreviewIndex? = null
    private val cache = object : LruCache<Long, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.allocationByteCount
    }

    suspend fun display(session: PreviewSession, show: (Bitmap) -> Unit) = withContext(Dispatchers.Default) {
        try {
            val source = source ?: return@withContext
            val keys = index ?: source.index()?.also { index = it } ?: return@withContext
            PreviewDecoder().use { decoder ->
                session.run(SystemClock::elapsedRealtime, { ms ->
                    val key = keys.nearest(ms)
                    cache.get(key.timeMs) ?: source.load(key)?.let { bytes ->
                        currentCoroutineContext().ensureActive()
                        decoder.decode(bytes)?.also { bitmap ->
                            currentCoroutineContext().ensureActive()
                            bitmap.prepareToDraw()
                            cache.put(key.timeMs, bitmap)
                        }
                    }
                }, show)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Отказ вспомогательной дорожки или кодека не является ошибкой воспроизведения.
        }
    }
}
