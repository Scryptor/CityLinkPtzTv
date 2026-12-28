package tv.citylink.app.lists

import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import tv.citylink.app.data.ListReceiver
import tv.citylink.app.data.MAX_LIST_BYTES

/** Только импорт. Одна передача по одноразовой ссылке, без выдачи данных телевизора. */
internal class ListTransfer(address: InetAddress = localAddress()) : ListReceiver {
    private val path = "/" + SecureRandom().nextInt(1_000_000_000).toString().padStart(9,'0')
    private val server = ServerSocket(0, 2, address)
    private val host = "${address.hostAddress}:${server.localPort}"
    override val url = "http://$host$path"
    override val qrCode: Array<BooleanArray> by lazy {
        val bits = Encoder.encode(url, ErrorCorrectionLevel.M).matrix
        Array(bits.height) { y -> BooleanArray(bits.width) { x -> bits[x, y].toInt() != 0 } }
    }
    @Volatile private var client: Socket? = null

    override fun close() {
        server.close()
        client?.close()
    }

    override suspend fun receive(): ByteArray = withContext(Dispatchers.IO) {
        // Закрытие окна или таймаут прерывают и accept(), и чтение неполного запроса.
        suspendCancellableCoroutine { waiting ->
            waiting.invokeOnCancellation { close() }
            waiting.resumeWith(runCatching { receiveBlocking() })
        }
    }

    private fun receiveBlocking(): ByteArray {
        try {
            while (!server.isClosed) {
                val socket = server.accept()
                client = socket
                try {
                    socket.use {
                        if (server.isClosed) throw IOException("Приём завершён")
                        it.soTimeout = 5000
                        if (it.inetAddress.isSiteLocalAddress || it.inetAddress.isLoopbackAddress)
                            readRequest(it)?.let { bytes -> return bytes }
                    }
                } catch (_: IOException) {
                    // Телефон мог закрыть предварительное подключение, не отправив запрос.
                } finally { client = null }
            }
            throw IOException("Приём завершён")
        } finally { close() }
    }

    private fun readRequest(socket: Socket): ByteArray? {
        fun reply(code: Int, page: String = ""): ByteArray? {
            val body = page.toByteArray()
            val headers = "HTTP/1.1 $code ${if (code==200) "OK" else "Error"}\r\n" +
                "Content-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\nReferrer-Policy: no-referrer\r\n" +
                "X-Frame-Options: DENY\r\nX-Content-Type-Options: nosniff\r\n\r\n"
            socket.getOutputStream().apply { write(headers.toByteArray()); write(body); flush() }
            return null
        }
        val input = socket.getInputStream().buffered()
        val lines = input.headers() ?: return reply(400)
        val request = lines.first().split(' ')
        if (request.size != 3 || request[1] != path) return reply(404)
        val fields = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        if (fields["host"] != host || fields["origin"]?.let { it != "http://$host" } == true) return reply(403)
        if (request[0] == "GET") return reply(200, FORM)
        if (request[0] != "POST" || "transfer-encoding" in fields) return reply(400)
        val length = fields["content-length"]?.toIntOrNull() ?: return reply(411)
        if (length !in 1..MAX_LIST_BYTES) return reply(413)
        val data = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(data, offset, length - offset)
            if (n < 0) return null
            offset += n
        }
        reply(200)
        return data
    }

    private fun InputStream.headers(): List<String>? {
        val text = StringBuilder()
        while (text.length < 8192) {
            val b = read()
            if (b < 0) break
            text.append(b.toChar())
            if (b == 10 && text.endsWith("\r\n\r\n")) return text.dropLast(4).toString().split("\r\n")
        }
        return null
    }

    private companion object {
        fun localAddress(): InetAddress = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }
            ?: throw IOException("Нет подключения к домашней сети")

        const val FORM = """<!doctype html><html lang="ru"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Список для CityLinkTV</title>
<style>
body{background:#101014;color:#f9f9fa;font:17px/1.45 system-ui;margin:8vh auto;padding:0 18px;max-width:560px}
small{color:#7ed889;font-weight:700}h1{font-size:28px;margin:6px 0}p{color:#cbccd4}
textarea,input,button{display:block;box-sizing:border-box;width:100%;font:inherit;margin:18px 0}
textarea,button{color:inherit;padding:14px;border-radius:14px;border:1px solid #51515b;background:#232328}
button{background:#69ce7a;color:#102413;font-weight:650;border:none;cursor:pointer}
</style>
<small>CityLinkTV · Моё</small><h1>Передать список</h1>
<p>Вставьте названия по одному на строку или выберите файл TXT или PDF до 2 МБ. На телевизоре можно проверить порядок и совпадения.</p>
<textarea rows="7" aria-label="Список" placeholder="# Вечер кино
Первый мститель (2011)
Локи — сезон 2 (2023) | После Стражей"></textarea>
<input type="file" aria-label="Файл списка" accept=".txt,.pdf,text/plain,application/pdf">
<button>Отправить на телевизор</button><p role="status"></p>
<script>
const b=document.querySelector('button'), text=document.querySelector('textarea'),
file=document.querySelector('input'), msg=document.querySelector('[role=status]');
file.onchange=()=>text.disabled=!!file.files.length;
b.onclick=async()=>{
const data=file.files[0]||text.value.trim();
if(!data||data.size>2097152){msg.textContent='Добавьте текст или выберите файл до 2 МБ.';return}
b.disabled=true;
try{
const result=await fetch(location.pathname,{method:'POST',body:data});
if(!result.ok)throw Error();
msg.textContent='Получено. Завершите импорт на телевизоре.';
text.remove();file.remove();b.remove()
}catch(e){b.disabled=false;msg.textContent='Проверьте адрес на телевизоре и размер файла.'}
};
</script></html>"""
    }
}
