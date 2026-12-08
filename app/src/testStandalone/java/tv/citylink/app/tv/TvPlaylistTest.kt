package tv.citylink.app.tv

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.UnknownHostException

class TvPlaylistTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun parsesProviderMetadataAndPreservesChannelAndCategoryOrder() {
        val channels = parseTvPlaylist("\uFEFF" + playlist.replace("\n", "\r\n"))

        assertEquals(
            listOf(
                TvChannel("Первый канал", "Эфирные", first, logo = "pervyj-16x9_rk"),
                TvChannel("Спорт, HD", "Спорт, HD", second, "МАТЧ!", "https://example.com/match.png"),
                TvChannel("Другой канал", "Другие", third),
            ),
            channels,
        )
        assertEquals(listOf("Эфирные", "Спорт, HD", "Другие"), channels.map { it.category })
    }

    @Test
    fun ignoresMalformedEntriesAndKeepsOneEntryPerStream() {
        val body = """
            #EXTM3U
            #EXTINF:-1,Нет адреса
            #EXTINF:-1,Первый канал
            $first
            #EXTINF:-1,Дубликат
            $first
            #EXTINF:-1,Недопустимый адрес
            file:///sdcard/test
        """.trimIndent()

        assertEquals(listOf(TvChannel("Первый канал", "Другие", first)), parseTvPlaylist(body))
        assertEquals(emptyList<TvChannel>(), parseTvPlaylist("<html>unavailable</html>"))
    }

    @Test
    fun savesOnlyUsablePlaylistsAndReusesCacheOnInvalidResponse() = runTest {
        MockWebServer().use { server ->
            val repo = TvPlaylistRepository(OkHttpClient(), tmp.newFile(), server.url("/tv.m3u"))
            server.enqueue(MockResponse().setBody(playlist))
            server.enqueue(MockResponse().setBody("#EXTM3U"))
            server.enqueue(MockResponse().setResponseCode(503))

            val expected = parseTvPlaylist(playlist)
            assertEquals(expected, repo.refresh())
            assertNull(repo.refresh())
            assertNull(repo.refresh())
            assertEquals(expected, repo.cached())
        }
    }

    @Test
    fun fallsBackOnlyForTheProviderPlaylistHostname() {
        val dns = CityLinkPlaylistDns { throw UnknownHostException(it) }

        assertEquals(listOf("10.0.99.38"), dns.lookup("iptv.citylink.pro").map { it.hostAddress })
        assertThrows(UnknownHostException::class.java) { dns.lookup("iptv-hls.karelia.pro") }
    }

    @Test
    fun keepsTheSystemDnsAnswerWhenAvailable() {
        val answer = listOf(InetAddress.getByAddress(byteArrayOf(10, 0, 99, 39)))
        val dns = CityLinkPlaylistDns { answer }

        assertEquals(answer, dns.lookup("iptv.citylink.pro"))
    }

    private companion object {
        const val first = "http://iptv-hls.karelia.pro/streams/perviy-kanal_rk/stream.m3u8"
        const val second = "http://iptv-hls.karelia.pro/streams/match_rk/stream.m3u8"
        const val third = "http://iptv-hls.karelia.pro/streams/other/stream.m3u8"
        val playlist = """
            #EXTM3U cache=500
            #EXTINF:-1 group-title="Эфирные" tvg-logo="pervyj-16x9_rk",Первый канал
            $first
            #EXTINF:-1 group-title="Спорт, HD" tvg-name="МАТЧ!" tvg-logo="https://example.com/match.png",Спорт, HD
            $second
            #EXTINF:-1,Другой канал
            $third
        """.trimIndent()
    }
}
