package tv.citylink.app.camera

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class CameraRepositoryTest {
    private val web = MockWebServer()
    private val client = OkHttpClient()

    @After fun close() = web.shutdown()

    private fun repo() = CameraRepository { CitylinkCameraSource(client, web.url("/web/api/v2/")) }

    private fun enqueue(body: String, status: Int = 200) {
        web.enqueue(MockResponse().setResponseCode(status).setBody(body))
    }

    private fun initSession() {
        web.enqueue(MockResponse().setResponseCode(204).addHeader("Set-Cookie", "session=fixture; Path=/; HttpOnly"))
    }

    @Test fun sameTitleDifferentIdsAndEmptyCoverStillPlayable() = runTest {
        val repo = repo()
        initSession()
        enqueue("""[{"id":11,"name":"Двор","img":""},{"id":12,"name":"Двор","img":"https://demo.citylink.pro/img.jpg","extra":true}]""")
        repo.refresh()
        val items = (repo.state.value as CameraListState.Ready).items
        assertEquals(listOf("11", "12"), items.map { it.id })
        assertNull(items.first().cover)
        assertEquals("https://demo.citylink.pro/img.jpg", items.last().cover)
        assertNull(repo.liveUrl("77"))
        assertEquals(2, web.requestCount)
        enqueue("""{"url":"https://demo.citylink.pro/demo.m3u8"}""")
        assertEquals("https://demo.citylink.pro/demo.m3u8", repo.liveUrl("11"))
        val init = web.takeRequest()
        assertEquals("POST", init.method)
        assertEquals("/web/api/v2/session/init", init.path)
        assertEquals(0L, init.bodySize)
        val list = web.takeRequest()
        assertEquals("/web/api/v2/cameras/yard/nearby?page=1&page_size=10", list.path)
        assertEquals("session=fixture", list.getHeader("Cookie"))
        assertEquals("/web/api/v2/camera/11/playlist", web.takeRequest().path)
    }

    @Test fun paginatesInProviderOrderAndRefreshesEachAddress() = runTest {
        val repo = repo()
        initSession()
        enqueue((1..10).joinToString(",", "[", "]") { """{"id":$it,"name":"Камера"}""" })
        enqueue("""[{"id":10,"name":"Камера"},{"id":21,"name":"Ещё"}]""")
        repo.refresh()
        val items = (repo.state.value as CameraListState.Ready).items
        assertEquals(11, items.size)
        assertEquals("21", items.last().id)
        for (i in 1..2) {
            val url = "https://demo.citylink.pro/live$i.m3u8"
            enqueue("""{"url":"$url"}""")
            assertEquals(url, repo.liveUrl("21"))
        }
        assertEquals(5, web.requestCount)
    }

    @Test fun emptyVsDeniedVsBrokenResponse() = runTest {
        val repo = repo()
        initSession()
        enqueue("[]")
        repo.refresh()
        assertEquals(CameraListState.Empty, repo.state.value)
        enqueue("{}", 403)
        repo.refresh()
        assertEquals(CameraListState.Denied, repo.state.value)
        initSession()
        enqueue("bad")
        repo.refresh()
        assertEquals(CameraListState.Failed, repo.state.value)
    }

    @Test fun noForeignImageOrNonHttpsStreamAndDeniedDropsSession() = runTest {
        val repo = repo()
        initSession()
        enqueue("""[{"id":9,"name":"Двор","img":"https://citylink.pro.invalid/img.jpg"}]""")
        repo.refresh()
        assertNull((repo.state.value as CameraListState.Ready).items.single().cover)
        enqueue("""{"url":"http://demo.citylink.pro/stream"}""")
        assertNull(repo.liveUrl("9"))
        enqueue("{}", 403)
        assertNull(repo.liveUrl("9"))
        assertEquals(CameraListState.Denied, repo.state.value)
        assertNull(repo.liveUrl("9"))
        assertEquals(4, web.requestCount)
    }

    @Test fun networkChangeDropsOldResponse() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        var first = true
        val repo = CameraRepository {
            val old = first
            first = false
            object : CameraSource {
                override suspend fun list(): List<Camera> {
                    if (old) withContext(NonCancellable) {
                        started.complete(Unit)
                        finish.await()
                    }
                    return listOf(Camera(if (old) "a" else "b", "Двор"))
                }
                override suspend fun playlist(id: String) = null
            }
        }
        val request = launch { repo.refresh() }
        started.await()
        repo.networkChanged(false)
        assertEquals(CameraListState.Offline, repo.state.value)
        repo.networkChanged(true)
        assertEquals(CameraListState.Idle, repo.state.value)
        repo.refresh()
        finish.complete(Unit)
        request.join()
        assertEquals("b", (repo.state.value as CameraListState.Ready).items.single().id)
    }

    @Test fun rotationDropsOnlyPreviousSessionAndCancelsPendingAddress() = runTest {
        val started = CompletableDeferred<Unit>()
        val repo = CameraRepository {
            object : CameraSource {
                override suspend fun list() = listOf(Camera("1", "Двор"))
                override suspend fun playlist(id: String): String {
                    started.complete(Unit)
                    kotlinx.coroutines.awaitCancellation()
                }
            }
        }
        repo.installationChanged("one")
        repo.refresh()
        val address = async { repo.liveUrl("1") }
        started.await()
        repo.installationChanged("one")
        assertTrue(address.isActive)
        repo.installationChanged("two")
        address.join()
        assertTrue(address.isCancelled)
        assertEquals(CameraListState.Idle, repo.state.value)
    }

    @Test fun manualRetryChecksTheConnectionAgainAndUsesFreshCookies() = runTest {
        val repo = repo()
        initSession()
        enqueue("""[{"id":8,"name":"Подъезд"}]""")
        repo.refresh()
        repo.networkChanged(false)
        assertNull(repo.liveUrl("8"))
        initSession()
        enqueue("""[{"id":9,"name":"Двор"}]""")
        repo.refresh()
        assertTrue(repo.state.value is CameraListState.Ready)
        assertEquals("9", (repo.state.value as CameraListState.Ready).items.single().id)
        assertEquals(4, web.requestCount)
        web.takeRequest()
        web.takeRequest()
        assertNull(web.takeRequest().getHeader("Cookie"))
    }

    @Test fun malformedPlaylistAndMissingResponseAreRecoverable() = runTest {
        val repo = repo()
        initSession()
        enqueue("""[{"id":8,"name":"Подъезд"}]""")
        repo.refresh()
        enqueue("null")
        assertNull(repo.liveUrl("8"))
        enqueue("", 204)
        assertNull(repo.liveUrl("8"))
        assertTrue(repo.state.value is CameraListState.Ready)
    }

    @Test fun changingDefaultNetworkAlsoDropsReusedConnections() = runTest {
        val repo = repo()
        repeat(2) {
            initSession()
            enqueue("[]")
            repo.refresh()
            assertEquals(0, web.takeRequest().sequenceNumber)
            assertEquals(1, web.takeRequest().sequenceNumber)
            repo.networkChanged(true)
        }
    }

    @Test fun lateDenialFromCancelledSelectionDoesNotDropPlayingCamera() = runTest {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val repo = CameraRepository {
            object : CameraSource {
                override suspend fun list() = listOf(Camera("a", "Двор"), Camera("b", "Площадка"))
                override suspend fun playlist(id: String): String {
                    if (id == "a") withContext(NonCancellable) {
                        started.complete(Unit)
                        finish.await()
                        throw HttpException(Response.error<Any>(403, "".toResponseBody()))
                    }
                    return "second"
                }
            }
        }
        repo.refresh()
        val old = launch { repo.liveUrl("a") }
        started.await()
        old.cancel()
        assertEquals("second", repo.liveUrl("b"))
        finish.complete(Unit)
        old.join()
        assertTrue(repo.state.value is CameraListState.Ready)
        assertEquals("second", repo.liveUrl("b"))
    }
}
