package tv.citylink.app.lists

import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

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

    @Test fun closeUnblocksAWaitingReceiver() = runBlocking {
        val s = ListTransfer(InetAddress.getByName("127.0.0.1"))
        val job = launch(Dispatchers.IO) { try { s.receive() } catch (_: java.io.IOException) {} }
        s.close()
        withTimeout(2500) { job.join() }
    }
}
