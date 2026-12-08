package tv.citylink.app.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.TimeUnit

internal data class TvChannel(
    val name: String,
    val category: String,
    val url: String,
    val guideName: String = name,
    val logo: String? = null,
)

private const val PLAYLIST_HOST = "iptv.citylink.pro"
private val categoryAttribute = Regex("""(?:^|\s)group-title="([^"]*)"""")
private val nameAttribute = Regex("""(?:^|\s)tvg-name="([^"]*)"""")
private val logoAttribute = Regex("""(?:^|\s)tvg-logo="([^"]*)"""")

internal fun parseTvPlaylist(body: String): List<TvChannel> {
    val lines = body.removePrefix("\uFEFF").lineSequence().map { it.trim() }.iterator()
    if (!lines.hasNext() || lines.next().substringBefore(' ') != "#EXTM3U") return emptyList()

    val channels = linkedMapOf<String, TvChannel>()
    var metadata: String? = null
    for (line in lines) {
        if (line.startsWith("#EXTINF:")) {
            metadata = line
        } else if (line.isNotEmpty() && !line.startsWith('#')) {
            metadata?.let { parseChannel(it, line) }?.let { channels.putIfAbsent(it.url, it) }
            metadata = null
        }
    }
    return channels.values.toList()
}

private fun parseChannel(metadata: String, stream: String): TvChannel? {
    val url = stream.toHttpUrlOrNull()?.toString() ?: return null
    var inQuotes = false
    val comma = metadata.indexOfFirst {
        if (it == '"') inQuotes = !inQuotes
        it == ',' && !inQuotes
    }
    if (comma < 0) return null
    val attributes = metadata.substring(0, comma)
    val guideName = nameAttribute.find(attributes)?.groupValues?.get(1)?.trim().orEmpty()
    val name = metadata.substring(comma + 1).trim().ifEmpty { guideName }
    if (name.isEmpty()) return null
    val category = categoryAttribute.find(attributes)?.groupValues?.get(1)?.trim().orEmpty()
    val logo = logoAttribute.find(attributes)?.groupValues?.get(1)?.trim()?.takeIf(String::isNotEmpty)
    return TvChannel(name, category.ifEmpty { "Другие" }, url, guideName.ifEmpty { name }, logo)
}

internal class TvPlaylistRepository(
    client: OkHttpClient,
    private val cache: File,
    url: HttpUrl = "https://$PLAYLIST_HOST/tv.m3u".toHttpUrl(),
) {
    private val client = if (url.host == PLAYLIST_HOST) {
        client.newBuilder().dns(CityLinkPlaylistDns(client.dns::lookup)).build()
    } else {
        client
    }
    private val request = Request.Builder().url(url).build()

    suspend fun cached(): List<TvChannel> = withContext(Dispatchers.IO) {
        readOrNull { parseTvPlaylist(cache.readText()) }.orEmpty()
    }

    suspend fun refresh(): List<TvChannel>? = withContext(Dispatchers.IO) {
        val playlist = readOrNull {
            val call = client.newCall(request)
            call.timeout().timeout(8, TimeUnit.SECONDS)
            call.execute().use { response ->
                if (!response.isSuccessful) return@use null
                val source = response.body?.source() ?: return@use null
                if (source.request(MAX_PLAYLIST_BYTES + 1)) return@use null
                source.readUtf8()
            }
        } ?: return@withContext null
        val channels = parseTvPlaylist(playlist)
        if (channels.isEmpty()) return@withContext null

        readOrNull {
            val temp = File.createTempFile("tv-", ".m3u", cache.parentFile)
            try {
                temp.writeText(playlist)
                Files.move(temp.toPath(), cache.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
            } finally {
                temp.delete()
            }
        }
        channels
    }

    private inline fun <T> readOrNull(block: () -> T): T? = try {
        block()
    } catch (_: IOException) {
        null
    }

    private companion object {
        const val MAX_PLAYLIST_BYTES = 1024L * 1024
    }
}

/** Некоторые DNS роутеров фильтруют A-запись с частным IP-адресом. URL и TLS остаются прежними. */
internal class CityLinkPlaylistDns(private val systemLookup: (String) -> List<InetAddress>) : Dns {
    override fun lookup(hostname: String): List<InetAddress> = try {
        systemLookup(hostname)
    } catch (e: UnknownHostException) {
        if (hostname != PLAYLIST_HOST) throw e
        listOf(InetAddress.getByAddress(byteArrayOf(10, 0, 99, 38)))
    }
}
