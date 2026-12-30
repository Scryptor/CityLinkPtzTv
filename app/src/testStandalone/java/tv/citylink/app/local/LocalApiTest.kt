package tv.citylink.app.local

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import tv.citylink.app.data.Result
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.domain.EpisodeLogic
import tv.citylink.app.domain.ProgressLogic
import tv.citylink.app.data.api.ApiJson
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.GenreDto
import tv.citylink.app.data.api.dto.LibraryUpsertRequest
import tv.citylink.app.data.api.dto.ProgressRequest
import tv.citylink.app.data.api.dto.SkipSaveRequest
import java.io.IOException
import java.io.File

/** LocalApi на настоящей SQLite и фейковом karelia.pro — зеркало поведения internal/api. */
class LocalApiTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val env = LocalEnv(scope)
    private val api get() = env.api

    @After fun tearDown() {
        scope.cancel()
        env.close()
    }

    /** Сериал 48895: 2 сезона × 3 серии (filelist.json); метаданные — video JSON сериала. */
    private fun serveSeries(filesCount: Int = 6) {
        env.karelia.routes = { site, path, _ ->
            when {
                path.startsWith("ajax/filelist/") -> json(fixture("filelist.json"))
                path.startsWith("ajax/video/") -> json(
                    """{"status":1,"video":{"id":48895,"title":"Грех","originalTitle":"Sin","description":"Описание",
                    "year":2025,"imagePath":"/uploads/images/abc.jpg","kinopoiskIndex":7.1,"kinopoiskId":"555",
                    "imdbIndex":6.9,"has720":true,"has1080":true,"filesCount":$filesCount,
                    "genresCache":[{"id":1,"title":"Драма"}],"countriesCache":[{"id":7,"title":"Россия","code":"ru"}]}}""",
                )
                site == "serial" && path == "ajax/1" -> json(fixture("latest.json"))
                else -> null
            }
        }
    }

    private fun card(sourceId: Int = 48895) = ContentDto(
        sourceSite = "serial", sourceId = sourceId, title = "Грех", year = 2025, filesCount = 6,
        genres = listOf(GenreDto(0, "Триллер")),
    )

    private suspend fun resolved(): ContentDto = api.resolve(card())

    private suspend fun episodes(c: ContentDto) = c.seasons.flatMap { it.episodes }.sortedWith(compareBy({ it.seasonNum }, { it.episodeNum }))

    private suspend fun watch(c: ContentDto, epIndex: Int, pos: Int, dur: Int = 2400) {
        api.saveProgress(ProgressRequest(c.id, episodes(c)[epIndex].id, pos, dur))
    }

    private fun httpCode(block: suspend () -> Unit): Int? = runBlocking {
        (runCatching { block() }.exceptionOrNull() as? HttpException)?.code()
    }

    @Test fun `resolve syncs seasons, episodes and enriches metadata`() = runBlocking {
        serveSeries()
        val c = resolved()
        assertTrue(c.id > 0)
        assertEquals("series", c.contentType)
        assertEquals(listOf(1, 2), c.seasons.map { it.seasonNum })
        assertEquals(listOf("Сезон 1", "Сезон 2"), c.seasons.map { it.title })
        assertEquals(listOf(3, 3), c.seasons.map { it.episodes.size })
        val e = c.seasons[0].episodes[0]
        assertEquals(465189, e.sourceFileId)
        assertTrue(e.hlsUrl.endsWith("index.m3u8"))
        assertEquals("ColdFilm", e.translation)
        // enrich: страны были пусты → метаданные из /ajax/video
        assertEquals("Sin", c.originalTitle)
        assertEquals("abc.jpg", c.imageHash)
        assertEquals("555", c.ratingKpId)
        assertEquals(listOf("Россия"), c.countries.map { it.title })
        assertEquals(setOf("Драма", "Триллер"), c.genres.map { it.title }.toSet())
        // повторный resolve — тот же тайтл, без дублей эпизодов
        val again = resolved()
        assertEquals(c.id, again.id)
        assertEquals(6, episodes(again).size)
    }

    @Test fun `stream returns direct url, no proxy`() = runBlocking {
        serveSeries()
        val c = resolved()
        val s = api.stream(episodes(c)[0].id)
        assertEquals("", s.url)
        assertEquals(episodes(c)[0].hlsUrl, s.directUrl)
        assertEquals(404, httpCode { api.stream(999_999) })
    }

    @Test fun `progress puts title into continue and library as watching`() = runBlocking {
        serveSeries()
        val c = resolved()
        watch(c, 0, pos = 600)
        val cont = api.continueWatching().items
        assertEquals(listOf(c.id), cont.map { it.id })
        assertEquals(600, cont[0].watchProgress?.positionSec)
        assertEquals(1, cont[0].watchProgress?.episodeNum)
        val d = api.content(c.id)
        assertEquals("watching", d.libraryStatus)
        assertEquals(600, episodes(d)[0].positionSec)
        assertEquals(listOf(c.id), api.history(100).items.map { it.id })
    }

    @Test fun `progress for recent searches follows selected season and reset without full detail sync`() = runBlocking {
        serveSeries()
        val c = resolved()
        val watchRepo = WatchRepository(api)
        watch(c, 3, 5)
        val progress = watchRepo.progressFor(listOf(c.id)).getValue(c.id)
        assertEquals(2, progress.seasonNum)
        assertEquals(1, progress.episodeNum)
        assertEquals(episodes(c)[3].id, progress.episodeId)
        assertTrue(watchRepo.progressFor(listOf(c.id + 1)).isEmpty())
        api.dismissContinue(c.id)
        assertTrue(watchRepo.progressFor(listOf(c.id)).isEmpty())
    }

    @Test fun `finishing an episode queues the next one at position 0`() = runBlocking {
        serveSeries()
        val c = resolved()
        watch(c, 0, pos = 2350) // 2400-2350 < min(240, 300) → досмотрено
        val wp = api.continueWatching().items.single().watchProgress!!
        assertEquals(episodes(c)[1].id, wp.episodeId)
        assertEquals(0, wp.positionSec)
        val d = api.content(c.id)
        assertTrue(episodes(d)[0].watched)
        assertFalse(episodes(d)[1].watched)
    }

    @Test fun `short episodes are not finished instantly`() = runBlocking {
        serveSeries()
        val c = resolved()
        watch(c, 0, pos = 100, dur = 240) // порог min(24, 300) = 24 с; осталось 140
        assertFalse(episodes(api.content(c.id))[0].watched)
    }

    @Test fun `recent position wins across film versions without changing the individual history`() = runBlocking {
        serveSeries()
        val film = api.resolve(card().copy(sourceSite = "video"))
        val (first, second) = episodes(film)
        val repo = WatchRepository(api)
        repo.saveProgress(film.id, first.id, 740, 7200, filmCompleted = false)
        env.wall += 1000
        repo.saveProgress(film.id, second.id, 180, 7050, filmCompleted = false)
        val reloaded = api.content(film.id)
        assertEquals(second.id, EpisodeLogic.firstToPlay(reloaded)?.id)
        assertEquals(740, episodes(reloaded).first().positionSec)
        for (file in episodes(reloaded)) {
            assertEquals(180_000L, ProgressLogic.startPosition(file, reloaded.watchProgress, isFilm = true))
        }
        api.dismissContinue(film.id)
        val reset = api.content(film.id)
        assertTrue(episodes(reset).all { ProgressLogic.startPosition(it, reset.watchProgress, isFilm = true) == 0L })
    }

    @Test fun `film stays resumable inside the old threshold until completion is confirmed`() = runBlocking {
        serveSeries()
        val film = api.resolve(card().copy(sourceSite = "video"))
        val (first, other) = episodes(film)
        val repo = WatchRepository(api)
        val event = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5000) { repo.events.first() } }
        assertEquals(Result.Ok(Unit), repo.saveProgress(film.id, other.id, 7100, 7200, filmCompleted = false))
        val saved = event.await()
        assertEquals(false, saved.filmCompleted)
        assertEquals("watching", saved.libraryStatus)
        assertEquals(7100, api.continueWatching().items.single().watchProgress?.positionSec)
        assertEquals(7100, api.library("watching", null, 1).items.single().watchProgress?.positionSec)
        assertFalse(episodes(api.content(film.id)).any { it.watched })

        // Другая версия, до конца ещё 10 минут. Закрывается весь фильм.
        assertEquals(Result.Ok(Unit), repo.saveProgress(film.id, first.id, 6600, 7200, filmCompleted = true))
        assertTrue(api.continueWatching().items.isEmpty())
        assertTrue(repo.progressFor(listOf(film.id)).isEmpty())
        assertEquals(film.id, api.library("completed", null, 1).items.single().id)
        assertTrue(episodes(api.content(film.id)).first().watched)
    }

    @Test fun `film confirmation preserves manual library status and rating`() = runBlocking {
        serveSeries()
        val film = api.resolve(card().copy(sourceSite = "video"))
        api.libraryUpsert(film.id, LibraryUpsertRequest(status = "planned", rating = 7))
        val request = ProgressRequest(film.id, episodes(film).first().id, 6600, 7200)
        api.saveProgress(request.copy(filmCompleted = false))
        assertEquals("planned", api.content(film.id).libraryStatus)
        assertEquals("planned", api.saveProgress(request.copy(filmCompleted = true)).libraryStatus)
        assertEquals(7, api.library("planned", null, 1).items.single().libraryRating)
        assertTrue(api.continueWatching().items.isEmpty())
    }

    @Test fun `film decision is local and does not change progress JSON`() {
        val request = ProgressRequest(1, 2, 6600, 7200)
        val wire = ApiJson.encodeToString(ProgressRequest.serializer(), request.copy(filmCompleted = true))
        assertEquals(request, ApiJson.decodeFromString(ProgressRequest.serializer(), wire))
    }

    @Test fun `finishing the last episode completes the title`() = runBlocking {
        serveSeries()
        val c = resolved()
        watch(c, 2, pos = 600)
        watch(c, 5, pos = 2399)
        assertTrue(api.continueWatching().items.isEmpty())
        assertEquals("completed", api.content(c.id).libraryStatus)
        // новая активность (новый сезон) возвращает авто-статус в «Смотрю»
        watch(c, 0, pos = 10)
        assertEquals("watching", api.content(c.id).libraryStatus)
    }

    @Test fun `manual status is never overwritten by automation`() = runBlocking {
        serveSeries()
        val c = resolved()
        api.libraryUpsert(c.id, LibraryUpsertRequest(status = "planned"))
        watch(c, 0, pos = 600)
        assertEquals("planned", api.content(c.id).libraryStatus)
        watch(c, 5, pos = 2399)
        assertEquals("planned", api.content(c.id).libraryStatus)
    }

    @Test fun `rating alone keeps status, new row defaults to watching`() = runBlocking {
        serveSeries()
        val c = resolved()
        api.libraryUpsert(c.id, LibraryUpsertRequest(rating = 8))
        var d = api.content(c.id)
        assertEquals("watching", d.libraryStatus)
        assertEquals(8, d.libraryRating)
        api.libraryUpsert(c.id, LibraryUpsertRequest(status = "dropped"))
        api.libraryUpsert(c.id, LibraryUpsertRequest(rating = 3))
        d = api.content(c.id)
        assertEquals("dropped", d.libraryStatus)
        assertEquals(3, d.libraryRating)
        api.libraryUpsert(c.id, LibraryUpsertRequest(rating = 0))
        assertNull(api.content(c.id).libraryRating)
        api.libraryRemove(c.id)
        assertEquals("", api.content(c.id).libraryStatus)
        assertEquals(400, httpCode { api.libraryUpsert(c.id, LibraryUpsertRequest(status = "bogus")) })
    }

    @Test fun `library lists, counts and new episodes`() = runBlocking {
        serveSeries(filesCount = 6)
        val c = resolved()
        watch(c, 0, pos = 2399)
        val all = api.library(null, null, 1)
        assertEquals(listOf(c.id), all.items.map { it.id })
        assertEquals(5, all.items[0].newEpisodesCount) // 6 файлов − 1 просмотрена
        assertEquals(episodes(c)[1].id, all.items[0].watchProgress?.episodeId)
        assertEquals(1, all.counts["all"])
        assertEquals(1, all.counts["watching"])
        assertEquals(1, all.counts["newEpisodes"])
        assertEquals(0, all.counts["planned"])
        assertEquals(listOf(c.id), api.library(null, 1, 1).items.map { it.id })
        assertTrue(api.library("planned", null, 1).items.isEmpty())
        assertEquals(1, api.library("watching", null, 1).pages)
    }

    @Test fun `dismiss removes only unfinished progress`() = runBlocking {
        serveSeries()
        val c = resolved()
        watch(c, 0, pos = 2399)
        api.dismissContinue(c.id)
        assertTrue(api.continueWatching().items.isEmpty())
        assertTrue(episodes(api.content(c.id))[0].watched)
    }

    @Test fun `skip segments save, read, validate and clear`() = runBlocking {
        serveSeries()
        val s = resolved().seasons[0]
        assertEquals(0, api.skip(s.id).introEndSec)
        val saved = api.saveSkip(s.id, SkipSaveRequest(5, 90, 60))
        assertEquals(90, saved.introEndSec)
        assertEquals(saved, api.skip(s.id))
        assertEquals(saved, api.content(s.contentId).seasons[0].skipSegment)
        assertEquals(400, httpCode { api.saveSkip(s.id, SkipSaveRequest(90, 5, 0)) })
        assertEquals(400, httpCode { api.saveSkip(s.id, SkipSaveRequest(-1, 0, 0)) })
        assertEquals(404, httpCode { api.saveSkip(999_999, SkipSaveRequest(1, 2, 0)) })
        api.saveSkip(s.id, SkipSaveRequest(0, 0, 0))
        assertNull(api.content(s.contentId).seasons[0].skipSegment)
    }

    @Test fun `detail serves cached episodes and refreshes stale ones in background`() = runBlocking {
        serveSeries()
        val c = resolved()
        val before = env.karelia.count("serial/ajax/filelist")
        api.content(c.id) // свежий — без запросов
        Thread.sleep(200)
        assertEquals(before, env.karelia.count("serial/ajax/filelist"))
        env.wall += SyncEngine.ON_DEMAND_STALE_MS + 1
        assertEquals(6, episodes(api.content(c.id)).size) // ответ сразу из БД…
        repeat(50) { if (env.karelia.count("serial/ajax/filelist") > before) return@repeat; Thread.sleep(20) }
        assertEquals(before + 1, env.karelia.count("serial/ajax/filelist")) // …и одна фоновая досинхронизация
    }

    @Test fun `sync updates fills the updates feed and skips fresh titles`() = runBlocking {
        serveSeries()
        val r = env.sync.syncUpdates()
        assertEquals(SyncEngine.Outcome.Done(sitesOk = 1), r)
        val items = api.updates(1).items
        assertEquals(8, items.size)
        assertEquals(
            setOf(49340, 48895, 47418, 47912, 17932, 25030, 49100, 36014),
            items.map { it.sourceId }.toSet(),
        )
        val first = items.single { it.sourceId == 49340 }
        assertEquals("Jin Tian Shi Tai Yang Yu", first.originalTitle)
        assertEquals(listOf("Драма", "Романтика"), first.genres.map { it.title })
        assertEquals(0, env.karelia.count("serial/ajax/filelist"))
        api.content(items.single { it.sourceId == 48895 }.id)
        assertEquals(1, env.karelia.count("serial/ajax/filelist"))
        assertTrue(env.sync.lastSyncAt() > 0)
        // через час — свежие (< 6 ч) не перекачиваются
        env.wall += 3_600_000
        env.sync.syncUpdates()
        assertEquals(1, env.karelia.count("serial/ajax/filelist"))
        // через 7 ч — снова
        env.wall += 6 * 3_600_000
        env.sync.syncUpdates()
        assertEquals(2, env.karelia.count("serial/ajax/filelist"))
    }

    @Test fun `sync with every site down reports zero and keeps last sync`() = runBlocking {
        assertEquals(SyncEngine.Outcome.Done(sitesOk = 0), env.sync.syncUpdates())
        assertEquals(0L, env.sync.lastSyncAt())
    }

    @Test fun `manual sync while one is running answers 429`() = runBlocking {
        env.karelia.routes = { _, path, _ -> if (path == "ajax/1") json(fixture("latest.json")).setBodyDelay(300, java.util.concurrent.TimeUnit.MILLISECONDS) else null }
        assertEquals("sync started", api.syncUpdates().status)
        assertEquals(429, httpCode { api.syncUpdates() })
    }

    @Test fun `search maps cards and fails only when every site is down`() = runBlocking {
        env.karelia.routes = { site, path, _ -> if (site == "serial" && path == "ajax/search") json(fixture("search.json")) else null }
        val items = api.search("дом", null).items
        assertEquals(3, items.size)
        val c = items[0]
        assertEquals(0, c.id)
        assertEquals("serial", c.sourceSite)
        assertEquals("series", c.contentType)
        assertEquals(22336, c.sourceId)
        assertEquals("6e83d34af1e2f26a7f705237ffa40a0341d936cf.jpeg", c.imageHash)
        assertTrue(api.search("", null).items.isEmpty())
        assertTrue(runCatching { api.search("дом", "film") }.exceptionOrNull() is IOException)
    }

    @Test fun `catalog maps params and pages`() = runBlocking {
        env.karelia.routes = { site, path, _ -> if (site == "serial" && path == "ajax/3") json(fixture("catalog.json")) else null }
        val r = api.catalog(mapOf("type" to "series", "page" to "3", "sorting" to "kinopoisk", "kpFrom" to "7", "quality" to "3"))
        assertEquals(3, r.page)
        assertEquals((23284 + 19) / 20, r.pages)
        assertEquals(23284, r.total)
        assertEquals(listOf(49341, 49339, 49337), r.items.map { it.sourceId })
        assertEquals("series", r.items[0].contentType)
        assertEquals("serial/ajax/3?new&kp_from=7&kp_to=0&qualities=3&sorting=kinopoisk", env.karelia.requests.last())
    }

    @Test fun `no self-update and no network for the version check`() {
        assertEquals(404, httpCode { api.appVersion() })
        assertTrue(env.karelia.requests.isEmpty())
    }

    @Test fun `unknown content is 404, bad resolve is 400`() {
        assertEquals(404, httpCode { api.content(12345) })
        assertEquals(400, httpCode { api.resolve(ContentDto(sourceSite = "nope", sourceId = 1)) })
    }

    @Test fun `schema migration is idempotent on a file database`() = runBlocking {
        val f = File.createTempFile("citylink", ".db").also { it.delete(); it.deleteOnExit() }
        LocalDb(JdbcDriver(), f.path).read { exec("INSERT INTO meta (key, value) VALUES ('k', 'v')") }
        val v = LocalDb(JdbcDriver(), f.path).read { one("SELECT value FROM meta WHERE key = 'k'") { it.str(0) } to int("PRAGMA user_version") }
        assertEquals("v" to Schema.version, v)
    }
}
