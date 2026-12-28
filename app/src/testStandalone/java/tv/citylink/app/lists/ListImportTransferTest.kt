package tv.citylink.app.lists

import java.net.InetAddress
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test

class ListImportTransferTest {
    @Test fun requiresThisSessionsAddressAndStopsAfterOneConfirmedUpload() = runBlocking {
        val http = OkHttpClient()
        val server = ListTransfer(InetAddress.getByName("127.0.0.1"))
        val waiting = async(Dispatchers.IO) { server.receive() }
        val data = "Мстители (2012)".toByteArray()
        fun send(url: String, origin: String? = null, body: ByteArray = data) = http.newCall(
            Request.Builder().url(url).apply { if (origin != null) header("Origin", origin) }
                .post(body.toRequestBody()).build()
        ).execute().use { it.code }
        try {
            assertEquals(404, send(server.url + "1"))
            assertEquals(403, send(server.url,"http://example.com"))
            assertEquals(413, send(server.url,body=ByteArray(2_097_153)))
            assertEquals(200,send(server.url))
            assertArrayEquals(data,withTimeout(3000) { waiting.await() })
            assertThrows(java.io.IOException::class.java) { send(server.url) }
            Unit
        } finally { server.close() }
    }

    @Test fun cancellingWhileAPhoneHasSentOnlyPartOfARequestClosesImmediately() = runBlocking {
        val s = ListTransfer(InetAddress.getByName("127.0.0.1"))
        val url = java.net.URI(s.url)
        val job = launch(Dispatchers.IO) { s.receive() }
        try {
            java.net.Socket(url.host, url.port).use { phone ->
                phone.getOutputStream().write("POST ${url.path} HTTP/1.1\r\n".toByteArray())
                delay(150)
                withTimeout(1200) { job.cancelAndJoin() }
                assertEquals(-1, phone.getInputStream().read())
            }
        } finally { s.close() }
    }

    @Test fun phoneCodeEncodesOnlyTheCurrentLocalAddress() {
        ListTransfer(InetAddress.getByName("127.0.0.1")).use { s ->
            val qr = s.qrCode
            val decoded = com.google.zxing.qrcode.decoder.Decoder().decode(qr)
            assertEquals(s.url, decoded.text)
            assertTrue(qr.size in 21..41)
        }
    }

    @Test fun closeUnblocksAWaitingReceiver() = runBlocking {
        val s = ListTransfer(InetAddress.getByName("127.0.0.1"))
        val job = launch(Dispatchers.IO) { try { s.receive() } catch (_: java.io.IOException) {} }
        s.close()
        withTimeout(2500) { job.join() }
    }
}
