package tv.citylink.app.local

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KareliaParsingTest {
    private val karelia = FakeKarelia()

    @After fun tearDown() = karelia.shutdown()

    @Test fun `updates use the ordered catalogue and stop on the last page`() = runTest {
        karelia.routes = { _, path, _ -> if (path == "ajax/1") json(fixture("latest.json")) else null }
        val c = KareliaClient(okhttp3.OkHttpClient(), minIntervalMs = 0, base = karelia::base)
        val rows = c.updates(Site.SERIAL)
        assertEquals(8, rows.size)
        assertEquals("Jin Tian Shi Tai Yang Yu", rows.first().originalTitle)
        assertEquals(listOf("Драма", "Романтика"), rows.first().genresCache.map { it.title })
        assertTrue(rows.first().description.startsWith("Чжэн Юй"))
        assertEquals("2026-12-27 19:00:00.000000", rows.first().updateTime?.date)
        assertEquals(1, karelia.requests.size)
    }

    @Test fun `search, catalog, filelist and video parse real responses`() = runTest {
        karelia.routes = { _, path, _ ->
            when {
                path == "ajax/search" -> json(fixture("search.json"))
                path == "ajax/2" -> json(fixture("catalog.json"))
                path.startsWith("ajax/filelist/") -> json(fixture("filelist.json"))
                path.startsWith("ajax/video/") -> json(fixture("video.json"))
                else -> null
            }
        }
        val c = KareliaClient(okhttp3.OkHttpClient(), minIntervalMs = 0, base = karelia::base)

        val s = c.search(Site.SERIAL, "дом").videos
        assertEquals(listOf(22336, 28634, 25194), s.map { it.id })
        assertEquals("Дом Фарфора", s[0].title)
        assertEquals("", s[0].originalTitle) // null у источника
        assertEquals(7.3, s[0].kinopoiskIndex, 0.001)
        assertEquals(listOf("Драма", "Мелодрама"), s[0].genresCache.map { it.title })
        assertEquals("6e83d34af1e2f26a7f705237ffa40a0341d936cf.jpeg", extractImageHash(s[0].imagePath))
        assertTrue(karelia.requests.any { it.startsWith("serial/ajax/search?query=%D0%B4%D0%BE%D0%BC") })

        val cat = c.catalog(Site.VIDEO, CatalogParams(page = 2, genres = "1,14", kpFrom = 7.5, sorting = "year", yearFrom = 2000))
        assertEquals(23284, cat.videosCount)
        assertEquals(listOf(49341, 49339, 49337), cat.videos.map { it.id })
        assertEquals(
            "video/ajax/2?new&genres=1%2C14&kp_from=8&kp_to=0&sorting=year&year_from=2000",
            karelia.requests.last { it.startsWith("video/ajax/2") },
        )

        val fl = c.filelist(Site.SERIAL, 48895)
        assertEquals(listOf(1, 2), fl.data.map { it.season })
        assertEquals("Сезон 1", fl.data[0].title)
        val f = fl.data[0].files[0]
        assertEquals(465189, f.id)
        assertTrue(f.converted)
        assertTrue(f.convertedUrl.endsWith("index.m3u8"))
        assertEquals("1080p", f.qualityTypeString)
        assertEquals("ColdFilm", f.translation)
        assertEquals("serial/ajax/filelist/48895?reason=play", karelia.requests.last { "filelist" in it })

        val v = c.video(Site.VIDEO, 49341)
        assertEquals("Потерянный рай", v.title)
        assertEquals("10283188", v.kinopoiskId)
        assertEquals(2026, v.year)
        assertEquals(listOf("Южная Корея"), v.countriesCache.map { it.title })
    }

    @Test fun `non-2xx is an IOException`() = runTest {
        val c = KareliaClient(okhttp3.OkHttpClient(), minIntervalMs = 0, base = karelia::base)
        val e = runCatching { c.filelist(Site.VIDEO, 1) }.exceptionOrNull()
        assertTrue(e is java.io.IOException)
    }

    @Test fun `requests to one host are spaced by the rate limit`() = kotlinx.coroutines.runBlocking {
        karelia.routes = { _, _, _ -> json("""{"videos":[]}""") }
        val c = KareliaClient(okhttp3.OkHttpClient(), minIntervalMs = 150, base = karelia::base)
        val t0 = System.currentTimeMillis()
        repeat(3) { c.search(Site.VIDEO, "x") }
        assertTrue("3 запроса не быстрее 2×150 мс", System.currentTimeMillis() - t0 >= 300)
    }
}
