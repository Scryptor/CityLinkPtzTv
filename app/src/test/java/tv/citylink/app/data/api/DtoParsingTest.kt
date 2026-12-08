package tv.citylink.app.data.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.data.api.dto.LibraryResponse
import tv.citylink.app.data.api.dto.StreamResponse

fun fixture(name: String): String =
    requireNotNull(DtoParsingTest::class.java.classLoader!!.getResource("fixtures/$name")) { name }.readText()

class DtoParsingTest {
    private val json = ApiJson

    @Test fun continueHasProgress() {
        val r = json.decodeFromString<ItemsResponse>(fixture("continue.json"))
        assertTrue(r.items.isNotEmpty())
        assertTrue(r.items.all { it.watchProgress != null })
    }

    @Test fun updatesAndHistoryParse() {
        assertTrue(json.decodeFromString<ItemsResponse>(fixture("updates.json")).items.isNotEmpty())
        assertTrue(json.decodeFromString<ItemsResponse>(fixture("history.json")).items.isNotEmpty())
    }

    @Test fun seriesDetail() {
        val c = json.decodeFromString<ContentDto>(fixture("detail_series.json"))
        assertEquals("series", c.contentType)
        assertTrue(c.seasons.isNotEmpty())
        assertTrue(c.seasons.flatMap { it.episodes }.all { it.hlsUrl.isNotEmpty() })
        assertEquals("watching", c.libraryStatus)
    }

    @Test fun filmDetailIsSeasonZero() {
        val c = json.decodeFromString<ContentDto>(fixture("detail_film.json"))
        assertEquals(0, c.seasons[0].episodes[0].seasonNum)
        assertEquals(0, c.seasons[0].episodes[0].episodeNum)
    }

    @Test fun catalogAndSearchHaveNoLocalId() {
        val cat = json.decodeFromString<ItemsResponse>(fixture("catalog.json"))
        assertTrue(cat.items.isNotEmpty())
        assertTrue(cat.items.all { it.id == 0 && it.sourceId > 0 })
        val s = json.decodeFromString<ItemsResponse>(fixture("search.json"))
        assertTrue(s.items.isNotEmpty())
    }

    @Test fun libraryCounts() {
        val r = json.decodeFromString<LibraryResponse>(fixture("library.json"))
        assertEquals(setOf("all", "watching", "newEpisodes", "planned", "completed", "dropped"), r.counts.keys)
    }

    @Test fun streamDirectUrl() {
        val s = json.decodeFromString<StreamResponse>(fixture("stream.json"))
        assertTrue(s.directUrl.startsWith("http"))
        val legacy = json.decodeFromString<StreamResponse>(fixture("stream_legacy.json"))
        assertEquals("", legacy.directUrl)
        assertNotNull(legacy.url)
    }
}
