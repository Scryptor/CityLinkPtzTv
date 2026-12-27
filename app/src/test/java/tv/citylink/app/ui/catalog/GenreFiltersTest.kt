package tv.citylink.app.ui.catalog

import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.CatalogFilter

class GenreFiltersTest {
    @Test fun panelDistinguishesExcludedGenresAndPreservesBothSignsInShortSummary() {
        val options = listOf(1 to "Драма", 14 to "Комедия", 15 to "Мелодрама")
        val noDrama = CatalogFilter(excludedGenres = setOf(1))
        assertEquals("−Драма", noDrama.genreSummary(options))
        assertEquals("+Комедия  −Драма", noDrama.cycleGenre(14).genreSummary(options))
        assertEquals("+1  −2", noDrama.copy(genres = "14", excludedGenres = setOf(1, 15)).genreSummary(options))
        assertEquals("Все", noDrama.clearGenres().genreSummary(options))
    }

    @Test fun cycleChangesOnlyTheCurrentGenreAndNeverSendsExclusions() {
        val comedy = CatalogFilter(yearFrom = 2020, quality = "2,3").cycleGenre(14)
        val both = comedy.cycleGenre(1)
        assertEquals("1,14", both.toQuery(1)["genres"])
        val noDrama = both.cycleGenre(1)
        assertEquals(setOf(1), noDrama.excludedGenres)
        assertEquals(comedy.toQuery(1), noDrama.toQuery(1))
        assertEquals(comedy, noDrama.cycleGenre(1))
        val neither = noDrama.cycleGenre(14)
        assertEquals(setOf(1, 14), neither.excludedGenres)
        assertEquals(mapOf("type" to "film", "page" to "2", "yearFrom" to "2020", "quality" to "2,3"),
            neither.toQuery(2))
        assertEquals(3, neither.activeCount())
        assertEquals(setOf(14), neither.cycleGenre(1).excludedGenres)
        assertEquals(CatalogFilter(yearFrom = 2020, quality = "2,3"), neither.cycleGenre(1).cycleGenre(14))
    }
}
