package tv.citylink.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import tv.citylink.app.data.api.CityLinkApi
import tv.citylink.app.data.api.dto.AppVersionDto
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class UpdateRepository(
    private val api: CityLinkApi,
    private val client: OkHttpClient,
    private val serverUrl: String,
) {
    /**
     * `Ok(null)` — на сервере ничего не опубликовано: 404 или сервер старой версии
     * без эндпоинта (на неизвестный путь отдаёт HTML SPA → ответ не парсится).
     */
    suspend fun latest(): Result<AppVersionDto?> = when (val r = runCatchingApi { api.appVersion() }) {
        is Result.Ok -> r
        is Result.Err -> if (r.code == 404 || r.message == UNPARSABLE) Result.Ok(null) else r
    }

    private companion object { const val UNPARSABLE = "Некорректный ответ сервера" }

    private class ChecksumMismatch : Exception()

    suspend fun download(dto: AppVersionDto, dest: File, onProgress: (Float) -> Unit = {}): Result<File> = try {
        downloadChecked(dto, dest, onProgress)
    } catch (e: ChecksumMismatch) {
        Result.Err("Контрольная сумма не совпала — скачайте ещё раз")
    }

    private suspend fun downloadChecked(dto: AppVersionDto, dest: File, onProgress: (Float) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            runCatchingApi {
                val url = serverUrl.toHttpUrl().resolve(dto.url) ?: throw IOException("bad url")
                client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("empty body")
                    val total = body.contentLength()
                    val digest = MessageDigest.getInstance("SHA-256")
                    dest.outputStream().use { out ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                done += n
                                if (total > 0) onProgress(done.toFloat() / total)
                            }
                        }
                    }
                    val hex = digest.digest().joinToString("") { "%02x".format(it) }
                    if (dto.sha256.isNotEmpty() && !hex.equals(dto.sha256, ignoreCase = true)) {
                        dest.delete()
                        throw ChecksumMismatch()
                    }
                    dest
                }
            }
        }
}
