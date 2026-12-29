package tv.citylink.app.films

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import tv.citylink.app.local.JdbcDriver
import tv.citylink.app.local.KareliaClient
import tv.citylink.app.local.LocalDb
import tv.citylink.app.local.Site
import tv.citylink.app.local.toCard
import java.util.concurrent.TimeUnit

/** Явная проверка на реальном каталоге. Не использует ключи, историю зрителя или видеопотоки. */
class FilmCatalogLiveTest {
    @Test fun allFilmCardsAndSearchOrder() {
        assumeTrue(System.getenv("CITYLINK_LIVE_TESTS") == "1")
        runBlocking {
            val client = KareliaClient(OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build())
            val repo = FilmOrderRepository(client, TestFilmStore(), LocalDb(JdbcDriver(), ":memory:"),
                propose = { _, _, _ -> error("Неожиданный запрос к AI") })
            suspend fun results(query: String) = client.search(Site.VIDEO, query).videos.map { it.toCard(Site.VIDEO) }
            for (guide in filmGuide) {
                val query = guide.queries.first()
                val banner = repo.suggest(query, results(query))
                assertEquals(query, guide, banner?.order?.cycle)
                repo.available(guide)
                for (part in guide.parts) {
                    val card = checkNotNull(repo.resolve(part)) { "Нет в каталоге — ${part.title} (${part.year})" }
                    assertEquals(part.title, part.kp.toString(), card.ratingKpId)
                    assertEquals(part.title, part.year, card.year)
                    assertTrue(part.title, card.filesCount > 0)
                    assertEquals(part.title, guide, repo.find(card)?.cycle)
                }
            }
            val query = "Звездные войны"
            assertEquals(1977, repo.suggest(query, results(query))?.order?.movies?.first()?.year)

            // Серия, которую распознаёт сам каталог, проверяется отдельно от справочника.
            val other = "Фантастические твари"
            val anchor = checkNotNull(repo.suggest(other, results(other))).anchor
            val found = checkNotNull(repo.discover(anchor, model = null))
            assertEquals(listOf(797840, 843479, 843772), found.movies.map { it.kp })
            for (part in found.movies) {
                assertEquals(part.kp.toString(), repo.resolve(part)?.ratingKpId)
            }
        }
    }
}
