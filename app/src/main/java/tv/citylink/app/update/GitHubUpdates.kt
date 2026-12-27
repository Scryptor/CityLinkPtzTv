package tv.citylink.app.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

internal data class Release(val version: String, val notes: String, val size: Long, val sha256: String)

internal interface ReleaseSource {
    suspend fun latest(): Release?
    suspend fun download(release: Release, progress: (Int) -> Unit)
    suspend fun verifiedApk(release: Release): File
}

internal class UpdateFailure(message: String) : IOException(message)

private const val REPO = "Scryptor/CityLinkPtzTv"
private const val APK = "app-standalone-release.apk"
private const val SUMS = "SHA256SUMS"
private const val ASSETS = "https://github.com/$REPO/releases/download"
private val semanticVersion = Regex("""(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})""")
private val checksumLine = Regex("""([a-fA-F0-9]{64}) [ *]\Q$APK\E""")
private val json = Json { ignoreUnknownKeys = true }

@Serializable
private data class Metadata(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val body: String? = null,
    val assets: List<Asset>,
)

@Serializable
private data class Asset(
    val name: String,
    val state: String,
    val size: Long,
    val digest: String? = null,
    @SerialName("browser_download_url") val url: String,
)

private fun invalid(): Nothing = throw UpdateFailure("Некорректный релиз на GitHub")

private fun versionParts(version: String): List<Int> =
    semanticVersion.matchEntire(version)?.groupValues?.drop(1)?.map(String::toInt) ?: invalid()

/** В диалоге показываем первый раздел описания релиза без Markdown и инструкций по установке. */
private fun changes(body: String?): String = body.orEmpty().lineSequence()
    .map(String::trim).filter(String::isNotEmpty)
    .takeWhile { it != "## Установка" && it != "## Обновление" }
    .take(6).joinToString("\n") { line ->
        line.trimStart('#', ' ').replace("**", "").replace("`", "")
            .replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
            .replace(Regex("^[*-] "), "• ")
    }.take(600)

/** Отдельный каталог в cacheDir. URL привязаны к тегу, даже если latest сменился за время загрузки. */
internal class GitHubUpdates(
    client: OkHttpClient,
    private val directory: File,
    private val currentVersion: String,
    private val verifyPackage: (File, String) -> Boolean,
) : ReleaseSource {
    private val lock = Mutex()
    private val http = client.newBuilder()
        .followSslRedirects(false)
        .readTimeout(30, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val url = chain.request().url
            if (!url.isHttps || url.port != 443 ||
                !(url.host == "api.github.com" || url.host == "github.com" || url.host.endsWith(".githubusercontent.com"))
            ) invalid()
            chain.proceed(chain.request())
        }.build()

    override suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val raw = text("https://api.github.com/repos/$REPO/releases/latest", 512 * 1024L)
        val meta = try {
            json.decodeFromString<Metadata>(raw)
        } catch (_: IllegalArgumentException) {
            invalid()
        }
        if (meta.draft || meta.prerelease) return@withContext null
        if (!meta.tag.startsWith("v")) invalid()
        val version = meta.tag.drop(1)
        val diff = versionParts(version).zip(versionParts(currentVersion)).firstOrNull { (a, b) -> a != b }
        if (diff == null || diff.first < diff.second) {
            lock.withLock { cleanExcept(null) }
            return@withContext null
        }

        fun asset(name: String): Asset = meta.assets.singleOrNull { it.name == name }
            ?.takeIf { it.state == "uploaded" && it.url == "$ASSETS/${meta.tag}/$name" } ?: invalid()

        val apk = asset(APK)
        if (apk.size !in 1..300L * 1024 * 1024) invalid()
        val hash = text(asset(SUMS).url, 16 * 1024L).lineSequence()
            .mapNotNull { checksumLine.matchEntire(it)?.groupValues?.get(1) }.singleOrNull()?.lowercase()
            ?: throw UpdateFailure("Нет контрольной суммы APK")
        if (apk.digest != null && !apk.digest.equals("sha256:$hash", ignoreCase = true)) {
            throw UpdateFailure("Контрольные суммы релиза не совпадают")
        }
        Release(version, changes(meta.body), apk.size, hash)
    }

    override suspend fun download(release: Release, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        lock.withLock {
            val dest = file(release)
            directory.mkdirs()
            cleanExcept(dest)
            if (dest.isFile && valid(dest, release)) {
                progress(100)
                return@withLock
            }
            dest.delete()
            val temp = File.createTempFile("download-", ".apk", directory)
            try {
                val url = "$ASSETS/v${release.version}/$APK"
                val checksum = get(url) { body ->
                    if (body.contentLength() >= 0 && body.contentLength() != release.size) invalid()
                    temp.outputStream().use { out -> checksum(body.byteStream(), release.size, out, progress) }
                }
                checkPackage(temp, release, checksum)
                currentCoroutineContext().ensureActive()
                if (!temp.renameTo(dest)) throw UpdateFailure("Не удалось сохранить APK")
                progress(100)
            } finally {
                temp.delete()
            }
        }
    }

    override suspend fun verifiedApk(release: Release): File = withContext(Dispatchers.IO) {
        lock.withLock {
            val file = file(release)
            if (!valid(file, release)) {
                file.delete()
                throw UpdateFailure("Скачайте обновление заново")
            }
            file
        }
    }

    private fun file(release: Release) = directory.resolve("${release.sha256}.apk")

    private fun cleanExcept(keep: File?) {
        directory.listFiles()?.filter { it != keep && it.extension == "apk" }?.forEach { it.delete() }
    }

    private suspend fun valid(file: File, release: Release): Boolean = try {
        checkPackage(file, release, file.inputStream().use { checksum(it, release.size) })
        true
    } catch (_: IOException) {
        false
    }

    private fun checkPackage(file: File, release: Release, checksum: String) {
        if (checksum != release.sha256) throw UpdateFailure("Контрольная сумма APK не совпала")
        if (!verifyPackage(file, release.version)) throw UpdateFailure("Неверная подпись или версия APK")
    }

    private suspend fun checksum(
        input: InputStream,
        size: Long,
        output: OutputStream? = null,
        progress: ((Int) -> Unit)? = null,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        var percent = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > size) invalid()
            output?.write(buffer, 0, n)
            digest.update(buffer, 0, n)
            val next = (total * 100 / size).toInt()
            if (next != percent && next < 100) progress?.invoke(next)
            percent = next
        }
        if (total != size) invalid()
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun text(url: String, limit: Long): String = get(url) { body ->
        if (body.source().request(limit + 1)) invalid()
        body.string()
    }

    private inline fun <T> get(url: String, read: (ResponseBody) -> T): T {
        val request = Request.Builder().url(url).header("User-Agent", "CityLinkPtzTv/$currentVersion").build()
        return http.newCall(request).execute().use { response ->
            if (response.code == 403 || response.code == 429) throw UpdateFailure("Лимит GitHub, попробуйте позже")
            if (!response.isSuccessful) throw UpdateFailure("GitHub недоступен (HTTP ${response.code})")
            read(response.body ?: invalid())
        }
    }
}
