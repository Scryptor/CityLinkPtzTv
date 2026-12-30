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

class ReviewCountsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val env = LocalEnv(scope)
    private val api = env.api
    private val video = """{"id":48895,"title":"Тест","commentsCount":19,"localVotesCount":111}"""

    @After fun close() {
        scope.cancel()
        env.close()
    }

    private fun counts(c: ContentDto) = c.commentsCount to c.likesCount

    @Test fun searchCatalogResolveAndStoredDetailRetainCountersWithoutFetchingComments() = runBlocking {
        env.karelia.routes = { _, path, _ ->
            when (path) {
                "ajax/search", "ajax/1" -> json("""{"videos":[$video]}""")
                "ajax/filelist/48895" -> json(fixture("filelist.json"))
                "ajax/video/48895" -> json("""{"video":{"id":48895,"title":"Тест"}}""")
                else -> null
            }
        }
        val card = api.search("Тест", "series").items.single()
        assertEquals(19 to 111, counts(card))
        assertEquals(counts(card), counts(api.catalog(mapOf("type" to "series")).items.single()))
        val resolved = api.resolve(card)
        val episode = resolved.seasons.first().episodes.first()
        api.saveProgress(ProgressRequest(resolved.id, episode.id, 80, 2600))
        assertEquals(counts(card), counts(api.content(resolved.id)))
        assertEquals(80, api.content(resolved.id).watchProgress?.positionSec)
        assertEquals(0, env.karelia.count("serial/ajax/comments"))
    }

    @Test fun updateListCountsBelongToTheirOwnTitle() = runBlocking {
        env.karelia.routes = { site, path, _ ->
            if (site == "serial" && path == "ajax/1") json(fixture("latest.json")) else null
        }
        env.sync.syncUpdates()
        val values = env.db.read {
            one("SELECT comments_count, likes_count FROM content WHERE source_id = 48895") {
                it.intOrNull(0) to it.intOrNull(1)
            }
        }
        assertEquals(3 to 5, values)
    }

    @Test fun upgradeFromVersionOneKeepsProgressAndManualLibraryRating() = runBlocking {
        env.karelia.routes = { _, path, _ ->
            if (path == "ajax/filelist/48895") json(fixture("filelist.json")) else null
        }
        val card = api.resolve(ContentDto(sourceSite = "serial", sourceId = 48895, title = "Тест"))
        val episode = card.seasons.last().episodes.first()
        api.saveProgress(ProgressRequest(card.id, episode.id, 315, 1800))
        env.db.read {
            exec("UPDATE user_library SET manual = 1, rating = 9 WHERE content_id = ?", card.id)
            exec("DROP TABLE update_feed")
            exec("ALTER TABLE content DROP COLUMN comments_count")
            exec("ALTER TABLE content DROP COLUMN likes_count")
            removeV6EpisodeColumns()
            exec("PRAGMA user_version = 1")
            Schema.migrate(this)
            assertEquals(Schema.version, int("PRAGMA user_version"))
            assertEquals("ok", one("PRAGMA integrity_check") { it.str(0) })
        }
        val restored = api.content(card.id)
        assertEquals(card.seasons.size, restored.seasons.size)
        assertEquals(episode.id, restored.watchProgress?.episodeId)
        assertEquals(315, restored.watchProgress?.positionSec)
        assertEquals(9, restored.libraryRating)
        assertEquals(null to null, counts(restored))
    }

    @Test fun enrichPreservesActualZeroAndUnknownIsNotZero() = runBlocking {
        env.karelia.routes = { _, path, _ ->
            when (path) {
                "ajax/video/48895" -> json("""{"video":{"id":48895,"commentsCount":0,"localVotesCount":2}}""")
                else -> null
            }
        }
        val card = ContentDto(sourceSite = "serial", sourceId = 48895)
        assertEquals(null to null, counts(card))
        assertEquals(0 to 2, counts(api.resolve(card)))
    }
}
