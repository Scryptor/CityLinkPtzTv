package tv.citylink.app.ui.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.citylink.app.data.CatalogFilter
import tv.citylink.app.data.CatalogSection

class CatalogFiltersTest {
    @Test fun ratingUsesIntegerStepsAndDoesNotCrossTheOtherLimit() {
        var rating = Bounds()
        repeat(3) { rating = rating.step(false, -1, 1..10) }
        repeat(3) { rating = rating.step(true, -1, 1..10) }
        assertEquals(Bounds(6, 8), rating)
        assertEquals("6–8", rating.label)
        assertEquals("7–8", rating.step(false, 1, 1..10).label)
        assertEquals(Bounds(8, 8), rating.step(false, 5, 1..10))
        assertEquals(Bounds(6, 6), rating.step(true, -5, 1..10))
    }

    @Test fun yearCanBeOpenEndedOrExact() {
        val years = 1900..2026
        val from = Bounds().step(false, -1, years).step(false, -1, years)
        assertEquals("от 2025", from.label)
        assertEquals("2025–2026", from.step(true, 1, years).label)
        assertEquals("до 2026", Bounds().step(true, 1, years).label)
        assertEquals("2025", Bounds(2025, 2025).label)
    }

    @Test fun multipleSelectionsAreIndependentAndHaveStableCacheKeys() {
        val a = "".toggleId("14").toggleId("1")
        assertEquals("1,14", a)
        assertEquals("14", a.toggleId("1"))
        assertEquals("", a.toggleId("1").toggleId("14"))
        assertEquals("2,3", "3".toggleId("2"))
    }

    @Test fun collectionsKeepTheirOwnOrderAndFilters() {
        val catalog = CatalogFilter(country = -1, ascending = true, kpTo = 8.0)
        val top = catalog.copy(section = CatalogSection.MONTH)
        assertTrue(Field.SORT in catalog.fields(true))
        assertFalse(Field.SORT in top.fields(true))
        assertFalse(Field.COUNTRY in catalog.fields(false))
        assertFalse(Field.SECTION in catalog.fields(false))
        assertEquals("created", catalog.toQuery(1)["sorting"])
        assertEquals("asc", catalog.toQuery(1)["sortOrder"])
        assertEquals(mapOf("type" to "film", "page" to "1", "section" to "month",
            "country" to "-1", "kpTo" to "8"), top.toQuery(1))
    }

    @Test fun countsUseTheCorrectRussianForm() {
        assertEquals("462 фильма", countLabel(462, "film"))
        assertEquals("21 сериал", countLabel(21, "series"))
        assertEquals("113 мультфильмов", countLabel(113, "cartoon"))
        assertEquals("0 фильмов", countLabel(0, "film"))
    }
}
