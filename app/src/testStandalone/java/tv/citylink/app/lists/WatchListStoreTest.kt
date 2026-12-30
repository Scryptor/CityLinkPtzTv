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
            removeV6EpisodeColumns()
            exec("PRAGMA user_version = 3")
            val id = upsertCard(Site.VIDEO, ContentDto(sourceId = 8103, title = "Мстители", year = 2012, ratingKpId = "263531"), 1)
            exec("INSERT INTO user_library(content_id,status,rating,manual,added_at,updated_at) VALUES(?, 'completed', 9, 1, 1, 1)", id)
        }
        val up = WatchListStore(reopen())
        val list = up.lists().single()
        assertEquals(56, list.entries.size)
        assertEquals("Marvel", list.name)
        assertEquals(listOf(
                6311, 11179, 4627, 8063, 5911, 6235, 8103, 10921, 9764, 12558,
                12596, 21150, 21002, 17799, 18890, 23417, 21912, 19741, 22499, 25078,
                24092, 26798, 27159, 35212, 33763, 35447, 36395, 34353, 27718, 37007,
                37860, 36544, 39327, 38301, 39434, 40202, 41183, 35212, 5424, 11707,
                5426, 6089, 6199, 10176, 12432, 18537, 18964, 20751, 24264, 27548,
                32546, 44270, 45720, 46275, 46754, 49533,
            ), list.entries.map { it.item.sourceId })
        assertEquals(56, list.entries.distinctBy { it.item.key }.size)
        val loki = list.entries.map { it.item }.filter { it.title == "Локи" }
        assertEquals(listOf(1, 2), loki.map { it.season })
        assertEquals(2023, loki.last().displayYear)
        for (id in listOf(25078, 24092)) {
            assertTrue(list.entries.single { it.item.sourceId == id }.item.note.contains("титр"))
        }
        assertFalse(list.entries.last().item.note.contains("Людей Икс"))
        assertEquals(listOf(8103), list.entries.filter { it.done }.map { it.item.sourceId })
        up.delete(list.id)
        assertTrue(WatchListStore(reopen()).lists().isEmpty())
        assertEquals(9, reopen().read { int("SELECT rating FROM user_library") })
    }

    private val originalIds = listOf(6311,11179,6235,8103,12558,12596,21150,21002,18890,19741,22499,25078,24092,
        27159,35212,33763,27718,37007,37860,39434,41183,35212,45720,46275,46754,49533)

    private suspend fun previousInstall(path: String): WatchListStore {
        val db = LocalDb(JdbcDriver(), path)
        db.write {
            exec("DELETE FROM watch_items")
            exec("UPDATE watch_lists SET name='Marvel · Короткий список'")
            appendTitles(1, marvelTitles.filter { it.sourceId in originalIds })
        }
        return WatchListStore(db)
    }

    private suspend fun upgradeFromV4(path: String): WatchListStore {
        // Сначала готовим пользовательские записи через текущий DAO, затем
        // возвращаем схему к v4 непосредственно перед проверкой миграции.
        LocalDb(JdbcDriver(), path).write {
            removeV6EpisodeColumns()
            exec("PRAGMA user_version=4")
        }
        return WatchListStore(LocalDb(JdbcDriver(), path))
    }

    @Test fun expandsInPlacePreservingPlaybackAndCustomNotesOnUpgradeFrom033() = runBlocking {
        val path = tmp.newFile().path
        val old = previousInstall(path)
        val before = old.lists().single()
        assertEquals(originalIds, before.entries.map { it.item.sourceId })
        old.setWatched(before.entries[2].id, true)
        old.start(before.entries[21].id)
        old.note(before.entries.last().id, "Моя заметка")
        val personal = old.create("Мой выбор", before.entries.take(2).map { it.item })
        val savedCopy = old.lists().single { it.id == personal }
        fun reopen() = WatchListStore(LocalDb(JdbcDriver(),path))
        val after = upgradeFromV4(path).lists()
        assertEquals(2, after.size)
        val updated = after.single { it.id == before.id }
        assertEquals(savedCopy, after.single { it.id == personal })
        assertEquals("Marvel", updated.name)
        assertEquals(marvelTitles.map { it.key }, updated.entries.map { it.item.key })
        assertEquals(before.entries.map { it.id }, updated.entries.filter { it.item.sourceId in originalIds }.map { it.id })
        assertEquals(before.entries[2].id, updated.entries.single { it.done }.id)
        assertEquals(before.entries[21].id, updated.resume!!.id)
        assertEquals("Моя заметка", updated.entries.last().item.note)
        assertEquals(after, reopen().lists())
    }

    @Test fun upgradeDoesNotRecreateDeletedListsOrReplacePersonalLists() = runBlocking {
        for (deleted in listOf(true,false)) {
            val path = tmp.newFile().path
            val old = previousInstall(path)
            if (deleted) old.delete(1) else old.rename(1,"Смотрим с семьёй")
            old.create("Marvel · Короткий список", marvelTitles.take(1))
            val before = old.lists()
            assertEquals(before, upgradeFromV4(path).lists())
        }
    }

    @Test fun upgradeKeepsCustomOrderAndSkipsRemovedOriginalOrAlreadyAddedTitle() = runBlocking {
        val path = tmp.newFile().path
        val old = previousInstall(path)
        val first = old.lists().single()
        old.remove(first.entries[2].id)
        old.move(first.entries[3].id, 0)
        val extra = ListTitle("video", 989898, "Мой фильм", 2020)
        old.add(1, listOf(extra, ListTitle("video", 4627, "Железный человек 2",2010,"411924")))
        val before = old.lists().single()
        val updated = upgradeFromV4(path).lists().single()
        assertEquals(before.entries.map { it.id }, updated.entries.filter { row -> before.entries.any { it.id == row.id } }.map { it.id })
        assertFalse(updated.entries.any { it.item.sourceId == 6235 })
        assertEquals(1, updated.entries.count { it.item.sourceId == 4627 })
        assertEquals(56, updated.entries.size)
    }

    @Test fun upgradeKeepsPreviouslyAddedIronManTwoInItsIntendedPosition() = runBlocking {
        val path = tmp.newFile().path
        val old = previousInstall(path)
        old.add(1,listOf(ListTitle("video",4627,"Железный человек 2",2010,"411924")))
        val id = old.lists().single().entries.last().id
        old.move(id,2)
        old.note(id,"Не пропустить титры")
        val entries = upgradeFromV4(path).lists().single().entries
        assertEquals(marvelTitles.map { it.key },entries.map { it.item.key })
        assertEquals(id,entries[2].id)
        assertEquals("Не пропустить титры",entries[2].item.note)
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
        assertEquals(56, store.lists().single { it.id == marvel.id }.entries.size)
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
        suspend fun loki(season: Int) = list().entries.single { it.item.sourceId == 35212 && it.item.season == season }
        val first = loki(1)
        store.start(first.id)
        db.write { exec("INSERT INTO episodes_watched(content_id,episode_id,watched_at) VALUES(?,111,1),(?,112,1)",content,content) }
        assertFalse(loki(1).done)
        assertEquals(first.id,list().resume?.id)
        db.write { exec("INSERT INTO episodes_watched(content_id,episode_id,watched_at) VALUES(?,122,2)",content) }
        assertTrue(loki(1).done)
        assertFalse(loki(2).done)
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
        val entry = store.lists().single().entries.single { it.item.sourceId == 25078 }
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
        val i = list.entries.indexOfFirst { it.item.sourceId == 35212 && it.item.season == 1 }
        val step = WatchStep(list.name, i + 1, list.entries.size, list.entries[i], list.entries[i + 1])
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
