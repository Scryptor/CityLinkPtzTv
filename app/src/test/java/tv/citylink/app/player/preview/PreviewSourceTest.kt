package tv.citylink.app.player.preview

import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class PreviewSourceTest {
    private val base = "http://stream2.karelia.pro/hls/ab/film.mp4/"
    private val vod = base + "index.m3u8"
    private val playlist = """
        #EXTM3U
        #EXT-X-PLAYLIST-TYPE:VOD
        #EXT-X-I-FRAMES-ONLY
        #EXTINF:1.001,
        #EXT-X-BYTERANGE:564@81592
        seg-950-v1-a1.ts
        #EXTINF:1.210,
        #EXT-X-BYTERANGE:564@86292
        seg-950-v1-a1.ts
        #EXTINF:7.674,
        #EXT-X-BYTERANGE:78020@460976
        seg-950-v1-a1.ts
        #EXT-X-ENDLIST
    """.trimIndent()

    @Test fun nearestUsesAccumulatedTimeIncludingShortLastSegment() {
        val index = checkNotNull(PreviewIndex.parse(playlist))
        assertEquals(0L, index.nearest(0).timeMs)
        assertEquals(1_001L, index.nearest(1_605).timeMs)
        assertEquals(2_211L, index.nearest(1_607).timeMs)
        assertEquals(PreviewFrame(2_211, 78_020), index.nearest(9_884))
    }

    @Test fun rejectsIncompleteUnsafeOrUnsupportedIndexes() {
        for (bad in listOf("", playlist.dropLast(1), playlist + "\n#EXTINF:2,",
            playlist.replace("#EXT-X-I-FRAMES-ONLY", "#EXT-X-I-FRAMES-ONLY-incorrect"), playlist.replace("I-FRAMES-ONLY","OTHER"),
            playlist.replace("1.210","NaN"), playlist.replace("1.210","-1.210"),
            playlist.replace("564@","-564@"), playlist.replace("564@","2147483648@"),
            playlist.replace("#EXT-X-BYTERANGE:564@86292",""),
            playlist.replace("#EXTM3U","#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"abc\""),
            playlist.replace("seg-950-v1-a1.ts\n#EXT-X-ENDLIST","#EXT-X-ENDLIST"),
        )) assertNull(bad, PreviewIndex.parse(bad))
    }

    @Test fun clipMustNotSilentlyReturnTheOriginalTenSecondSegment() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-94403/5808824").setBody("x".repeat(94_404)))
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 10-94413/128000").setBody("x".repeat(94_404)))
            val source = server.source()
            repeat(2) { assertNull(source.load(PreviewFrame(4_500_000, 78_020))) }
        }
    }

    @Test fun onlyKnownDirectVodMayCreateRequests() {
        assertNotNull(PreviewSource.create(vod, OkHttpClient()))
        for (bad in listOf("bad", vod.replace("stream2.", ""), vod.replace(".pro/",".pro.example/"),
            vod.replace("/hls/","/other/"), vod.replace("index","live"), vod + "?token=test",
            vod.replace("stream2","user@stream2"), vod.replace(".pro/",".pro:9000/"))) {
            assertNull(bad, PreviewSource.create(bad, OkHttpClient()))
        }
    }

    private fun MockWebServer.source(): PreviewSource {
        val local = url("/")
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            chain.proceed(req.newBuilder().url(local.resolve(req.url.encodedPath)!!).build())
        }.build()
        return checkNotNull(PreviewSource.create(vod, http))
    }

    @Test fun usesShortClipAndBoundsBodyEvenWhenRangeIsIgnored() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(playlist))
            server.enqueue(MockResponse().setBody("frame"))
            server.enqueue(MockResponse().setBody("x".repeat(120_000)))
            val source = server.source()
            val key = checkNotNull(source.index()).nearest(3_000)
            assertEquals("/hls/ab/film.mp4/iframes-v1-a1.m3u8",server.takeRequest().path)
            assertEquals("frame",source.load(key)!!.decodeToString())
            val request = server.takeRequest()
            assertEquals("/hls/ab/film.mp4/clipFrom/2209/clipTo/2561/seg-1-v1.ts",request.path)
            assertEquals("bytes=0-94403", request.getHeader("Range"))
            assertNull(source.load(key))
            assertNull(source.load(PreviewFrame(0, 900_000)))
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun abortsResponseBodyWhenSessionEnds() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("x".repeat(1024)).throttleBody(16, 200, TimeUnit.MILLISECONDS))
            val source = server.source()
            val task = launch(start = CoroutineStart.UNDISPATCHED) { source.load(PreviewFrame(0, 1024)) }
            assertNotNull(server.takeRequest(1, TimeUnit.SECONDS))
            delay(40)
            withTimeout(300) { task.cancelAndJoin() }
            assertTrue(task.isCancelled)
        }
    }

    @Test fun missingOrUnresponsiveServerYieldsNoFrame() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setBody("late").setBodyDelay(1, TimeUnit.SECONDS))
            val source = server.source()
            assertNull(source.index())
            withTimeout(900) { assertNull(source.load(PreviewFrame(0, 564))) }
        }
    }
}
