package tv.citylink.app.local

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class KareliaParsingTest {
    /** Вывод Go-парсера (internal/scraper/updates.go) на той же фикстуре. */
    @Serializable
    private data class GoItem(
        val ID: Int, val Title: String, val OriginalTitle: String, val Description: String,
        val Genres: List<String>? = null, val RatingKP: Double, val RatingKPID: String, val ImageHash: String,
    )

    private fun UpdateItem.toGo() = GoItem(id, title, originalTitle, description, genres.ifEmpty { null }, ratingKp, ratingKpId, imageHash)

    private val lenient = Json { ignoreUnknownKeys = true }

    private val karelia = FakeKarelia()

    @After fun tearDown() = karelia.shutdown()

    @Test fun `updates page matches Go parser`() {
        val golden = lenient.decodeFromString<List<GoItem>>(fixture("updates.golden.json"))
        val parsed = UpdatesParser.parse(fixture("updates.html"))
        assertEquals(golden, parsed.map { it.toGo() })
        val first = parsed.first()
        assertEquals("Jin Tian Shi Tai Yang Yu", first.originalTitle)
        assertEquals(listOf("Драма", "Романтика"), first.genres)
        assertTrue(first.description.startsWith("Чжэн Юй"))
    }

    /** Сверка на полной живой странице: KP_FULL_HTML + KP_FULL_GOLDEN (снимаются вручную). */
    @Test fun `full updates page matches Go parser`() {
        val html = System.getenv("KP_FULL_HTML")?.let(::File)
        val gold = System.getenv("KP_FULL_GOLDEN")?.let(::File)
        assumeTrue(html?.exists() == true && gold?.exists() == true)
        val golden = lenient.decodeFromString<List<GoItem>>(gold!!.readText())
        val ours = UpdatesParser.parse(html!!.readText()).map { it.toGo() }
        assertEquals(golden.map { it.ID }, ours.map { it.ID })
        val diff = golden.zip(ours).filter { (g, o) -> g != o }.joinToString("\n") { (g, o) -> "go=$g\nkt=$o" }
        assertEquals("", diff)
    }

    @Test fun `updates without cards falls back to whole page`() {
        val html = """<h2 class="title"><a href="/video/7" data-id="7">  Тест  </a></h2>
            <div class="original-title">Test</div>"""
        assertEquals(listOf(UpdateItem(id = 7, title = "Тест", originalTitle = "Test")), UpdatesParser.parse(html))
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
