package tv.citylink.app.ui.catalog

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.CatalogRepository
import tv.citylink.app.data.CatalogSection
import tv.citylink.app.data.DiscoverySource
import tv.citylink.app.data.SearchPage
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.GenreDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule
import tv.citylink.app.testutil.down

@OptIn(ExperimentalCoroutinesApi::class)
class GenrePagingTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    private val api = object : FakeApi(), DiscoverySource {
        override suspend fun catalogGenres(type: String) = listOf(GenreDto(1, "Драма"), GenreDto(14, "Комедия"))
        override suspend fun searchPage(query: String, type: String?, pages: Map<String, Int>?) = SearchPage(emptyList())
    }

    private fun movie(id: Int, vararg genres: Int) =
        ContentDto(sourceSite = "video", sourceId = id, genres = genres.map { GenreDto(it, "") })

    @Test fun oneExclusionUsesCachedIntersectionOnlyForTheSameQuery() = runTest(main.dispatcher) {
        api.onCatalog = { p ->
            if (p["genres"] == "1,14") {
                ItemsResponse(listOf(movie(101, 1, 14)), total = 27)
            } else {
                ItemsResponse((1..20).map { movie(it, 14) }, total = 85)
            }
        }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.update { it.copy(genres = "1,14") }
        advanceUntilIdle()
        vm.update { it.cycleGenre(1) }
        advanceUntilIdle()
        assertEquals(58, vm.state.value.total)
        assertEquals(2, api.calls.size)
        vm.update { it.copy(yearFrom = 2024) }
        advanceUntilIdle()
        assertNull(vm.state.value.total)
    }

    @Test fun exclusionsSkipEmptyPagesAndDoNotPoisonSharedPageCache() = runTest(main.dispatcher) {
        api.onCatalog = { p ->
            val rows = when (p["page"]) {
                "1" -> listOf(movie(1, 14, 1), movie(2, 15, 14))
                "2" -> listOf(movie(3, 14), movie(4, 1, 14))
                "3" -> listOf(movie(3, 14), movie(5, 14, 7))
                else -> error("past last page")
            }
            ItemsResponse(rows, total = 6, isLastPage = p["page"] == "3")
        }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.update { it.copy(genres = "14", excludedGenres = setOf(1, 15), kpFrom = 6.0, kpTo = 8.0) }
        advanceUntilIdle()
        assertEquals(listOf(3, 5), vm.state.value.items.map { it.sourceId })
        assertTrue(vm.state.value.endReached)
        assertEquals(2, vm.state.value.total)
        assertEquals(2, vm.state.value.activeCount)
        vm.update { it.copy(excludedGenres = emptySet()) }
        advanceUntilIdle()
        assertEquals(listOf(1, 2), vm.state.value.items.map { it.sourceId })
        assertEquals(6, vm.state.value.total)
        assertEquals(3, api.calls.size)
    }

    @Test fun fillsGridBeforePausingAndResumesFromNextRawPage() = runTest(main.dispatcher) {
        val pages = mutableListOf<Int>()
        api.onCatalog = { p ->
            val page = p.getValue("page").toInt()
            pages += page
            val rows = (1..20).map { movie((page - 1) * 20 + it, if (it <= 10) 1 else 14) }
            ItemsResponse(rows, page = page, pages = 4, total = 80, isLastPage = page == 4)
        }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.update { it.copy(excludedGenres = setOf(1, 15)) }
        advanceUntilIdle()
        assertEquals(listOf(1, 2), pages)
        assertEquals((11..20).toList() + (31..40).toList(), vm.state.value.items.map { it.sourceId })
        assertNull(vm.state.value.total)
        assertFalse(vm.state.value.endReached)
        vm.loadMore()
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3, 4), pages)
        assertEquals(40, vm.state.value.total)
        assertTrue(vm.state.value.endReached)
    }

    @Test fun retryKeepsPartialResultsAndDoesNotSkipFailedPage() = runTest(main.dispatcher) {
        var fail = true
        api.onCatalog = { p ->
            if (p["page"] == "1") ItemsResponse(listOf(movie(1, 1), movie(2, 14)))
            else if (fail) down()
            else ItemsResponse(listOf(movie(3, 14)), isLastPage = true)
        }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.update { it.copy(excludedGenres = setOf(1)) }
        advanceUntilIdle()
        assertEquals("Сервер недоступен", vm.state.value.error)
        assertEquals(listOf(2), vm.state.value.items.map { it.sourceId })
        fail = false
        vm.retry()
        advanceUntilIdle()
        assertEquals(listOf(2, 3), vm.state.value.items.map { it.sourceId })
        assertNull(vm.state.value.error)
    }

    @Test fun changingTypeStopsAnInFlightRefillAndResetsBothGenreLists() = runTest(main.dispatcher) {
        api.onCatalog = { p ->
            when {
                p["type"] == "anime" -> ItemsResponse(listOf(movie(7, 1)), isLastPage = true)
                p["page"] == "1" -> ItemsResponse(listOf(movie(1, 1, 14)))
                else -> { delay(1000); ItemsResponse(listOf(movie(2, 14)), isLastPage = true) }
            }
        }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.update { it.copy(genres = "14", excludedGenres = setOf(1)) }
        runCurrent()
        assertTrue(vm.state.value.loading)
        vm.update { it.copy(type = "anime") }
        advanceUntilIdle()
        assertEquals(listOf(7), vm.state.value.items.map { it.sourceId })
        assertFalse(vm.filter.value.hasGenreFilter)
    }

    @Test fun allHiddenGivesZeroAndChangingSectionKeepsExclusion() = runTest(main.dispatcher) {
        api.onCatalog = { ItemsResponse(listOf(movie(1, 1, 14)), total = 1, isLastPage = true) }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.update { it.copy(excludedGenres = setOf(1)) }
        vm.selectSection(CatalogSection.MONTH)
        advanceUntilIdle()
        assertTrue(vm.state.value.items.isEmpty())
        assertEquals(0, vm.state.value.total)
        assertTrue(vm.state.value.endReached)
        vm.resetFilters()
        advanceUntilIdle()
        assertEquals(1, vm.state.value.total)
        assertEquals(0, vm.state.value.activeCount)
    }
}
