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

/** Один HTTP/1.1 запрос на соединение. Ни редиректов, ни маршрутов кроме API списков. */
internal class ListHttpServer(
    private val network: ListNetwork,
    port: Int = PORT,
    private val handle: suspend (ListRequest) -> ListResponse,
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
    val url = "http://$host/api/v1"
    private val clients = ConcurrentHashMap.newKeySet<Socket>()

    suspend fun serve() = coroutineScope {
        // join отменяется даже во время блокирующего accept/read. finally освобождает порт и сокеты.
        val worker = launch(Dispatchers.IO) {
            while (isActive && !server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (e: IOException) {
                    if (server.isClosed) break else throw e
                }
                if (!network.accepts(socket.inetAddress) || clients.size >= MAX_CLIENTS) {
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
            withTimeoutOrNull(150_000) { handle(request) }
                ?: ListResponse.error(504, "Каталог не ответил вовремя")
        } catch (e: ListProblem) {
            ListResponse.error(e.status, e.reason)
        } catch (_: CharacterCodingException) {
            ListResponse.error(400, "Нужен UTF-8")
        }
        val sending = launch { delay(10_000); socket.close() }
        try {
            val bytes = response.body.toByteArray()
            val headers = buildString {
                append("HTTP/1.1 ${response.status} ${if (response.status < 300) "OK" else "Error"}\r\n")
                append("Content-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n")
                append("Cache-Control: no-store\r\nConnection: close\r\nX-Content-Type-Options: nosniff\r\n")
                response.etag?.let { append("ETag: $it\r\n") }
                append("\r\n")
            }
            socket.getOutputStream().apply { write(headers.toByteArray()); write(bytes); flush() }
        } finally { sending.cancel() }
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
        // Обращение только по IP телевизора. Не разрешаем запросы из сторонних веб-страниц.
        if (fields["host"] != host || fields.keys.any {
                it == "origin" || it == "referer" || it == "forwarded" || it.startsWith("x-forwarded-") ||
                    it.startsWith("sec-fetch-")
            } || method != "GET" && fields["x-citylink"] != "lists") {
            throw ListProblem(403, "Проверьте Host и заголовок X-CityLink")
        }
        if ("transfer-encoding" in fields || "content-encoding" in fields || "expect" in fields) malformed()
        val length = fields["content-length"]?.let {
            if (it.isEmpty() || it.any { c -> c !in '0'..'9' }) malformed()
            it.toIntOrNull() ?: malformed()
        } ?: 0
        if (length > MAX_BODY) throw ListProblem(413, "Слишком большой запрос")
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
        const val PORT = 18787
        private const val MAX_CLIENTS = 4
        private const val MAX_BODY = 128 * 1024
        private val HEADER = Regex("[a-z0-9-]+")
    }
}
