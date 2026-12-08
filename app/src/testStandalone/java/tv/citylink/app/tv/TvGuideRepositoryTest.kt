package tv.citylink.app.tv

import kotlinx.coroutines.flow.single
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPOutputStream

class TvGuideRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun loadsAndCachesTheBackupWhenThePrimaryRequestTimesOut() = runTest {
        val hosts = mutableListOf<String>()
        val archive = currentArchive()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            hosts.add(request.url.host)
            if (request.url.host == "teleguide.info") throw SocketTimeoutException("TLS handshake timed out")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(archive.toResponseBody()).build()
        }.build()
        val directory = tmp.newFolder()
        val repository = TvGuideRepository(client, directory)
        val channel = TvChannel("Первый канал", "Эфирные", "http://example.com/live.m3u8")

        val guides = repository.updates().toList().last()
        assertEquals("В эфире", guides.schedule(channel, Instant.now()).current?.title)
        assertEquals(listOf("teleguide.info", "iptvx.one"), hosts)
        val restored = repository.updates().single()
        assertEquals("В эфире", restored.schedule(channel, Instant.now()).current?.title)
        assertEquals(listOf("teleguide.info", "iptvx.one", "teleguide.info"), hosts)
    }

    @Test
    fun usesTheBackupForAnUncoveredChannelEvenWhenThePrimaryIsAvailable() = runTest {
        val primary = currentArchive("Первый канал" to "Основная программа")
        val backup = currentArchive("СТС HD" to "Программа СТС", "Первый канал" to "Резервная программа")
        val hosts = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            hosts.add(request.url.host)
            val body = if (request.url.host == "teleguide.info") primary else backup
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val directory = tmp.newFolder()
        val repository = TvGuideRepository(client, directory)
        val first = TvChannel("Первый канал", "Эфирные", "http://example.com/first.m3u8")
        val sts = TvChannel("СТС HD", "Эфирные", "http://example.com/sts.m3u8")

        val updates = repository.updates().toList()
        val now = Instant.now()

        val primaryOnly = updates[1]
        assertEquals("Основная программа", primaryOnly.schedule(first, now).current?.title)
        assertNull(primaryOnly.schedule(sts, now).current)

        val combined = updates.last()
        assertEquals("Основная программа", combined.schedule(first, now).current?.title)
        assertEquals("Программа СТС", combined.schedule(sts, now).current?.title)

        val restored = TvGuideRepository(client, directory).updates().single()
        assertEquals(combined.schedule(first, now), restored.schedule(first, now))
        assertEquals(combined.schedule(sts, now), restored.schedule(sts, now))
        assertEquals(listOf("teleguide.info", "iptvx.one"), hosts)
    }

    @Test
    fun showsTheOldCacheWhenBothSourcesAreUnreachable() = runTest {
        val client = OkHttpClient.Builder().addInterceptor { throw SocketTimeoutException() }.build()
        val directory = tmp.newFolder()
        directory.resolve("tv-guide.xml.gz").writeBytes(currentArchive())
        val repository = TvGuideRepository(client, directory)
        val first = TvChannel("Первый канал", "Эфирные", "http://example.com/first.m3u8")

        val cached = repository.updates().single()

        assertEquals("В эфире", cached.schedule(first, Instant.now()).current?.title)
    }

    private fun currentArchive(vararg programmes: Pair<String, String>): ByteArray {
        val clock = DateTimeFormatter.ofPattern("uuuuMMddHHmmss xx").withZone(ZoneOffset.UTC)
        val now = Instant.now()
        val start = clock.format(now.minusSeconds(600))
        val end = clock.format(now.plusSeconds(600))
        val entries = programmes.ifEmpty { arrayOf("Первый канал" to "В эфире") }
        val xml = buildString {
            append("<tv>")
            entries.forEachIndexed { index, (channel, _) ->
                append("<channel id=\"$index\"><display-name>$channel</display-name></channel>")
            }
            entries.forEachIndexed { index, (_, title) ->
                append("<programme start=\"$start\" stop=\"$end\" channel=\"$index\"><title>$title</title></programme>")
            }
            append("</tv>")
        }
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(xml.toByteArray()) }
        return bytes.toByteArray()
    }
}
