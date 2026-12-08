package tv.citylink.app.tv

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.xml.sax.SAXException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.xml.parsers.ParserConfigurationException

private const val CACHE_AGE_HOURS = 6L
private const val TAG = "CityLinkTvGuide"

internal fun isTvGuideFresh(guide: TvGuide, fetchedAt: Instant, now: Instant): Boolean =
    fetchedAt <= now && fetchedAt.plus(CACHE_AGE_HOURS, ChronoUnit.HOURS) > now &&
        fetchedAt.atZone(tvGuideZone).toLocalDate() == now.atZone(tvGuideZone).toLocalDate() &&
        guide.covers(now)

@OptIn(ExperimentalSerializationApi::class)
internal class TvGuideRepository(
    client: OkHttpClient,
    private val directory: File,
) {
    private val client = client.newBuilder().eventListenerFactory { TvGuideCallLog() }.build()
    // Тот же Телегид, на который ссылается url-tvg в плейлисте, в формате XMLTV.
    private val primary = Source(
        Request.Builder().url("https://teleguide.info/download/new3/xmltv.xml.gz").build(),
        directory.resolve("tv-guide-teleguide-v1.json"), timeoutSeconds = 10,
    )
    private val backup = Source(
        Request.Builder().url("https://iptvx.one/epg/epg_lite.xml.gz").build(),
        directory.resolve("tv-guide-iptvx-v1.json"), timeoutSeconds = 25,
    )
    private val legacyIndex = directory.resolve("tv-guide-v1.json")
    private val legacyArchive = directory.resolve("tv-guide.xml.gz")

    fun updates(existing: TvGuides? = null): Flow<TvGuides> = flow {
        var guides = existing ?: cachedGuides()
        if (existing == null) emit(guides)
        refreshIfStale(primary, guides.primary)?.let {
            guides = guides.copy(primary = it, legacy = guides.legacy.takeIf { guides.backup == null })
            emit(guides)
        }
        refreshIfStale(backup, guides.backup)?.let {
            emit(guides.copy(backup = it, legacy = guides.legacy.takeIf { guides.primary == null }))
        }
    }.flowOn(Dispatchers.IO)

    private fun cachedGuides(): TvGuides {
        val cachedPrimary = readIndex(primary.cache)
        val cachedBackup = readIndex(backup.cache)
        // Старый индекс мог быть получен из любого источника.
        val legacy = if (cachedPrimary == null || cachedBackup == null) {
            readIndex(legacyIndex) ?: readOrNull { legacyArchive.inputStream().use(::readGuide) }?.also {
                save(it, legacyIndex, legacyArchive.lastModified())
            }
        } else null
        return TvGuides(cachedPrimary, cachedBackup, legacy)
    }

    private fun readIndex(cache: File): TvGuide? = readOrNull {
        cache.inputStream().buffered().use { Json.decodeFromStream(TvGuide.serializer(), it) }
    }?.takeUnless { it.isEmpty }

    private fun refreshIfStale(source: Source, existing: TvGuide?): TvGuide? {
        val fetchedAt = Instant.ofEpochMilli(source.cache.lastModified())
        if (existing != null && isTvGuideFresh(existing, fetchedAt, Instant.now())) {
            return null
        }
        return fetch(source)?.also { save(it, source.cache, System.currentTimeMillis()) }
    }

    private fun fetch(source: Source): TvGuide? = readOrNull {
        val archive = File.createTempFile("tv-guide-", ".xml.gz", directory)
        try {
            val call = client.newCall(source.request)
            call.timeout().timeout(source.timeoutSeconds, TimeUnit.SECONDS)
            val downloaded = call.execute().use { response ->
                val body = response.body ?: return@use false
                response.isSuccessful && writeArchive(body, archive)
            }
            if (!downloaded) return@readOrNull null
            val guide = archive.inputStream().buffered().use(::readGuide)?.takeIf { it.covers(Instant.now()) }
            if (guide == null) Log.w(TAG, "No current programmes from ${source.request.url.host}")
            guide
        } finally {
            archive.delete()
        }
    }

    private fun writeArchive(body: ResponseBody, archive: File): Boolean {
        if (body.contentLength() > MAX_ARCHIVE_BYTES) return false
        val input = body.byteStream()
        return archive.outputStream().use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var size = 0L
            var count = input.read(buffer)
            while (count != -1) {
                size += count
                if (size > MAX_ARCHIVE_BYTES) return@use false
                output.write(buffer, 0, count)
                count = input.read(buffer)
            }
            true
        }
    }

    private fun save(guide: TvGuide, cache: File, fetchedAt: Long) {
        readOrNull {
            val temp = File.createTempFile("tv-guide-", ".json", directory)
            try {
                temp.outputStream().buffered().use { Json.encodeToStream(TvGuide.serializer(), guide, it) }
                temp.setLastModified(fetchedAt)
                Files.move(temp.toPath(), cache.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
            } finally {
                temp.delete()
            }
        }
    }

    private fun readGuide(input: InputStream): TvGuide? =
        GZIPInputStream(input).use { parseTvGuide(it, Instant.now()) }.takeUnless { it.isEmpty }

    private inline fun <T> readOrNull(read: () -> T): T? = try {
        read()
    } catch (_: IOException) {
        null
    } catch (_: SAXException) {
        null
    } catch (_: ParserConfigurationException) {
        null
    } catch (_: SerializationException) {
        null
    }

    private data class Source(val request: Request, val cache: File, val timeoutSeconds: Long)

    private companion object {
        const val MAX_ARCHIVE_BYTES = 32L * 1024 * 1024
    }
}

private class TvGuideCallLog : EventListener() {
    private var host: String? = null
    private var peer: InetSocketAddress? = null
    private var phase = "request"

    override fun dnsStart(call: Call, domainName: String) {
        host = domainName
        peer = null
        phase = "DNS"
    }

    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
        peer = inetSocketAddress
        phase = "TCP"
    }

    override fun secureConnectStart(call: Call) {
        phase = "TLS"
    }

    override fun secureConnectEnd(call: Call, handshake: Handshake?) {
        phase = "HTTP"
    }

    override fun connectionAcquired(call: Call, connection: Connection) {
        peer = connection.route().socketAddress
        phase = "HTTP"
    }

    override fun responseHeadersEnd(call: Call, response: Response) {
        host = response.request.url.host
        phase = "body"
        Log.i(TAG, "${endpoint(call)} HTTP ${response.code}")
    }

    override fun callFailed(call: Call, ioe: IOException) {
        Log.w(TAG, "${endpoint(call)} $phase: $ioe")
    }

    private fun endpoint(call: Call): String = "${host ?: call.request().url.host} (${peer?.address?.hostAddress ?: "—"})"
}
