package tv.citylink.app.data

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

abstract class ApiTestBase {
    protected val server = MockWebServer()
    protected lateinit var api: tv.citylink.app.data.api.CityLinkApi

    @Before fun startServer() {
        server.start()
        val client = NetworkModule.okHttp(File(System.getProperty("java.io.tmpdir"), "clt-test-cache"))
        api = NetworkModule.api(server.url("/").toString(), client)
    }

    @After fun stopServer() {
        runCatching { server.shutdown() }
    }

    protected fun ok(body: String) = server.enqueue(MockResponse().setBody(body).setHeader("Content-Type", "application/json"))
}

class NetworkModuleTest {
    @Test fun readTimeoutIsLong() {
        val c = NetworkModule.okHttp(File(System.getProperty("java.io.tmpdir"), "clt-test-cache"))
        assertEquals(60_000, c.readTimeoutMillis)
        assertEquals(5_000, c.connectTimeoutMillis)
    }
}

class WatchRepositoryTest : ApiTestBase() {
    @Test fun saveProgressPostsBodyAndEmits() = runTest {
        val repo = WatchRepository(api)
        ok("""{"status":"ok"}""")
        val event = async { repo.events.first() }
        yield()
        val r = repo.saveProgress(contentId = 1, episodeId = 2, positionSec = 30, durationSec = 100)
        assertTrue(r is Result.Ok)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/api/watch/progress", req.path)
        assertEquals("""{"contentId":1,"episodeId":2,"position":30,"duration":100}""", req.body.readUtf8())
        assertEquals(ProgressEvent(1, 2, 30, 100), event.await())
    }

    @Test fun serverDownGivesErr() = runTest {
        val repo = WatchRepository(api)
        server.shutdown()
        val r = repo.continueWatching()
        assertEquals(Result.Err("Сервер недоступен"), r)
    }

    @Test fun httpErrorGivesCode() = runTest {
        val repo = WatchRepository(api)
        server.enqueue(MockResponse().setResponseCode(500))
        assertEquals(Result.Err("Ошибка сервера (500)", 500), repo.history())
    }
}

class CatalogRepositoryTest : ApiTestBase() {
    @Test fun catalogSkipsEmptyParams() = runTest {
        val repo = CatalogRepository(api)
        ok("""{"items":[],"page":2}""")
        repo.page(CatalogFilter(type = "series"), page = 2)
        val path = server.takeRequest().path!!
        assertTrue(path, path.startsWith("/api/catalog?"))
        val params = path.substringAfter('?').split('&').toSet()
        assertEquals(setOf("type=series", "page=2"), params)
    }

    @Test fun catalogSendsFilters() = runTest {
        val repo = CatalogRepository(api)
        ok("""{"items":[]}""")
        repo.page(CatalogFilter(type = "film", sorting = "kinopoisk", genres = "5", yearFrom = 2020, yearTo = 2022, kpFrom = 7.0, quality = "3"), 1)
        val params = server.takeRequest().path!!.substringAfter('?').split('&').toSet()
        assertEquals(
            setOf("type=film", "sorting=kinopoisk", "genres=5", "yearFrom=2020", "yearTo=2022", "kpFrom=7", "quality=3", "page=1"),
            params,
        )
    }

    @Test fun catalogCachesWithinTtl() = runTest {
        var now = 0L
        val repo = CatalogRepository(api, now = { now })
        ok("""{"items":[]}""")
        ok("""{"items":[]}""")
        repo.page(CatalogFilter(), 1)
        now = 89_000
        repo.page(CatalogFilter(), 1)
        assertEquals(1, server.requestCount)
        now = 91_000
        repo.page(CatalogFilter(), 1)
        assertEquals(2, server.requestCount)
    }
}

class LibraryRepositoryTest : ApiTestBase() {
    @Test fun libraryNewTabSendsFlag() = runTest {
        val repo = LibraryRepository(api)
        ok("""{"items":[],"counts":{}}""")
        repo.list(LibraryTab.NEW, page = 1)
        assertEquals("/api/library?new_episodes=1&page=1", server.takeRequest().path)
    }

    @Test fun libraryStatusTab() = runTest {
        val repo = LibraryRepository(api)
        ok("""{"items":[],"counts":{}}""")
        repo.list(LibraryTab.PLANNED, page = 3)
        assertEquals("/api/library?status=planned&page=3", server.takeRequest().path)
    }

    @Test fun setRatingEmitsChange() = runTest {
        val repo = LibraryRepository(api)
        ok("""{"status":"ok"}""")
        val change = async { repo.changes.first() }
        yield()
        repo.setRating(contentId = 7, rating = 8)
        assertEquals("""{"rating":8}""", server.takeRequest().body.readUtf8())
        assertEquals(7, change.await())
    }
}
