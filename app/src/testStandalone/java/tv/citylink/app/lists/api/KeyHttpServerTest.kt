package tv.citylink.app.lists.api

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test

class KeyHttpServerTest {
    private val local = ListNetwork(InetAddress.getByName("127.0.0.1") as Inet4Address, 8)
    private val http = OkHttpClient()
    private val saved = """{"saved":true}"""

    private fun exercise(
        submit: suspend (String) -> KeyReply = { error("Unexpected submission") },
        test: suspend (URI, Job) -> Unit,
    ) = runBlocking<Unit> {
        KeyHttpServer(local, { it.toByteArray() }, submit).use { server ->
            val task = launch(Dispatchers.IO) { server.serve() }
            try {
                test(URI(server.url), task)
            } finally {
                withTimeout(3_000) { task.cancelAndJoin() }
            }
        }
    }

    @Test fun onlyTheFourPublicResourcesAreServedWithoutCachingOrCrossOriginAccess() = exercise { url, _ ->
        val resources = mapOf(
            "/" to "text/html", "/style.css" to "text/css", "/page.js" to "text/javascript",
            "/secure.js" to "text/javascript",
        )
        for ((path, type) in resources) {
            val request = Request.Builder().url("$url$path").header("Sec-Fetch-Site", "same-origin")
                .header("Referer", "$url/").build()
            http.newCall(request).execute().use {
                assertEquals(200, it.code)
                assertEquals("$type; charset=utf-8", it.header("Content-Type"))
                assertEquals("no-store", it.header("Cache-Control"))
                assertEquals("nosniff", it.header("X-Content-Type-Options"))
                assertEquals("DENY", it.header("X-Frame-Options"))
                assertTrue(it.header("Content-Security-Policy")!!.contains("default-src 'none'"))
                assertNull(it.header("Access-Control-Allow-Origin"))
                assertEquals(if (path == "/") "index.html" else path.drop(1), it.body!!.string())
            }
        }
        for (path in listOf("/submit", "/index.html", "/page.js?query", "/api/v1", "/favicon.ico")) {
            http.newCall(Request.Builder().url("$url$path").build()).execute().use {
                assertEquals(404, it.code)
            }
        }
    }

    private fun request(url: URI, headers: String): Socket = Socket(url.host, url.port).apply {
        soTimeout = 3_000
        getOutputStream().write(headers.toByteArray())
    }

    @Test fun validatesRequestBeforeReadingPayload() = exercise { url, _ ->
        val host = "Host: ${url.authority}\r\n"
        val post = "POST /submit HTTP/1.1\r\n"
        val origin = "Origin: $url\r\n"
        val prefix = post + host + origin
        fun check(status: Int, headers: String) {
            request(url, "$headers\r\n").use {
                val line = it.getInputStream().bufferedReader().readLine()
                assertTrue(line, line.startsWith("HTTP/1.1 $status "))
            }
        }
        check(403, post + host)
        check(403, post + "Host: other.test\r\n" + origin)
        check(403, post + host + "Origin: null\r\n")
        check(403, post + host + "Origin: http://other.test\r\n")
        check(403, prefix + "Referer: http://other.test/\r\n")
        check(403, prefix + "X-Forwarded-For: 127.0.0.1\r\n")
        check(403, prefix + "Sec-Fetch-Site: cross-site\r\n")
        check(400, prefix + origin)
        check(400, prefix + "Transfer-Encoding: chunked\r\n")
        check(411, prefix)
        check(413, prefix + "Content-Length: 8193\r\n")
        check(415, prefix + "Content-Length: 2\r\nContent-Type: text/plain\r\n")
        check(405, "OPTIONS /submit HTTP/1.1\r\n" + host)
    }

    @Test fun retriesThenFlushesFinalResponseAndStopsOtherClients() {
        val calls = AtomicInteger()
        val retry = """{"error":"Повторите попытку"}"""
        val payload = """{"request":"проверка"}"""
        exercise({
            assertEquals(payload, it)
            if (calls.incrementAndGet() == 1) KeyReply(retry) else KeyReply(saved, true)
        }) { url, task ->
            val submission = Request.Builder().url("$url/submit").header("Origin", url.toString())
                .header("Sec-Fetch-Site", "same-origin")
                .post(payload.toRequestBody("application/json".toMediaType())).build()
            fun post() = http.newCall(submission).execute().use {
                assertEquals(200, it.code)
                assertNull(it.header("Access-Control-Allow-Origin"))
                assertEquals("no-store", it.header("Cache-Control"))
                it.body!!.string()
            }
            request(url, "GET / HTTP/1.1\r\n").use { slow ->
                assertEquals(retry, post())
                assertEquals(saved, post())
                withTimeout(3_000) { task.join() }
                assertEquals(-1, slow.getInputStream().read())
                assertThrows(IOException::class.java) { Socket(url.host, url.port).close() }
            }
        }
        assertEquals(2, calls.get())
    }

    @Test fun savedRequestStillEndsSessionIfBrowserDisconnected() {
        val received = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        exercise({
            received.complete(Unit)
            resume.await()
            KeyReply(saved, true)
        }) { url, task ->
            request(url, "POST /submit HTTP/1.1\r\nHost: ${url.authority}\r\nOrigin: $url\r\n" +
                "Content-Type: application/json\r\nContent-Length: 2\r\n\r\n{}").use {
                withTimeout(3_000) { received.await() }
                it.setSoLinger(true, 0)
            }
            resume.complete(Unit)
            withTimeout(3_000) { task.join() }
            assertThrows(IOException::class.java) { Socket(url.host, url.port).close() }
        }
    }
}
