package tv.citylink.app.lists

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import tv.citylink.app.local.*

/** Полный путь от начальной базы до карточки с файлами. Без плеера, ключей и данных пользователя. */
class WatchListLiveTest {
    @Test fun allMarvelEntriesHavePlayableFilesInTheRightSeason() {
        assumeTrue(System.getenv("CITYLINK_LIVE_TESTS") == "1")
        runBlocking {
            val client = KareliaClient(OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build())
            val db = LocalDb(JdbcDriver(), ":memory:")
            val clock = Clock()
            val api = LocalApi(db, SyncEngine(db, client, client, clock, this), client, clock)
            val lists = LocalWatchLists(db, api, client)
            for ((i, entry) in lists.lists().single().entries.withIndex()) {
                val item = entry.item
                val card = checkNotNull(lists.open(item)) { "Нет карточки №${i+1} ${item.label}" }
                assertEquals(item.label, item.kp, card.ratingKpId)
                assertEquals(item.label, item.sourceId, card.sourceId)
                val episodes = card.seasons.filter { item.season == null || it.seasonNum == item.season }
                    .flatMap { it.episodes }.filter { it.hlsUrl.isNotBlank() }
                assertTrue(item.label, episodes.isNotEmpty())
                if (item.site == "serial") {
                    val last = if (item.sourceId == 33763) 9 else 6
                    assertEquals(item.label, (1..last).toSet(), episodes.map { it.episodeNum }.toSet())
                }
            }
        }
    }
}
