package tv.citylink.app.lists.api

import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*

/** Только адрес конкретного интерфейса и его собственная подсеть, без wildcard и маршрутизации из других LAN. */
internal data class ListNetwork(val address: Inet4Address, val prefix: Int) {
    init {
        require(prefix in 1..32 && (address.isSiteLocalAddress || address.isLoopbackAddress))
    }

    fun accepts(peer: InetAddress): Boolean {
        if (peer !is Inet4Address) return false
        if (address.isLoopbackAddress) return address == peer
        if (!peer.isSiteLocalAddress) return false
        val mask = -1 shl (32 - prefix)
        return (ByteBuffer.wrap(address.address).int xor ByteBuffer.wrap(peer.address).int) and mask == 0
    }
}

/** Клиентам API списков разрешены только прямые запросы вне браузера. */
internal class ListHttpServer(
    network: ListNetwork,
    port: Int = PORT,
    private val handle: suspend (ListRequest) -> ListResponse,
) : LanHttpServer(network, port, maxBody = 128 * 1024) {
    val url = "$origin/api/v1"

    override fun checkHeaders(method: String, fields: Map<String, String>) {
        if (fields.keys.any { it == "origin" || it == "referer" || it.startsWith("sec-fetch-") } ||
            method != "GET" && fields["x-citylink"] != "lists"
        ) throw ListProblem(403, "Проверьте Host и заголовок X-CityLink")
    }

    override suspend fun respond(request: ListRequest) = LanResponse(handle(request))

    companion object {
        const val PORT = 18787
    }
}

internal class LanResponse(
    val bytes: ByteArray,
    val type: String,
    val status: Int = 200,
    val etag: String? = null,
    val finish: Boolean = false,
) {
    constructor(json: ListResponse) : this(json.body.toByteArray(), "application/json", json.status, json.etag)
}

/** Один запрос на соединение. Каждый сервис слушает свой сокет и проверяет заголовки до чтения тела. */
internal abstract class LanHttpServer(
    private val network: ListNetwork,
    port: Int,
    private val maxBody: Int,
    private val maxClients: Int = 4,
) : Closeable {
    private val server = ServerSocket().apply {
        reuseAddress = true
        try {
            bind(InetSocketAddress(network.address, port), 4)
        } catch (e: Exception) {
            close()
            throw e
        }
    }
    private val host = "${network.address.hostAddress}:${server.localPort}"
    protected val origin = "http://$host"
    private val clients = ConcurrentHashMap.newKeySet<Socket>()

    protected abstract fun checkHeaders(method: String, fields: Map<String, String>)
    protected abstract suspend fun respond(request: ListRequest): LanResponse
    protected open val pageHeaders: String = ""

    suspend fun serve() = coroutineScope {
        // join отменяется даже во время блокирующего accept/read. finally освобождает порт и сокеты.
        val worker = launch(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (e: IOException) {
                    if (server.isClosed) break else throw e
                }
                if (!network.accepts(socket.inetAddress) || clients.size >= maxClients) {
                    socket.close()
                    continue
                }
                clients.add(socket)
                if (server.isClosed || !isActive) {
                    clients.remove(socket)
                    socket.close()
                    break
                }
                launch {
                    try {
                        socket.use { exchange(it) }
                    } catch (_: IOException) {
                        // Клиент отключился или не завершил запрос.
                    } finally {
                        clients.remove(socket)
                    }
                }
            }
            // Если сервер завершил работу сам, остановить и другие запросы, уже дошедшие до обработчика.
            coroutineContext.cancelChildren()
        }
        try { worker.join() } finally { close() }
    }

    private suspend fun exchange(socket: Socket) = coroutineScope {
        socket.soTimeout = 5_000
        // Таймаут чтения ограничивает паузу между байтами, этот таймер ограничивает запрос целиком.
        val reading = launch { delay(12_000); socket.close() }
        val response = try {
            val request = try { parse(socket) } finally { reading.cancel() }
            ensureActive()
            withTimeoutOrNull(150_000) { respond(request) }
                ?: LanResponse(ListResponse.error(504, "Время ожидания истекло"))
        } catch (e: ListProblem) {
            LanResponse(ListResponse.error(e.status, e.reason))
        } catch (_: CharacterCodingException) {
            LanResponse(ListResponse.error(400, "Нужен UTF-8"))
        }
        val sending = launch { delay(10_000); socket.close() }
        try {
            val bytes = response.bytes
            val headers = buildString {
                append("HTTP/1.1 ${response.status} ${if (response.status < 300) "OK" else "Error"}\r\n")
                append("Content-Type: ${response.type}; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n")
                append("Cache-Control: no-store\r\nConnection: close\r\nX-Content-Type-Options: nosniff\r\n")
                append(pageHeaders)
                response.etag?.let { append("ETag: $it\r\n") }
                append("\r\n")
            }
            socket.getOutputStream().apply { write(headers.toByteArray()); write(bytes); flush() }
        } finally {
            sending.cancel()
            // Сохранение уже завершилось, даже если браузер не дождался ответа.
            if (response.finish) close()
        }
    }

    private fun parse(socket: Socket): ListRequest {
        fun malformed(): Nothing = throw ListProblem(400, "Некорректный запрос")
        val input = DataInputStream(socket.getInputStream().buffered())
        val header = StringBuilder()
        while (!header.endsWith("\r\n\r\n")) {
            if (header.length >= 8192) throw ListProblem(431, "Слишком длинные заголовки")
            val byte = input.read()
            if (byte !in 32..126 && byte != 10 && byte != 13 && byte != 9) malformed()
            header.append(byte.toChar())
        }
        val lines = header.dropLast(4).toString().split("\r\n")
        val request = lines.first().split(' ')
        if (request.size != 3 || request[2] != "HTTP/1.1") malformed()
        val (method, target) = request
        if (!target.startsWith('/') || '#' in target || '\\' in target || target.any { it.isISOControl() }) malformed()
        val fields = mutableMapOf<String,String>()
        for (line in lines.drop(1)) {
            val name = line.substringBefore(':').lowercase()
            if (':' !in line || !HEADER.matches(name) || name in fields || '\r' in line || '\n' in line) malformed()
            fields[name] = line.substringAfter(':').trim()
        }
        if (fields["host"] != host || fields.keys.any { it == "forwarded" || it.startsWith("x-forwarded-") })
            throw ListProblem(403, "Проверьте адрес телевизора")
        checkHeaders(method, fields)
        if ("transfer-encoding" in fields || "content-encoding" in fields || "expect" in fields) malformed()
        val length = fields["content-length"]?.let {
            if (it.isEmpty() || it.any { c -> c !in '0'..'9' }) malformed()
            it.toIntOrNull() ?: malformed()
        } ?: 0
        if (length > maxBody) throw ListProblem(413, "Слишком большой запрос")
        if (method == "PATCH" || method == "POST") {
            if (length == 0) throw ListProblem(411, "Нужен Content-Length")
            if (!fields["content-type"]?.substringBefore(';')?.trim().equals("application/json", true)) {
                throw ListProblem(415, "Нужен application/json")
            }
        } else if (length != 0) malformed()
        val bytes = ByteArray(length)
        input.readFully(bytes)
        val body = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        return ListRequest(method, target, body, fields["if-match"])
    }

    override fun close() {
        server.close()
        clients.forEach { runCatching { it.close() } }
    }

    companion object {
        private val HEADER = Regex("[a-z0-9-]+")
    }
}
