package tv.citylink.app.lists.api

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test

class ListHttpServerTest {
    private fun ip(value: String) = InetAddress.getByName(value) as Inet4Address
    private val loopback = ListNetwork(ip("127.0.0.1"), 8)

    @Test fun acceptsOnlyTheInterfaceSubnet() {
        val lan = ListNetwork(ip("192.168.10.12"), 23)
        assertTrue(lan.accepts(ip("192.168.11.25")))
        assertFalse(lan.accepts(ip("192.168.12.21")))
        assertFalse(lan.accepts(ip("10.0.0.1")))
        assertFalse(lan.accepts(ip("203.0.113.19")))
        assertFalse(lan.accepts(ip("127.0.0.1")))
        assertFalse(lan.accepts(InetAddress.getByName("::1")))
        assertThrows(IllegalArgumentException::class.java) { ListNetwork(ip("0.0.0.0"), 24) }
        assertThrows(IllegalArgumentException::class.java) { ListNetwork(ip("203.0.113.19"), 24) }
        assertThrows(IllegalArgumentException::class.java) { ListNetwork(ip("192.168.0.10"), 0) }
        assertFalse(ListNetwork(ip("10.0.0.10"), 32).accepts(ip("10.0.0.11")))
    }

    @Test fun readsUtf8AndIfMatchOverHttpAndRejectsRequestsFromPages() = runBlocking {
        val http = OkHttpClient()
        val hits = AtomicInteger()
        val server = ListHttpServer(loopback,0) { req ->
            hits.incrementAndGet()
            ListResponse(200,req.body + req.ifMatch,"\"v2\"")
        }
        val task = launch(Dispatchers.IO) { server.serve() }
        val data = """{"name":"Люди Икс"}"""
        fun request(vararg headers: Pair<String,String>): Pair<Int,String> {
            val req = Request.Builder().url("${server.url}/lists/1")
                .header("X-CityLink","lists").header("If-Match","\"v1\"")
                .patch(data.toRequestBody("application/json".toMediaType()))
            for ((key,value) in headers) req.header(key,value)
            return http.newCall(req.build()).execute().use {
                if (it.code == 200) assertEquals("\"v2\"",it.header("ETag"))
                assertNull(it.header("Access-Control-Allow-Origin"))
                it.code to it.body!!.string()
            }
        }
        try {
            assertEquals(200 to "$data\"v1\"",request())
            assertEquals(403,request("Host" to "invalid.test").first)
            assertEquals(403,request("Origin" to "https://example.org").first)
            assertEquals(403,request("Sec-Fetch-Mode" to "cors").first)
            assertEquals(403,request("X-CityLink" to "other").first)
            assertEquals(403,request("X-Forwarded-For" to "10.0.0.8").first)
            assertEquals(1,hits.get())
        } finally {
            withTimeout(2500) { task.cancelAndJoin() }
        }
        assertThrows(IOException::class.java) { request() }
        Unit
    }

    @Test fun validatesBodyFramingAndStopsWhileReadingASlowRequest() = runBlocking {
        val server = ListHttpServer(loopback,0) { error("Request must have been rejected") }
        val task = launch(Dispatchers.IO) { server.serve() }
        val url = URI(server.url)
        val base = "POST /api/v1/lists HTTP/1.1\r\nHost: ${url.authority}\r\nX-CityLink: lists\r\n"
        fun check(status: Int, extra: String) {
            Socket(url.host,url.port).use {
                it.soTimeout = 3000
                it.getOutputStream().write((base + extra + "\r\n\r\n").toByteArray())
                val result = it.getInputStream().bufferedReader().readLine()
                assertTrue(result,result.startsWith("HTTP/1.1 $status "))
            }
        }
        try {
            check(400,"Content-Length: 2\r\nContent-Length: 3")
            check(400,"Transfer-Encoding: chunked\r\nContent-Length: 3")
            check(411,"Content-Type: application/json")
            check(413,"Content-Length: 200000")
            check(415,"Content-Length: 3\r\nContent-Type: text/plain")
            Socket(url.host,url.port).use { slow ->
                slow.soTimeout = 3000
                slow.getOutputStream().write(base.toByteArray())
                check(400,"Content-Length: -1")
                withTimeout(2500) { task.cancelAndJoin() }
                assertEquals(-1,slow.getInputStream().read())
            }
        } finally {
            task.cancelAndJoin()
        }
        ListHttpServer(loopback, url.port) { error("unexpected request") }.close()
    }
}
