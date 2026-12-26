package tv.citylink.app.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.round

/**
 * HTTP-клиент к karelia.pro (scraper.Client): запросы к одному хосту не чаще раза в
 * [minIntervalMs]. Фоновая синхронизация и интерактивные запросы — разные экземпляры,
 * чтобы открытие тайтла не стояло в очереди за фоновой синхронизацией.
 */
class KareliaClient(
    private val http: OkHttpClient,
    private val minIntervalMs: Long = 500,
    private val base: (Site) -> HttpUrl = { "http://${it.host}/".toHttpUrl() },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Limiter {
        val mutex = Mutex()
        var last = 0L
    }

    private val limiters = ConcurrentHashMap<String, Limiter>()

    suspend fun updates(site: Site): List<UpdateItem> =
        fetch(url(site, "updates")) { UpdatesParser.parse(it) }

    suspend fun search(site: Site, query: String): SearchResponse =
        fetch(url(site, "ajax/search") { addQueryParameter("query", query) }) { KareliaJson.decodeFromString(it) }

    suspend fun catalog(site: Site, p: CatalogParams): CatalogResponse {
        // Ключи по алфавиту, как url.Values.Encode(); "new" обязателен для serial/anime/mult.
        val u = url(site, "ajax/${p.page.coerceAtLeast(1)}") {
            addQueryParameter("new", null)
            if (p.genres.isNotEmpty()) addQueryParameter("genres", p.genres)
            addQueryParameter("kp_from", kp(p.kpFrom))
            addQueryParameter("kp_to", kp(p.kpTo))
            if (p.quality.isNotEmpty()) addQueryParameter("qualities", p.quality)
            if (p.sorting.isNotEmpty()) addQueryParameter("sorting", p.sorting)
            if (p.yearFrom > 0) addQueryParameter("year_from", p.yearFrom.toString())
            if (p.yearTo > 0) addQueryParameter("year_to", p.yearTo.toString())
        }
        return fetch(u) { KareliaJson.decodeFromString(it) }
    }

    suspend fun filelist(site: Site, videoId: Int): FilelistResponse =
        fetch(url(site, "ajax/filelist/$videoId") { addQueryParameter("reason", "play") }) { KareliaJson.decodeFromString(it) }

    internal suspend fun comments(site: Site, videoId: Int, before: Long): String =
        get(url(site, "ajax/comments/$videoId/$before") { addQueryParameter("html", null) })

    suspend fun video(site: Site, videoId: Int): SourceVideo =
        fetch(url(site, "ajax/video/$videoId")) { KareliaJson.decodeFromString<VideoResponse>(it).video }

    /**
     * Сеть и разбор — на IO: вызывающие (ViewModel) живут на Main, а после `await()`
     * корутина возвращается на их поток (чтение тела там = NetworkOnMainThreadException).
     */
    private suspend fun <T> fetch(url: HttpUrl, parse: (String) -> T): T =
        withContext(Dispatchers.IO) { parse(get(url)) }

    /** `%.0f` Go: округление половины к чётному. */
    private fun kp(v: Double): String = if (v > 0) round(v).toLong().toString() else "0"

    private fun url(site: Site, path: String, query: HttpUrl.Builder.() -> Unit = {}): HttpUrl =
        base(site).newBuilder().addPathSegments(path).apply(query).build()

    suspend fun get(url: HttpUrl): String {
        val limiter = limiters.getOrPut("${url.host}:${url.port}") { Limiter() }
        limiter.mutex.withLock {
            val wait = limiter.last + minIntervalMs - clock()
            if (wait > 0) delay(wait)
            limiter.last = clock()
        }
        val request = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/html, */*")
            .build()
        return http.newCall(request).awaitBody { "HTTP $it ${url.encodedPath}" }
    }

    private companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"
    }
}

/**
 * Тело успешного ответа строкой; чтение — на IO, с какого бы потока ни звали.
 * Не-2xx → [IOException] с текстом [error].
 */
internal suspend fun Call.awaitBody(error: (Int) -> String = { "HTTP $it" }): String =
    withContext(Dispatchers.IO) {
        await().use { resp ->
            if (!resp.isSuccessful) throw IOException(error(resp.code))
            resp.body?.string() ?: throw IOException("empty body")
        }
    }

/** Отмена корутины отменяет HTTP-вызов. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { response.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
}
