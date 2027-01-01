package tv.citylink.app.player.preview

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToLong

internal data class PreviewFrame(val timeMs: Long, val bytes: Int)

internal class PreviewIndex private constructor(private val frames: List<PreviewFrame>) {
    fun nearest(targetMs: Long): PreviewFrame {
        val i = frames.binarySearchBy(targetMs) { it.timeMs }
        if (i >= 0) return frames[i]
        val next = -i - 1
        if (next == 0) return frames.first()
        if (next == frames.size) return frames.last()
        val before = frames[next - 1]
        val after = frames[next]
        return if (targetMs - before.timeMs <= after.timeMs - targetMs) before else after
    }

    companion object {
        // У karelia.pro смещения BYTERANGE бывают сквозными по всему фильму, а URI
        // указывает на один последний .ts. Используем только длительность и размер.
        fun parse(text: String): PreviewIndex? {
            if (!text.startsWith("#EXTM3U") || !text.contains("#EXT-X-I-FRAMES-ONLY") ||
                !text.contains("#EXT-X-PLAYLIST-TYPE:VOD") || text.contains("#EXT-X-KEY:")) return null
            val frames = ArrayList<PreviewFrame>()
            var timeUs = 0L
            var durationUs = 0L
            var size = 0
            for (line in text.lineSequence()) {
                when {
                    line.startsWith("#EXTINF:") -> {
                        if (durationUs != 0L) return null
                        val seconds = line.substringAfter(':').substringBefore(',').toDoubleOrNull() ?: return null
                        if (seconds !in 0.001..120.0) return null
                        durationUs = (seconds * 1_000_000).roundToLong()
                    }
                    line.startsWith("#EXT-X-BYTERANGE:") -> {
                        if (durationUs == 0L || size != 0) return null
                        size = line.substringAfter(':').substringBefore('@').toIntOrNull() ?: return null
                        if (size <= 0) return null
                    }
                    line == "#EXT-X-ENDLIST" ->
                        return if (frames.isNotEmpty() && durationUs == 0L) PreviewIndex(frames) else null
                    line.isNotBlank() && !line.startsWith('#') -> {
                        if (durationUs == 0L || size == 0 || frames.size >= 30_000) return null
                        frames += PreviewFrame(timeUs / 1000, size)
                        timeUs += durationUs
                        durationUs = 0
                        size = 0
                    }
                }
            }
            return null
        }
    }
}

/** Только прямые HLS-фильмы Ситилинка. Ссылки из индекса никуда не передаём. */
internal class PreviewSource private constructor(private val base: HttpUrl, private val client: OkHttpClient) {
    suspend fun index(): PreviewIndex? =
        fetch("iframes-v1-a1.m3u8", 2 * 1024 * 1024, 2_000, range = false)
            ?.let { PreviewIndex.parse(it.decodeToString()) }

    suspend fun load(frame: PreviewFrame): ByteArray? {
        if (frame.bytes !in 1..MAX_FRAME_BYTES) return null
        // Небольшой запас на округление времени и заголовки TS. Для выделения
        // полного кадра нужно также увидеть начало следующего access unit.
        val start = (frame.timeMs - 2).coerceAtLeast(0)
        val path = "clipFrom/$start/clipTo/${frame.timeMs + 350}/seg-1-v1.ts"
        return fetch(path, frame.bytes + 16 * 1024, 550, range = true)
    }

    private suspend fun fetch(path: String, limit: Int, timeoutMs: Long, range: Boolean): ByteArray? =
        suspendCancellableCoroutine { cont ->
            val request = Request.Builder().url(checkNotNull(base.resolve(path)))
                .apply { if (range) header("Range", "bytes=0-${limit - 1}") }
                .build()
            val call = client.newCall(request)
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = cont.resume(null)

                override fun onResponse(call: Call, response: Response) {
                    val bytes = try {
                        response.use {
                            val body = it.body ?: return@use null
                            if (!it.isSuccessful || body.contentLength() > limit) return@use null
                            val source = body.source()
                            if (source.request(limit + 1L)) null else source.readByteArray()
                        }
                    } catch (_: IOException) {
                        null
                    }
                    cont.resume(bytes)
                }
            })
        }

    companion object {
        const val MAX_FRAME_BYTES = 768 * 1024
        private val streamHost = Regex("""stream\d+\.karelia\.pro""")
        private val indexPath = Regex("""/hls/[a-zA-Z0-9]+/[a-zA-Z0-9_-]+\.mp4/index\.m3u8""")

        fun create(url: String, client: OkHttpClient): PreviewSource? {
            val base = url.toHttpUrlOrNull() ?: return null
            if (!streamHost.matches(base.host) || !indexPath.matches(base.encodedPath) ||
                base.port != HttpUrl.defaultPort(base.scheme) || base.username.isNotEmpty() ||
                base.password.isNotEmpty() || base.query != null || base.fragment != null) return null
            return PreviewSource(base, client.newBuilder()
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .build())
        }
    }
}
