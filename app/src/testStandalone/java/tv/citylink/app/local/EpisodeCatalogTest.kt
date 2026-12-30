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
import tv.citylink.app.data.episodesForList
import tv.citylink.app.data.listTitle
import tv.citylink.app.domain.EpisodeLogic
import tv.citylink.app.lists.WatchListStore
import tv.citylink.app.local.ContentQueries.detail

class EpisodeCatalogTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val env = LocalEnv(scope)
    private val api = env.api
    private val card = ContentDto(sourceSite = "serial", sourceId = 14397, title = "Тест", year = 2007)
    private var firstTitle = "Яркий выпуск"

    @After fun close() {
        scope.cancel()
        env.close()
    }

    private fun file(id: Int, season: Int, number: Int, title: String) =
        """{"id":$id,"season":$season,"episode":$number,"filename":"$id.mkv","title":"$title",
            "converted":true,"convertedUrl":"http://example.test/$id"}"""

    private fun serve(regular: Boolean = true, extra: Boolean = true) {
        env.karelia.routes = { _, path, _ ->
            if (path != "ajax/filelist/14397") null else {
                val groups = buildList {
                    add("""{"season":0,"title":"За кадром","files":[${file(101,0,0,"Интервью")},${file(102,0,0,"Дубли")}]}""")
                    if (extra) {
                        add("""{"season":0,"title":"Клипы","files":[${file(103,0,1,"Первый")}]}""")
                        add("""{"season":0,"title":"Песни","files":[${file(104,0,1,"Второй")}]}""")
                    }
                    if (regular) add("""{"season":1,"title":"Сезон 1","files":[${file(201,1,0,firstTitle)},${file(202,1,1,"Альфа")}]}""")
                }
                json("""{"data":[${groups.joinToString(",")}]}""")
            }
        }
    }

    @Test fun filmVersionsStayInOneRowAndDoNotWaitForSeriesMetadata() = runBlocking {
        serve(regular = false)
        val film = api.resolve(card.copy(sourceSite = "video", contentType = "film"))
        assertTrue(film.isFilm)
        assertEquals(listOf(101, 102, 103, 104), film.seasons.single().episodes.map { it.sourceFileId })
        assertNull(EpisodeLogic.next(film, film.seasons.single().episodes.first().id))
        env.db.write { exec("UPDATE episodes SET source_title=NULL WHERE content_id=?", film.id) }
        assertTrue(env.sync.hasFileMetadata(film.id))
    }

    @Test fun sourceFoldersSurviveSyncAndRenamingDoesNotReorderOrResetFiles() = runBlocking {
        serve()
        val c = api.resolve(card)
        assertEquals(listOf("Сезон 1", "За кадром", "Клипы", "Песни"), c.seasons.map { it.title })
        val files = EpisodeLogic.ordered(c)
        assertEquals(listOf(201, 202, 101, 102, 103, 104), files.map { it.sourceFileId })
        assertEquals("201.mkv", files.first().title)
        assertEquals("Яркий выпуск", files.first().sourceTitle)
        assertEquals(6, EpisodeLogic.versions(c).size)
        val song = files.last()
        api.saveProgress(ProgressRequest(c.id, song.id, 123, 900))
        firstTitle = "А"
        val refreshed = api.refresh(c.id)
        assertEquals(files.map { it.id }, EpisodeLogic.ordered(refreshed).map { it.id })
        assertEquals("А", refreshed.seasons.first().episodes.first().sourceTitle)
        assertEquals(song.id, EpisodeLogic.firstToPlay(refreshed)?.id)
        assertEquals(3, EpisodeLogic.initialSeasonIndex(refreshed))
        assertEquals(song.id, refreshed.seasons.last().latestProgress?.episodeId)
        assertNull(refreshed.seasons[2].latestProgress)
        val row = c.listTitle(0).episodesForList(refreshed)!!
        assertEquals(files.drop(2).map { it.id }, row.items.map { it.id })
        assertEquals(3, row.resumeIndex)
    }

    @Test fun upgradeKeepsFileIdsPositionsAndSkipTimesThenBackfillsCachedNames() = runBlocking {
        serve()
        val cardBefore = api.resolve(card)
        val season = cardBefore.seasons.first()
        val ep = season.episodes.first()
        api.saveProgress(ProgressRequest(cardBefore.id, ep.id, 315, 1800))
        api.saveSkip(season.id, SkipSaveRequest(12, 74, 30))
        val offline = env.db.read {
            removeV6EpisodeColumns()
            exec("PRAGMA user_version=5")
            Schema.migrate(this)
            assertEquals("ok", one("PRAGMA integrity_check") { it.str(0) })
            assertEquals(0, query("PRAGMA foreign_key_check") { it.str(0) }.size)
            detail(cardBefore.id)!!
        }
        assertEquals(ep.id, EpisodeLogic.firstToPlay(offline)?.id)
        assertEquals("201.mkv", EpisodeLogic.firstToPlay(offline)?.title)
        assertEquals("", EpisodeLogic.firstToPlay(offline)?.sourceTitle)
        val restored = api.content(cardBefore.id)
        assertEquals(315, restored.watchProgress?.positionSec)
        assertEquals(74, restored.seasons.first().skipSegment?.introEndSec)
        assertEquals(cardBefore.seasons.map { it.title }, restored.seasons.map { it.title })
        assertEquals(EpisodeLogic.ordered(cardBefore).map { it.id }, EpisodeLogic.ordered(restored).map { it.id })
        assertEquals(firstTitle, EpisodeLogic.firstToPlay(restored)?.sourceTitle)
        assertEquals(ep.id, EpisodeLogic.firstToPlay(restored)?.id)
    }

    @Test fun bonusCompletionContinuesInsideFolderAndKeepsRegularProgress() = runBlocking {
        serve()
        val c = api.resolve(card)
        val main = c.seasons.single { it.seasonNum == 1 }.episodes.first()
        val (first, second) = EpisodeLogic.ordered(c).filter { it.episodeNum == 0 && it.seasonNum == 0 }
        api.saveProgress(ProgressRequest(c.id, main.id, 152, 900))
        api.saveProgress(ProgressRequest(c.id, first.id, 899, 900))
        assertEquals(second.id, api.continueWatching().items.single().watchProgress?.episodeId)
        api.saveProgress(ProgressRequest(c.id, second.id, 899, 900))
        val restored = api.continueWatching().items.single().watchProgress!!
        assertEquals(main.id, restored.episodeId)
        assertEquals(152, restored.positionSec)
        assertEquals("watching", api.content(c.id).libraryStatus)
    }

    @Test fun optionalExtrasDoNotReopenACompletedShow() = runBlocking {
        serve()
        val c = api.resolve(card)
        val main = c.seasons.single { it.seasonNum == 1 }.episodes.last()
        val extra = c.seasons.last().episodes.single()
        api.saveProgress(ProgressRequest(c.id, main.id, 899, 900))
        api.saveProgress(ProgressRequest(c.id, extra.id, 160, 900))
        assertEquals(extra.id, api.continueWatching().items.single().watchProgress?.episodeId)
        assertEquals("completed", api.content(c.id).libraryStatus)
        api.saveProgress(ProgressRequest(c.id, extra.id, 899, 900))
        assertTrue(api.continueWatching().items.isEmpty())
        assertEquals("completed", api.content(c.id).libraryStatus)
    }

    @Test fun onlyZeroSeasonContinuesByFileIdAndCompletesNormally() = runBlocking {
        serve(regular = false, extra = false)
        val c = api.resolve(card)
        val (first, second) = c.seasons.single().episodes
        api.saveProgress(ProgressRequest(c.id, first.id, 899, 900))
        assertEquals(second.id, api.continueWatching().items.singleOrNull()?.watchProgress?.episodeId)
        api.saveProgress(ProgressRequest(c.id, second.id, 899, 900))
        assertTrue(api.continueWatching().items.isEmpty())
        assertEquals("completed", api.content(c.id).libraryStatus)
    }

    @Test fun regularFinaleCompletesWholeShowWithoutForcingBonusFolders() = runBlocking {
        serve()
        val c = api.resolve(card)
        val store = WatchListStore(env.db)
        val list = store.create("Вечер", listOf(c.listTitle(), c.listTitle(0)))
        val main = c.seasons.single { it.seasonNum == 1 }.episodes
        for (ep in main) api.saveProgress(ProgressRequest(c.id, ep.id, 899, 900))
        assertTrue(api.continueWatching().items.isEmpty())
        val fresh = api.content(c.id)
        assertEquals("completed", fresh.libraryStatus)
        assertEquals(main.first().id, EpisodeLogic.firstToPlay(fresh)?.id)
        assertNull(c.listTitle().episodesForList(fresh)?.resumeIndex)
        assertEquals(listOf(true, false), store.lists().single { it.id == list }.entries.map { it.done })
    }
}
