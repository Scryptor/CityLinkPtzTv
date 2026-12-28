package tv.citylink.app.lists

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.local.*
import tv.citylink.app.local.ContentQueries.detail

class WatchListStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val db = LocalDb(JdbcDriver(), ":memory:")
    private val store = WatchListStore(db)

    @Test fun upgradePreservesExistingLibraryAndSeedsOnlyOneEditableListOnce() = runBlocking {
        val path = tmp.newFile().path
        fun reopen() = LocalDb(JdbcDriver(), path)
        reopen().write {
            exec("DROP TABLE IF EXISTS watch_items")
            exec("DROP TABLE IF EXISTS watch_lists")
            exec("PRAGMA user_version = 3")
            val id = upsertCard(Site.VIDEO, ContentDto(sourceId = 8103, title = "Мстители", year = 2012, ratingKpId = "263531"), 1)
            exec("INSERT INTO user_library(content_id,status,rating,manual,added_at,updated_at) VALUES(?, 'completed', 9, 1, 1, 1)", id)
        }
        val up = WatchListStore(reopen())
        val list = up.lists().single()
        assertEquals(26, list.entries.size)
        assertEquals(listOf(6311,11179,6235,8103,12558,12596,21150,21002,18890,19741,22499,25078,24092,
            27159,35212,33763,27718,37007,37860,39434,41183,35212,45720,46275,46754,49533),
            list.entries.map { it.item.sourceId })
        assertEquals(listOf(1, 2), list.entries.filter { it.item.title == "Локи" }.map { it.item.season })
        assertEquals(2023, list.entries[21].item.displayYear)
        assertTrue(list.entries[11].item.note.contains("титр"))
        assertTrue(list.entries[12].item.note.contains("титр"))
        assertEquals(listOf(8103), list.entries.filter { it.done }.map { it.item.sourceId })
        up.delete(list.id)
        assertTrue(WatchListStore(reopen()).lists().isEmpty())
        assertEquals(9, reopen().read { int("SELECT rating FROM user_library") })
    }

    @Test fun editsKeepStableIdsManualFlagsAndIndependentCopies() = runBlocking {
        val marvel = store.lists().single()
        val two = marvel.entries.take(2).map { it.item }
        val id = store.create("Вечер", two)
        suspend fun mine() = store.lists().single { it.id == id }
        assertEquals(0, store.add(id, two))
        val first = mine().entries.first().id
        store.rename(id, "Вечер пятницы")
        store.note(first, "Сцена после титров")
        store.setWatched(first, true)
        store.move(first, 1)
        assertEquals("Вечер пятницы", mine().name)
        assertEquals(listOf(11179, 6311), mine().entries.map { it.item.sourceId })
        assertEquals(first, mine().entries.last().id)
        assertEquals("Сцена после титров", mine().entries.last().item.note)
        assertTrue(mine().entries.last().done)
        assertFalse(store.lists().first { it.id == marvel.id }.entries.first().done)
        assertEquals(0, db.read { int("SELECT COUNT(*) FROM user_library") })
        store.setWatched(first, false)
        assertFalse(mine().entries.last().done)
        store.remove(first)
        assertEquals(1, mine().entries.size)
        assertEquals(1, store.add(id, two))
        assertNotEquals(first, mine().entries.last().id)
        assertEquals(26, store.lists().single { it.id == marvel.id }.entries.size)
    }

    @Test fun seasonCountsDistinctEpisodesAcrossTranslationsAndResumeStaysInOrder() = runBlocking {
        val content = db.write {
            val id = upsertCard(Site.SERIAL, ContentDto(sourceId = 35212, title = "Локи", ratingKpId = "1203039", year = 2021), 1)
            for (s in 1..2) {
                exec("INSERT INTO seasons(id,content_id,season_num) VALUES(?,?,?)", s, id, s)
                for (e in 1..2) for (v in 1..2) {
                    val ep = 100*s + 10*e + v
                    exec("INSERT INTO episodes(id,content_id,season_id,source_file_id,season_num,episode_num) VALUES(?,?,?,?,?,?)", ep,id,s,ep,s,e)
                }
            }
            id
        }
        suspend fun list() = store.lists().single()
        val first = list().entries[14]
        store.start(first.id)
        db.write { exec("INSERT INTO episodes_watched(content_id,episode_id,watched_at) VALUES(?,111,1),(?,112,1)",content,content) }
        assertFalse(list().entries[14].done)
        assertEquals(first.id,list().resume?.id)
        db.write { exec("INSERT INTO episodes_watched(content_id,episode_id,watched_at) VALUES(?,122,2)",content) }
        assertTrue(list().entries[14].done)
        assertFalse(list().entries[21].done)
        assertEquals(33763, list().resume?.item?.sourceId)
        assertEquals(33763, list().next(first.id)?.item?.sourceId)
        assertNull(list().next(list().entries.last().id))
        assertNull(list().next(-1))
    }

    @Test fun unmarkThenFinishRestoresAutomaticProgressForOnlyTheReplayedEntry() = runBlocking {
        val movie = store.lists().single().entries.first()
        val other = store.create("Пересмотреть", listOf(movie.item))
        db.write {
            val id = upsertCard(Site.VIDEO, ContentDto(sourceId = movie.item.sourceId, title = movie.item.title,
                ratingKpId = movie.item.kp, year = movie.item.year), 1)
            exec("INSERT INTO user_library(content_id,status,manual,added_at,updated_at) VALUES(?, 'completed', 1, 1, 1)", id)
        }
        val copy = store.lists().first { it.id == other }.entries.single()
        assertTrue(copy.done)
        store.setWatched(movie.id, false)
        store.setWatched(copy.id, false)
        store.start(copy.id)
        assertFalse(store.lists().first { it.id == other }.entries.single().done)
        store.finish(copy.id)
        assertTrue(store.lists().first { it.id == other }.entries.single().done)
        assertFalse(store.lists().first().entries.first().done)
    }

    @Test fun changedCatalogIdFollowsAVerifiedMovieWithoutLosingNotesOrResumePosition() = runBlocking {
        val entry = store.lists().single().entries[11]
        val updated = ContentDto(sourceSite = "video", sourceId = 90000, title = entry.item.title,
            ratingKpId = entry.item.kp, year = entry.item.year, imageHash = "cover")
        db.write { upsertCard(Site.VIDEO, updated, 1) }
        store.start(entry.id)
        store.relink(entry.item, updated.copy(ratingKpId = "99"))
        assertEquals(entry.item, store.lists().single().resume?.item)
        store.relink(entry.item, updated)
        val resume = store.lists().single().resume!!
        assertEquals(entry.id, resume.id)
        assertEquals(entry.item.copy(sourceId = updated.sourceId), resume.item)
        assertEquals("cover", resume.imageHash)
    }

    @Test fun latestProgressInASeasonIncludesTheNextUnplayedEpisodeAndOtherTranslations() = runBlocking {
        val content = db.write {
            val id = upsertCard(Site.SERIAL,
                ContentDto(sourceId = 35212, title = "Локи", ratingKpId = "1203039", year = 2021), 1)
            for (s in 1..2) {
                exec("INSERT INTO seasons(id,content_id,season_num) VALUES(?,?,?)", s, id, s)
                for (n in 1..5) {
                    val ep = 10*s + n
                    exec("""INSERT INTO episodes(id,content_id,season_id,source_file_id,season_num,episode_num)
                        VALUES(?,?,?,?,?,?)""", ep, id, s, ep, s, if (n == 3) 4 else n)
                }
            }
            id
        }
        suspend fun position(ep: Int, sec: Int, time: Int) = db.write {
            exec("""INSERT INTO watch_progress(content_id,episode_id,position_sec,duration_sec,completed,watched_at)
                VALUES(?,?,?,900,0,?)""", content, ep, sec, time)
        }
        val list = store.lists().single()
        val step = WatchStep(list.name, 15, 26, list.entries[14], list.entries[15])
        suspend fun selected() = step.scope(db.read { detail(content)!! })!!.watchProgress
        position(11, 90, 1)
        position(13, 75, 2)
        position(14, 120, 2)
        position(21, 50, 4)
        assertEquals(14, selected()?.episodeId)
        assertEquals(120, selected()?.positionSec)
        position(15, 0, 3)
        assertEquals(15, selected()?.episodeId)
        assertEquals(0, selected()?.positionSec)
        store.resetSeason(content, 1)
        assertNull(selected())
        val remaining = db.read { detail(content)!! }.watchProgress
        assertEquals(21, remaining?.episodeId)
        assertEquals(50, remaining?.positionSec)
    }

    @Test fun sameYearSpecialsAreDifferentEpisodes() = runBlocking {
        val id = store.create("Бонусы", listOf(ListTitle("serial", 91, "Бонусы", 2021, season = 0)))
        val cid = db.write {
            val c = upsertCard(Site.SERIAL, ContentDto(sourceId = 91, title = "Бонусы", year = 2021), 1)
            exec("INSERT INTO seasons(id,content_id,season_num,title) VALUES(1,?,0,'Дополнительно')", c)
            for (ep in 1..2) exec("""INSERT INTO episodes(id,content_id,season_id,source_file_id,season_num,episode_num)
                VALUES(?,?,1,?,0,2021)""", ep, c, ep)
            exec("INSERT INTO episodes_watched(content_id,episode_id,watched_at) VALUES(?,1,1)", c)
            c
        }
        suspend fun isDone() = store.lists().single { it.id == id }.entries.single().done
        assertFalse(isDone())
        db.write { exec("INSERT INTO episodes_watched(content_id,episode_id,watched_at) VALUES(?,2,2)", cid) }
        assertTrue(isDone())
    }

    @Test fun wrongKpOrWrongSourceNeverMatchesAnExistingLink() = runBlocking {
        val item = store.lists().single().entries.first().item
        val card = ContentDto(sourceSite = "video", sourceId = 6311, title = "Первый мститель", ratingKpId = "160946", year = 2011)
        assertTrue(item.matches(card))
        assertFalse(item.matches(card.copy(ratingKpId = "9")))
        assertFalse(item.matches(card.copy(year = 2013)))
        assertFalse(item.matches(card.copy(sourceSite = "serial")))
        assertFalse(item.matches(card.copy(ratingKpId = "", title = "Другой фильм")))
    }
}
