package tv.citylink.app.local

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.DiscoverySource
import java.io.IOException

class SearchPagesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val env = LocalEnv(scope)
    private val source: DiscoverySource get() = env.api

    @After fun close() {
        scope.cancel()
        env.close()
    }

    private fun rows(ids: IntRange, total: Int, last: Boolean) = json("""
        {"videos":[${ids.joinToString { """{"id":$it,"title":"Название $it"}""" }}],
         "videos_count":$total, "isLastPage":$last, "nextPageUrl":"https://example.invalid/never"}
    """)

    @Test fun followsOnlyUnfinishedSitesAndKeepsTheOriginalQueryOnTheOriginalHost() = runBlocking {
        env.karelia.routes = { site, path, _ ->
            when ("$site/$path") {
                "video/ajax/search" -> rows(1..7, 7, true)
                "serial/ajax/search" -> rows(1..4, 4, true)
                "anime/ajax/search" -> rows(1..1, 1, true)
                "mult/ajax/search" -> rows(1..20, 35, false)
                "mult/ajax/search/2" -> rows(21..35, 35, true)
                else -> null
            }
        }
        val text = "бэтмен + робин & ?"
        val first = source.searchPage(text, null, null)
        assertEquals(32, first.items.size)
        assertEquals(mapOf("mult" to 2), first.next)
        val later = source.searchPage(text, null, first.next)
        assertEquals(15, later.items.size)
        assertTrue(later.next.isEmpty())
        assertEquals(5, env.karelia.requests.size)
        val request = env.karelia.requests.last()
        assertTrue(request.startsWith("mult/ajax/search/2?"))
        assertTrue(request.contains("%2B") && request.contains("%26") && request.contains("%3F"))
        assertEquals(47, (first.items + later.items).distinctBy { it.sourceSite to it.sourceId }.size)
    }

    @Test fun partialFailureCanRetryWithoutFetchingCompletedSites() = runBlocking {
        var down = true
        env.karelia.routes = { site, _, _ ->
            when {
                site == "video" -> rows(1..2, 2, true)
                site == "serial" && down -> MockResponse().setResponseCode(503)
                else -> rows(3..3, 1, true)
            }
        }
        val first = source.searchPage("тест", null, null)
        assertEquals(4, first.items.size)
        assertEquals(mapOf("serial" to 1), first.next)
        down = false
        val second = source.searchPage("тест", null, first.next)
        assertEquals("serial", second.items.single().sourceSite)
        assertTrue(second.next.isEmpty())
        assertEquals(1, env.karelia.count("video/ajax/search"))
        down = true
        assertTrue(runCatching { source.searchPage("нет", "series", null) }.exceptionOrNull() is IOException)
    }

    @Test fun usesOnlyPublicGenreListAndDropsEmptyAndDuplicateChoices() = runBlocking {
        env.karelia.routes = { site, path, _ ->
            if (site == "anime" && path == "apiportal/genres")
                json("""[{"id":88,"title":"Исекай","videosCount":9},{"id":88,"title":"Дубль"},{"id":21,"title":""},{"id":0,"title":"—"}]""")
            else null
        }
        val genres = source.catalogGenres("anime")
        assertEquals(listOf(88 to "Исекай"), genres.map { it.id to it.title })
        assertEquals(listOf("anime/apiportal/genres"), env.karelia.requests.toList())
    }

    @Test fun emptyResponseWithOtherSitesOfflineDoesNotReportNoMatches() = runBlocking {
        env.karelia.routes = { site, _, _ ->
            if (site == "video") rows(1..0, 0, true) else MockResponse().setResponseCode(503)
        }
        assertTrue(runCatching { source.searchPage("тест", null, null) }.exceptionOrNull() is IOException)
    }
}
