package tv.citylink.app.lists

import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.ImportRow
import tv.citylink.app.data.ListTitle
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.local.*

class WatchListCatalogTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val env = LocalEnv(scope)
    private val catalog = KareliaClient(env.http, minIntervalMs = 0, base = env.karelia::base)
    private val lists = LocalWatchLists(env.db, env.api, catalog)

    @After fun tearDown() {
        scope.cancel()
        env.close()
    }

    private fun video(id: Int, year: Int = 2014) =
        """{"id":$id,"title":"Премьера","year":$year,"filesCount":1,"kinopoiskId":"$id"}"""

    private fun page(items: String = "", last: Boolean = true) =
        json("""{"videos":[$items],"isLastPage":$last}""")

    @Test fun exactSeriesTitleComesBeforeUnrelatedFilmResults() = runBlocking {
        env.karelia.routes = { site, _, _ ->
            when (site) {
                "video" -> page(video(71).replace("Премьера", "Тори и Локита"))
                "serial" -> page("""{"id":72,"title":"Локи","originalTitle":"Loki","filesCount":12}""")
                else -> page()
            }
        }
        for (query in listOf("Локи", "loki")) {
            assertEquals(listOf(72, 71), lists.search(query, null).items.map { it.sourceId })
        }
    }

    @Test fun noAutomaticChoiceWhenAnotherExactMatchIsOnTheNextPage() = runBlocking {
        env.karelia.routes = { site, path, _ ->
            when ("$site/$path") {
                "video/ajax/search" -> page(video(71), last = false)
                "video/ajax/search/2" -> page(video(72))
                else -> page()
            }
        }
        assertNull(lists.lookup(ImportRow("Премьера", 2014)))
    }

    @Test fun lookupFindsUniqueResultBeyondFirstPage() = runBlocking {
        env.karelia.routes = { site, path, _ ->
            when ("$site/$path") {
                "video/ajax/search" -> page(video(71, 2001), last = false)
                "video/ajax/search/2" -> page(video(72))
                else -> page()
            }
        }
        assertEquals(72, lists.lookup(ImportRow("Премьера", 2014))?.sourceId)
    }

    @Test fun partialFailureDoesNotMakeOneAvailableMatchUnique() = runBlocking {
        env.karelia.routes = { site, _, _ ->
            when (site) {
                "video" -> page(video(71))
                "serial" -> MockResponse().setResponseCode(503)
                else -> page()
            }
        }
        assertNull(lists.lookup(ImportRow("Премьера", 2014)))
        assertEquals(1, env.karelia.count("serial/ajax/search"))
    }

    @Test fun adjacentSeasonsShareOneInitialDownloadWhenTheirEpisodeRowsAppear() = runBlocking {
        val title = ListTitle("serial", 48895, "Грех", 2026, "123")
        val started = CompletableDeferred<Unit>()
        env.karelia.routes = { _, path, _ ->
            when (path) {
                "ajax/filelist/48895" -> {
                    started.complete(Unit)
                    json(fixture("filelist.json")).setBodyDelay(350, java.util.concurrent.TimeUnit.MILLISECONDS)
                }
                "ajax/video/48895" -> json("""{"video":{"id":48895,"title":"Грех","year":2026,"filesCount":6,"kinopoiskId":"123"}}""")
                else -> null
            }
        }
        env.db.write {
            upsertCard(Site.SERIAL, ContentDto(sourceId = title.sourceId, title = title.title, year = 2026,
                ratingKpId = "123", filesCount = 6),env.clock.now())
        }
        val first = async { lists.open(title.copy(season = 1)) }
        withTimeout(3000) { started.await() }
        val second = async { lists.open(title.copy(season = 2)) }
        assertNotNull(first.await())
        assertNotNull(second.await())
        assertEquals(1,env.karelia.count("serial/ajax/filelist"))
    }

    @Test fun refreshesExactlyOnceWhenNewlyAddedSeasonIsMissingInAFreshCache() = runBlocking {
        val item = ListTitle("serial", 48895, "Грех", 2026, "123", season = 2)
        env.karelia.routes = { _, path, _ ->
            when (path) {
                "ajax/filelist/48895" -> json(fixture("filelist.json"))
                "ajax/video/48895" -> json("""{"video":{"id":48895,"title":"Грех","year":2026,"filesCount":6,"kinopoiskId":"123"}}""")
                else -> null
            }
        }
        env.db.write {
            val cid = upsertCard(Site.SERIAL, ContentDto(sourceId = 48895, title = item.title, year = 2026,
                ratingKpId = "123", filesCount = 3), env.clock.now())
            exec("UPDATE content SET updated_at=? WHERE id=?", env.clock.now(), cid)
            exec("INSERT INTO seasons(id,content_id,season_num) VALUES(1,?,1)", cid)
            exec("""INSERT INTO episodes(content_id,season_id,source_file_id,season_num,episode_num)
                     VALUES(?,1,465189,1,1)""", cid)
        }
        assertTrue(lists.open(item)?.seasons?.any { it.seasonNum == 2 && it.episodes.size == 3 } == true)
        assertEquals(1, env.karelia.count("serial/ajax/filelist"))
        assertNotNull(lists.open(item))
        assertEquals(1, env.karelia.count("serial/ajax/filelist"))
    }
}
