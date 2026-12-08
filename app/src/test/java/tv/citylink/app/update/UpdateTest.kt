package tv.citylink.app.update

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.HttpException
import retrofit2.Response
import tv.citylink.app.data.NetworkModule
import tv.citylink.app.data.Result
import tv.citylink.app.data.UpdateRepository
import tv.citylink.app.data.api.dto.AppVersionDto
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule
import java.security.MessageDigest

class UpdateViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    @get:Rule val tmp = TemporaryFolder()
    private val api = FakeApi()
    private var lastCheck = 0L
    private val installed = mutableListOf<java.io.File>()

    private fun vm(now: Long = 100 * HOUR) = UpdateViewModel(
        UpdateRepository(api, NetworkModule.okHttp(tmp.root), "http://localhost/"),
        currentVersion = 1,
        now = { now },
        lastCheck = { lastCheck },
        setLastCheck = { lastCheck = it },
        cacheDir = tmp.root,
        install = { installed += it },
    )

    @Test fun newerVersionAvailable() = runTest(main.dispatcher) {
        api.onAppVersion = { AppVersionDto(versionCode = 5, versionName = "0.5.0", url = "/app/citylinktv.apk") }
        val vm = vm()
        vm.checkNow(); advanceUntilIdle()
        assertEquals(UpdateState.Available(AppVersionDto(5, "0.5.0", "/app/citylinktv.apk")), vm.state.value)
    }

    @Test fun sameVersionIdle() = runTest(main.dispatcher) {
        api.onAppVersion = { AppVersionDto(versionCode = 1) }
        val vm = vm()
        vm.checkNow(); advanceUntilIdle()
        assertEquals(UpdateState.UpToDate, vm.state.value)
    }

    @Test fun notPublishedIdle() = runTest(main.dispatcher) {
        api.onAppVersion = { throw HttpException(Response.error<Any>(404, "".toResponseBody())) }
        val vm = vm()
        vm.checkNow(); advanceUntilIdle()
        assertEquals(UpdateState.UpToDate, vm.state.value)
    }

    @Test fun oldServerWithoutEndpointIsUpToDate() = runTest(main.dispatcher) {
        // старый сервер отдаёт на неизвестный путь HTML SPA (200) → парсинг падает
        api.onAppVersion = { throw kotlinx.serialization.SerializationException("html") }
        val vm = vm()
        vm.checkNow(); advanceUntilIdle()
        assertEquals(UpdateState.UpToDate, vm.state.value)
    }

    @Test fun checkThrottled6h() = runTest(main.dispatcher) {
        api.onAppVersion = { AppVersionDto(versionCode = 1) }
        lastCheck = 100 * HOUR - HOUR
        val vm = vm()
        vm.checkOnStart(); advanceUntilIdle()
        assertEquals(UpdateState.Idle, vm.state.value)
        lastCheck = 100 * HOUR - 7 * HOUR
        vm.checkOnStart(); advanceUntilIdle()
        assertEquals(UpdateState.UpToDate, vm.state.value)
        assertEquals(100 * HOUR, lastCheck)
    }

    private companion object { const val HOUR = 3_600_000L }
}

class UpdateDownloadTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    @Test fun downloadVerifiesSha() = runTest {
        val server = MockWebServer()
        val bytes = "PK-fake-apk".toByteArray()
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        server.enqueue(MockResponse().setBody(Buffer().write(bytes)))
        server.start()
        val repo = UpdateRepository(FakeApi(), NetworkModule.okHttp(tmp.root), server.url("/").toString())

        val ok = repo.download(AppVersionDto(url = "/app/citylinktv.apk", sha256 = sha(bytes)), tmp.root.resolve("a.apk"))
        assertTrue(ok is Result.Ok)
        assertEquals("/app/citylinktv.apk", server.takeRequest().path)

        val bad = repo.download(AppVersionDto(url = "/app/citylinktv.apk", sha256 = "deadbeef"), tmp.root.resolve("b.apk"))
        assertEquals(Result.Err("Контрольная сумма не совпала — скачайте ещё раз"), bad)
        assertTrue(!tmp.root.resolve("b.apk").exists())
        server.shutdown()
    }
}
