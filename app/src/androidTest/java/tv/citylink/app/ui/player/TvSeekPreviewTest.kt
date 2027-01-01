package tv.citylink.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TvSeekPreviewTest {
    @get:Rule val ui = createComposeRule()

    private val playlist = """
        #EXTM3U
        #EXT-X-PLAYLIST-TYPE:VOD
        #EXT-X-I-FRAMES-ONLY
        #EXTINF:10.000,
        #EXT-X-BYTERANGE:1128@0
        seg-1-v1-a1.ts
        #EXT-X-ENDLIST
    """.trimIndent()

    private fun center(): Color {
        val pixels = ui.onRoot().captureToImage().toPixelMap()
        return pixels[pixels.width / 2, pixels.height / 2]
    }

    @Test fun displaysThenReusesFrameAndNeverLeaksItToANewMovie() {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("preview-red.ts")
            .use { it.readBytes() }
        val reads = AtomicInteger()
        val other = CountDownLatch(1)
        val release = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            if (path.contains("other.mp4") && path.endsWith(".ts")) {
                other.countDown()
                release.await(2, TimeUnit.SECONDS)
            }
            val body = if (path.endsWith(".m3u8")) playlist.encodeToByteArray() else {
                reads.incrementAndGet()
                bytes
            }
            Response.Builder().request(chain.request()).code(200).message("OK")
                .protocol(Protocol.HTTP_1_1).body(body.toResponseBody()).build()
        }.build()
        val target = mutableStateOf<Long?>(null)
        val file = mutableStateOf("one")
        ui.setContent {
            Box(Modifier.fillMaxSize().background(Color.Blue)) {
                TvSeekPreview(client, "http://stream1.karelia.pro/hls/01/${file.value}.mp4/index.m3u8", target.value, 0)
            }
        }
        assertTrue(center().blue > 0.95f)
        repeat(2) {
            ui.runOnIdle { target.value = 1_000 }
            ui.waitUntil(5000) { center().red > 0.75f }
            ui.mainClock.advanceTimeBy(400)
            assertTrue(center().red > 0.9f)
            ui.runOnIdle { target.value = null }
            assertTrue(center().blue > 0.95f)
        }
        assertEquals(1, reads.get())
        ui.runOnIdle { target.value = 2_000 }
        ui.waitUntil(2000) { center().red > 0.75f }
        ui.runOnIdle { file.value = "other" }
        ui.waitUntil(2000) { other.count == 0L }
        val waiting = center()
        assertTrue(waiting.blue in 0.4f..0.9f && waiting.red < 0.05f)
        ui.runOnIdle { target.value = null }
        release.countDown()
        ui.waitUntil(3000) { client.dispatcher.runningCallsCount() == 0 }
        assertTrue(center().blue > 0.95f)
    }

    @Test fun stoppingCancelsIndexWithoutWaitingForAnotherFrame() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        val started = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            started.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.sleep(10)
            if (chain.call().isCanceled()) cancelled.countDown()
            throw java.io.IOException("stopped")
        }.build()
        ui.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        ui.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                TvSeekPreview(client, "http://stream1.karelia.pro/hls/01/a.mp4/index.m3u8", null, 0, ready = true)
            }
        }
        ui.mainClock.advanceTimeBy(1200)
        assertTrue(started.await(3, TimeUnit.SECONDS))
        // После ON_STOP кадры композиции могут уже не приходить.
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
            assertTrue(cancelled.await(500, TimeUnit.MILLISECONDS))
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test fun temporaryIndexFailureRecoversDuringTheSameHold() {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets.open("preview-red.ts")
            .use { it.readBytes() }
        val attempts = AtomicInteger()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val index = chain.request().url.encodedPath.endsWith(".m3u8")
            if (index && attempts.incrementAndGet() == 1) throw java.io.IOException("offline")
            val body = if (index) playlist.encodeToByteArray() else bytes
            Response.Builder().request(chain.request()).code(200).message("OK")
                .protocol(Protocol.HTTP_1_1).body(body.toResponseBody()).build()
        }.build()
        val target = mutableStateOf(1_000L)
        ui.setContent {
            Box(Modifier.fillMaxSize().background(Color.Blue)) {
                TvSeekPreview(client, "http://stream1.karelia.pro/hls/01/a.mp4/index.m3u8", target.value, 0)
            }
        }
        ui.waitUntil(3000) { attempts.get() == 1 && client.dispatcher.runningCallsCount() == 0 }
        repeat(5) {
            ui.runOnIdle { target.value += 1_000 }
            ui.mainClock.advanceTimeBy(250)
        }
        ui.waitUntil(3000) { center().red > 0.75f }
        assertEquals(2, attempts.get())
    }
}
