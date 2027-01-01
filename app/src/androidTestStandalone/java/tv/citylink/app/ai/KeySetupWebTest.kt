package tv.citylink.app.ai

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.qrcode.decoder.Decoder
import java.net.Socket
import kotlin.coroutines.resume
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import tv.citylink.app.data.AiKeyPhase
import tv.citylink.app.data.AiKeyTransferState
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiReviewError

/** Real APK assets, LAN listener, QR and Android crypto. Only the provider is replaced. */
@RunWith(AndroidJUnit4::class)
class KeySetupWebTest {
    @Test fun qrAndRetry() = runBlocking { exercise(true) }
    @Test fun addressAndCode() = runBlocking { exercise(false) }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun exercise(qr: Boolean): Unit = withTimeout(30_000) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val states = Channel<AiKeyTransferState>(Channel.UNLIMITED)
        val model = if (qr) AiModel.FOUR else AiModel.ULTRA
        val received = mutableListOf<String>()
        val transfer = LocalKeyTransfer(context) { key, selected ->
            assertEquals(model, selected)
            received.add(key)
            delay(250)
            if (key == "wrong") throw AiReviewError("Тестовый отказ")
        }
        val running = async { transfer.receive(model) { states.trySend(it) } }
        val start = states.receive()
        assertEquals(AiKeyPhase.WAITING, start.phase)
        val url = if (qr) Decoder().decode(start.qrCode).text else start.url
        assertTrue(url.startsWith(start.url))
        val loaded = CompletableDeferred<Unit>()
        val page = withContext(Dispatchers.Main) {
            WebView(context).apply {
                settings.javaScriptEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) { loaded.complete(Unit) }
                }
                loadUrl(url)
            }
        }
        suspend fun evaluate(script: String): String = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                page.evaluateJavascript(script) { continuation.resume(it) }
            }
        }
        suspend fun waitFor(test: String) {
            repeat(60) {
                if (evaluate(test) == "true") return
                delay(100)
            }
            fail("Unexpected web state: " + evaluate("document.body.innerText"))
        }
        try {
            loaded.await()
            if (!qr) {
                waitFor("!document.getElementById('pair').hidden")
                evaluate("document.getElementById('code').value='${start.code}';document.getElementById('join').click()")
            }
            waitFor("!document.getElementById('entry').hidden")
            assertEquals("true", evaluate("location.hash === ''"))
            assertEquals(AiKeyPhase.CONNECTED, states.receive().phase)
            assertEquals(if (qr) "\"Key Secret\"" else "\"Authorization key\"", evaluate("document.getElementById('key-label').textContent"))
            if (qr) {
                evaluate("document.getElementById('key').value='wrong';document.getElementById('save').click()")
                waitFor("document.getElementById('key-error').textContent === 'Тестовый отказ'")
                assertEquals(AiKeyPhase.CHECKING, states.receive().phase)
                assertEquals("Тестовый отказ", states.receive().problem)
            }
            evaluate("document.getElementById('key').value='example';document.getElementById('save').click()")
            waitFor("document.getElementById('status-title').textContent === 'Ключ сохранён'")
            running.await()
            assertEquals(AiKeyPhase.CHECKING, states.receive().phase)
            assertEquals(if (qr) listOf("wrong", "example") else listOf("example"), received)
            assertEquals("true", evaluate("document.getElementById('key').value === ''"))
            val endpoint = java.net.URI(start.url)
            assertThrows(java.io.IOException::class.java) { Socket(endpoint.host, endpoint.port).close() }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { page.destroy() }
            running.cancel()
        }
    }
}
