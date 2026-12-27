package tv.citylink.app.update

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest

class GitHubUpdatesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val apk = "signed-apk"
    private val digest = MessageDigest.getInstance("SHA-256").digest(apk.toByteArray()).joinToString("") { "%02x".format(it) }
    private val name = "app-standalone-release.apk"
    private val base = "https://github.com/Scryptor/CityLinkPtzTv/releases/download/v0.1.10"
    private val metadata = """
        {
          "tag_name":"v0.1.10","draft":false,"prerelease":false,
          "body":"## Новое\n\n- **Камеры**\n- [Фильтры](https://example.org)\n\n## Установка\nИнструкции",
          "assets":[
            {"name":"$name","state":"uploaded","size":10,"digest":"sha256:$digest","browser_download_url":"$base/$name"},
            {"name":"SHA256SUMS","state":"uploaded","size":93,"browser_download_url":"$base/SHA256SUMS"}
          ],
          "extra_field":true
        }
    """.trimIndent()
    private val calls = mutableListOf<String>()
    private var response = metadata
    private var sums = "$digest  $name\n"
    private var bytes = apk
    private var trusted = true
    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url.toString()
        calls += url
        val body = when (url) {
            "https://api.github.com/repos/Scryptor/CityLinkPtzTv/releases/latest" -> response
            "$base/SHA256SUMS" -> sums
            "$base/$name" -> bytes
            else -> error("Unexpected URL $url")
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(200).message("OK").body(body.toResponseBody()).build()
    }.build()
    private fun source(version: String = "0.1.9") = GitHubUpdates(client, tmp.root, version) { file, expected ->
        trusted && file.readText() == apk && expected == "0.1.10"
    }

    private suspend fun rejected(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected a rejected release")
        } catch (_: IOException) {
            // Отказ ожидается до передачи файла установщику.
        }
    }

    @Test fun comparesNumericPartsAndShowsOnlyChanges() = runTest {
        val next = source().latest()!!
        assertEquals("0.1.10", next.version)
        assertEquals("Новое\n• Камеры\n• Фильтры", next.notes)
        assertEquals(digest, next.sha256)
        assertFalse(calls.contains("$base/$name"))
        assertNull(source("0.1.10").latest())
        assertNull(source("0.2.0").latest())
        assertNull(source("1.0.0").latest())
    }

    @Test fun skipsDraftAndPreviewAndRejectsBadTagOrUntrustedAsset() = runTest {
        for (field in listOf("draft", "prerelease")) {
            response = metadata.replace("\"$field\":false", "\"$field\":true")
            assertNull(source().latest())
        }
        for (bad in listOf(
            metadata.replace("v0.1.10", "v0.1.10-rc1"),
            metadata.replace("https://github.com", "https://github.com.example.org"),
            metadata.replace("uploaded", "open"),
            metadata.replace(name, "unrelated.apk"),
            metadata.replace("\"size\":10", "\"size\":0"),
        )) {
            response = bad
            rejected { source().latest() }
        }
        assertTrue(calls.all { it.endsWith("/latest") })
    }

    @Test fun checksumIsMandatoryAndBelongsToTheExactReleaseApk() = runTest {
        sums = "0".repeat(64) + "  $name\n"
        rejected { source().latest() }
        response = metadata.replace("\"sha256:$digest\"", "null")
        for (bad in listOf("", "$digest  other.apk", "$digest  $name.bak", "$digest  $name\n$digest  $name")) {
            sums = bad
            rejected { source().latest() }
        }
        sums = "$digest  other.apk\r\n$digest *$name\r\n"
        assertEquals(digest, source().latest()!!.sha256)
        assertFalse(calls.contains("$base/$name"))
    }

    @Test fun reusesVerifiedCacheAcrossLaunchesAndRechecksBeforeInstall() = runTest {
        val release = source().latest()!!
        val progress = mutableListOf<Int>()
        source().download(release) { progress += it }
        assertEquals(100, progress.last())
        source().download(release) {}
        assertEquals(1, calls.count { it.endsWith("/$name") })
        val dest = source().verifiedApk(release)
        assertEquals(apk, dest.readText())
        trusted = false
        rejected { source().verifiedApk(release) }
        assertFalse(dest.exists())
        trusted = true
        source().download(release) {}
        dest.writeText("broken-apk")
        rejected { source().verifiedApk(release) }
        assertFalse(dest.exists())
    }

    @Test fun neverKeepsPartialCorruptOrUntrustedApksAndCanRetry() = runTest {
        val release = source().latest()!!
        for (body in listOf("cut", "broken-apk", apk + "!", apk)) {
            bytes = body
            trusted = body != apk
            rejected { source().download(release) {} }
            assertTrue(tmp.root.listFiles()!!.isEmpty())
        }
        trusted = true
        source().download(release) {}
        assertEquals(apk, source().verifiedApk(release).readText())
        assertNull(source("0.1.10").latest())
        assertTrue(tmp.root.listFiles()!!.isEmpty())
    }

    @Test fun requiresSameApplicationAndSignersMatchingTagAndGreaterVersionCode() {
        val installed = ApkIdentity("tv.citylink.app.local", "0.1.9", 10L, setOf("own"))
        val next = installed.copy(version = "0.1.10", code = 11L)
        assertTrue(installed.accepts(next, "0.1.10"))
        for (bad in listOf(
            next.copy(packageName = "other"), next.copy(version = "0.1.11"), next.copy(code = 10L),
            next.copy(code = 9L), next.copy(signers = emptySet()), next.copy(signers = setOf("other")),
            next.copy(signers = setOf("own", "other")),
        )) assertFalse(installed.accepts(bad, "0.1.10"))
        assertFalse(installed.copy(signers = emptySet()).accepts(next.copy(signers = emptySet()), "0.1.10"))
    }
}
