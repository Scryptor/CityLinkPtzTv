package tv.citylink.app.local

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.ProgressRequest
import tv.citylink.app.data.api.dto.SkipSaveRequest

class DiscoveryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val env = LocalEnv(scope)
    private val api get() = env.api

    @After fun close() {
        scope.cancel()
        env.close()
    }

    private fun video(id: Int, date: String = "2026-12-27 18:00:00", title: String = "Фильм $id") = """
        {"id":$id,"title":"$title","year":2026,"originalTitle":"Original","description":"Описание $id",
        "imagePath":"/uploads/images/a$id.jpg","kinopoiskIndex":7.8,"kinopoiskId":"kp$id","imdbIndex":8.0,
        "updateTime":{"date":"$date.000000","timezone":"Europe/Moscow"},"commentsCount":3,"localVotesCount":5,
        "genresCache":[{"id":1,"title":"Драма"}],"countriesCache":[{"id":7,"title":"Россия","code":"ru"}],"filesCount":0}
    """.trimIndent()

    private fun listing(rows: List<String>, total: Int = rows.size, last: Boolean = true) =
        json("""{"videos":[${rows.joinToString()}],"videos_count":$total,"isLastPage":$last}""")

    @Test fun catalogCombinesBothBoundsCountryAndGenresWhenSorting() = runBlocking {
        env.karelia.routes = { _, _, _ -> listing(listOf(video(5)), 57, false) }
        val filters = mapOf(
            "type" to "film", "page" to "2", "genres" to "1,14", "country" to "198",
            "yearFrom" to "2025", "yearTo" to "2026", "kpFrom" to "6", "kpTo" to "8",
            "quality" to "2,3", "sortOrder" to "asc",
        )
        for (sort in listOf("year", "kinopoisk")) {
            assertEquals(57, api.catalog(filters + ("sorting" to sort)).total)
            val path = env.karelia.requests.last()
            assertTrue(path.startsWith("video/ajax/2?"))
            assertEquals(
                setOf("new", "genres=1%2C14", "country=198", "year_from=2025", "year_to=2026",
                    "kp_from=6", "kp_to=8", "qualities=2%2C3", "sorting=$sort", "sort_order=asc"),
                path.substringAfter('?').split('&').toSet(),
            )
        }
        api.catalog(filters + ("section" to "week"))
        val top = env.karelia.requests.last()
        assertTrue(top.contains("sorting=week_top") && top.contains("country=198"))
        assertFalse(top.contains("sort_order"))
    }

    @Test fun collectionsUseTheirOwnRoutesAndKeepFilters() = runBlocking {
        env.karelia.routes = { _, path, _ ->
            when (path) {
                "ajax/new_in_cinema/2" -> listing(listOf(video(5)), 114, false)
                "ajax/top/1" -> listing(listOf(video(6)), 80, false)
                else -> listing(listOf(video(1)))
            }
        }
        val cinema = api.catalog(mapOf("type" to "film", "page" to "2", "section" to "cinema", "genres" to "14"))
        assertEquals(5, cinema.items.single().sourceId)
        assertEquals(114, cinema.total)
        assertTrue(env.karelia.requests.last().contains("genres=14"))
        for (period in listOf("week", "month", "year", "all")) {
            val top = api.catalog(mapOf("type" to "series", "section" to period, "yearFrom" to "2018"))
            assertEquals(6, top.items.single().sourceId)
            val path = env.karelia.requests.last()
            assertTrue(path.startsWith("serial/ajax/top/1?"))
            assertTrue(path.contains("sorting=${period}_top"))
            assertTrue(path.contains("year_from=2018"))
        }
        for (section in listOf("cinema", "../other")) {
            api.catalog(mapOf("type" to "series", "section" to section))
            assertTrue(env.karelia.requests.last().startsWith("serial/ajax/1?new"))
        }
    }

    @Test fun feedReadsThreeJsonPagesPerSiteAndKeepsFirstFiftyWithoutEagerPlaybackRequests() = runBlocking {
        env.karelia.routes = { site, path, _ ->
            val page = path.removePrefix("ajax/").toIntOrNull()
            if (site == "video" && page in 1..3) {
                val offset = (page!! - 1) * 20
                listing((1..20).map { video(offset + it) }, 100, false)
            } else null
        }
        assertEquals(SyncEngine.Outcome.Done(1), env.sync.syncUpdates())
        val rows = (1..3).flatMap { api.updates(it).items }
        assertEquals((1..50).toList(), rows.map { it.sourceId })
        assertEquals(3, env.karelia.count("video/ajax/"))
        assertTrue(env.karelia.requests.none { "updates" in it || "filelist" in it })
        assertEquals(2026, rows.first().year)
        assertEquals(8.0, rows.first().ratingImdb, 0.001)
        assertEquals("Описание 1", rows.first().description)
        assertEquals("Драма", rows.first().genres.single().title)
    }

    @Test fun feedIsOrderedBySourceTimeSurvivesFailedRefreshAndDoesNotMoveOnOpening() = runBlocking {
        var fail = false
        env.karelia.routes = { site, path, _ ->
            when {
                path == "ajax/1" && site == "video" -> listing(listOf(video(12, "2026-12-26 10:00:00")))
                path == "ajax/1" && site == "serial" && !fail -> listing(listOf(video(12, "2026-12-27 11:00:00")))
                path == "ajax/1" && site == "serial" -> listing(listOf(video(13)), 33, false)
                path == "ajax/filelist/12" -> json(fixture("filelist.json"))
                path == "ajax/video/12" -> json("""{"video":${video(12)}}""")
                else -> null
            }
        }
        assertEquals(SyncEngine.Outcome.Done(2), env.sync.syncUpdates())
        val cards = api.updates(1).items
        assertEquals(listOf("serial", "video"), cards.map { it.sourceSite })
        val detail = api.content(cards.last().id)
        val ep = detail.seasons.first().episodes.first()
        assertTrue(api.stream(ep.id).directUrl.endsWith("index.m3u8"))
        assertEquals(3, detail.commentsCount)
        assertEquals(5, detail.likesCount)
        assertEquals("kp12", detail.ratingKpId)
        api.saveProgress(ProgressRequest(detail.id, ep.id, 73, 1000))
        fail = true
        assertEquals(SyncEngine.Outcome.Done(1), env.sync.syncUpdates())
        assertEquals(cards.map { it.id }, api.updates(1).items.map { it.id })
        assertEquals(73, api.content(detail.id).watchProgress?.positionSec)
    }

    @Test fun oldLibraryAndHistoryAreUnaffectedByFeedRotation() = runBlocking {
        var current = 40
        env.karelia.routes = { site, path, _ ->
            when {
                site == "serial" && path == "ajax/1" -> listing(listOf(video(current)))
                path == "ajax/filelist/40" -> json(fixture("filelist.json"))
                path == "ajax/video/40" -> json("""{"video":${video(40)}}""")
                else -> null
            }
        }
        env.sync.syncUpdates()
        val picked = api.content(api.updates(1).items.single().id)
        val ep = picked.seasons.first().episodes.first()
        api.saveProgress(ProgressRequest(picked.id, ep.id, 15, 400))
        current = 41
        env.sync.syncUpdates()
        assertEquals(41, api.updates(1).items.single().sourceId)
        assertEquals(40, api.library(null, null, 1).items.single().sourceId)
        assertEquals(ep.id, api.continueWatching().items.single().watchProgress?.episodeId)
    }

    @Test fun firstOpenEnrichesEvenAPopulatedCardAndReusesFreshFiles() = runBlocking {
        env.karelia.routes = { _, path, _ ->
            when (path) {
                "ajax/new_in_cinema/1" -> listing(listOf(video(42)))
                "ajax/filelist/42" -> json(fixture("filelist.json"))
                "ajax/video/42" -> json("""{"video":{"id":42,"description":"Полное описание","commentsCount":17}}""")
                else -> null
            }
        }
        val card = api.catalog(mapOf("section" to "cinema")).items.single()
        assertTrue(env.karelia.requests.none { "filelist" in it || "/ajax/video/" in it })
        val detail = api.resolve(card)
        assertEquals("Полное описание", detail.description)
        assertEquals(17, detail.commentsCount)
        assertTrue(detail.seasons.isNotEmpty())
        val second = api.resolve(card)
        assertEquals(detail.id, second.id)
        assertEquals(detail.description, second.description)
        assertEquals(detail.commentsCount, second.commentsCount)
        assertEquals(1, env.karelia.count("video/ajax/filelist/42"))
        assertEquals(1, env.karelia.count("video/ajax/video/42"))
    }

    @Test fun migratingVersionTwoKeepsUnavailableSectionProgressAndSkipTimes() = runBlocking {
        env.karelia.routes = { site, path, _ ->
            when {
                path == "ajax/filelist/52" -> json(fixture("filelist.json"))
                path == "ajax/video/52" -> json("""{"video":${video(52)}}""")
                path == "ajax/1" && site == "video" -> listing(listOf(video(53)))
                else -> null
            }
        }
        val card = api.resolve(ContentDto(sourceSite = "serial", sourceId = 52))
        val season = card.seasons.first()
        val ep = season.episodes.first()
        api.saveProgress(ProgressRequest(card.id, ep.id, 123, 700))
        api.saveSkip(season.id, SkipSaveRequest(15, 72, 30))
        env.db.read {
            exec("DROP TABLE update_feed")
            removeV6EpisodeColumns()
            exec("PRAGMA user_version = 2")
            Schema.migrate(this)
            assertEquals(Schema.version, int("PRAGMA user_version"))
            assertEquals("ok", one("PRAGMA integrity_check") { it.str(0) })
        }
        assertEquals(card.id, api.updates(1).items.single().id)
        assertEquals(SyncEngine.Outcome.Done(1), env.sync.syncUpdates())
        assertEquals(listOf(53, 52), api.updates(1).items.map { it.sourceId })
        assertEquals(123, api.content(card.id).watchProgress?.positionSec)
        assertEquals(72, api.skip(season.id).introEndSec)
        assertEquals(3, api.content(card.id).commentsCount)
    }

    @Test fun truncatedThirdPageDoesNotReplaceCurrentFeed() = runBlocking {
        var truncated = false
        env.karelia.routes = { site, path, _ ->
            when {
                site != "video" -> null
                !truncated && path == "ajax/1" -> listing(listOf(video(2)))
                truncated && path in listOf("ajax/1", "ajax/2", "ajax/3") -> {
                    val first = path.last().digitToInt() * 20
                    val count = if (path.endsWith("3")) 3 else 20
                    listing((first until first + count).map { video(it) }, 100, false)
                }
                else -> null
            }
        }
        env.sync.syncUpdates()
        truncated = true
        assertEquals(SyncEngine.Outcome.Done(0), env.sync.syncUpdates())
        assertEquals(2, api.updates(1).items.single().sourceId)
    }

    @Test fun recentFilesAreReusedUntilTheSourceDateActuallyChanges() = runBlocking {
        var date = "2026-12-27 17:00:00"
        env.karelia.routes = { site, path, _ ->
            when {
                site != "serial" -> null
                path == "ajax/1" -> listing(listOf(video(54, date)))
                path == "ajax/filelist/54" -> json(fixture("filelist.json"))
                path == "ajax/video/54" -> json("""{"video":${video(54, date)}}""")
                else -> null
            }
        }
        api.resolve(ContentDto(sourceSite = "serial", sourceId = 54))
        env.sync.syncUpdates()
        env.sync.syncUpdates()
        assertEquals(1, env.karelia.count("serial/ajax/filelist/54"))
        date = "2026-12-27 17:01:00"
        env.sync.syncUpdates()
        assertEquals(2, env.karelia.count("serial/ajax/filelist/54"))
    }
}
