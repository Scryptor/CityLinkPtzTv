package tv.citylink.app.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal const val TV_STREAM_STATUS_REFRESH_MS = 60_000L

internal class TvStreamStatusRepository(
    private val client: OkHttpClient,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private data class Status(val stub: Boolean, val expiresAt: Long)

    private val cache = ConcurrentHashMap<String, Status>()
    private val requests = Semaphore(4)

    suspend fun isStub(url: String): Boolean? {
        cached(url)?.let { return it }
        val address = url.toHttpUrlOrNull() ?: return null
        return requests.withPermit {
            cached(url) ?: withContext(Dispatchers.IO) {
                try {
                    readStatus(address)?.also {
                        cache[url] = Status(it, nowMs() + TV_STREAM_STATUS_REFRESH_MS)
                    }
                } catch (_: IOException) {
                    null
                }
            }
        }
    }

    private fun cached(url: String): Boolean? =
        cache[url]?.takeIf { it.expiresAt > nowMs() }?.stub

    private fun readStatus(address: HttpUrl): Boolean? {
        val playlist = fetch(address) ?: return null
        val variant = playlist.firstUriAfter("#EXT-X-STREAM-INF:")
        val media = if (variant == null) playlist else fetch(variant) ?: return null
        val segments = media.urisAfter("#EXTINF:").toList()
        if (segments.isEmpty()) return null
        return segments.all { it.pathSegments.firstOrNull() == "stubs" }
    }

    private fun fetch(address: HttpUrl): Manifest? {
        val call = client.newCall(Request.Builder().url(address).build())
        call.timeout().timeout(5, TimeUnit.SECONDS)
        return call.execute().use { response ->
            if (!response.isSuccessful) return null
            val source = response.body?.source() ?: return null
            if (source.request(128 * 1024L + 1)) return null
            val lines = source.readUtf8().removePrefix("\uFEFF").lineSequence().map(String::trim).toList()
            if (lines.firstOrNull() != "#EXTM3U") return null
            Manifest(response.request.url, lines)
        }
    }

    private data class Manifest(val url: HttpUrl, val lines: List<String>) {
        fun firstUriAfter(tag: String): HttpUrl? = urisAfter(tag).firstOrNull()

        fun urisAfter(tag: String): Sequence<HttpUrl> = sequence {
            var pending = false
            for (line in lines) {
                if (line.startsWith(tag)) {
                    pending = true
                } else if (line.isNotEmpty() && !line.startsWith('#')) {
                    if (pending) url.resolve(line)?.let { yield(it) }
                    pending = false
                }
            }
        }
    }
}
