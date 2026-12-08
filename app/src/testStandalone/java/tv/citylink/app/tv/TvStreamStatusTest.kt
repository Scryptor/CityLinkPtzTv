package tv.citylink.app.tv

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvStreamStatusTest {
    @Test
    fun recognizesStubSegmentsAndRefreshesTheCachedStatus() = runTest {
        MockWebServer().use { server ->
            var now = 0L
            val repo = TvStreamStatusRepository(OkHttpClient()) { now }
            val url = server.url("/streams/first/stream.m3u8").toString()
            server.enqueue(MockResponse().setBody(playlist("/stubs/package0.ts", "../../stubs/package1.ts?key=5")))
            server.enqueue(MockResponse().setBody(playlist("123_456.ts")))

            assertEquals(true, repo.isStub(url))
            assertEquals(true, repo.isStub(url))
            assertEquals(1, server.requestCount)
            now += 120_000
            assertEquals(false, repo.isStub(url))
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun mixedPlaylistsAndQueryStringsDoNotMarkAChannel() = runTest {
        MockWebServer().use { server ->
            val repo = TvStreamStatusRepository(OkHttpClient())
            server.enqueue(MockResponse().setBody(playlist("/stubs/package0.ts", "live.ts?redirect=/stubs/other.ts")))

            assertEquals(false, repo.isStub(server.url("/first.m3u8").toString()))
        }
    }

    @Test
    fun followsTheFirstVariantAndTreatsNetworkErrorsAsUnknown() = runTest {
        MockWebServer().use { server ->
            val repo = TvStreamStatusRepository(OkHttpClient())
            server.enqueue(MockResponse().setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=200000\nvariant.m3u8\n"))
            server.enqueue(MockResponse().setBody(playlist(server.url("/stubs/blocked0.ts").toString())))
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setBody("<html>Unavailable</html>"))

            assertEquals(true, repo.isStub(server.url("/master.m3u8").toString()))
            assertEquals("/master.m3u8", server.takeRequest().path)
            assertEquals("/variant.m3u8", server.takeRequest().path)
            assertNull(repo.isStub(server.url("/missing.m3u8").toString()))
            assertNull(repo.isStub(server.url("/invalid.m3u8").toString()))
        }
    }

    private fun playlist(vararg segments: String) = buildString {
        appendLine("#EXTM3U")
        for (segment in segments) {
            appendLine("#EXTINF:5.0,")
            appendLine(segment)
        }
        appendLine("#EXT-X-ENDLIST")
    }
}
