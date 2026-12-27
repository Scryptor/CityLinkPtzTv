package tv.citylink.app.ui.catalog

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.CatalogRepository
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule

private fun page(vararg ids: Int, last: Boolean = false) =
    ItemsResponse(items = ids.map { ContentDto(sourceSite = "video", sourceId = it) }, isLastPage = last)

class CatalogViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    private val api = FakeApi()

    @Test fun loadsFirstPageOnStart() = runTest(main.dispatcher) {
        api.onCatalog = { page(1, 2) }
        val vm = CatalogViewModel(CatalogRepository(api))
        advanceUntilIdle()
        assertEquals(listOf(1, 2), vm.state.value.items.map { it.sourceId })
    }

    @Test fun filterChangeResetsAndCancels() = runTest(main.dispatcher) {
        api.onCatalog = { p ->
            when {
                p["genres"] == "5" -> page(50)
                p["page"] == "2" -> { delay(1000); page(3, 4) }
                else -> page(1, 2)
            }
        }
        val vm = CatalogViewModel(CatalogRepository(api))
        advanceUntilIdle()
        vm.loadMore() // стр. 2 медленная
        advanceTimeBy(100); runCurrent()
        vm.update { it.copy(genres = "5") }
        advanceUntilIdle()
        assertEquals(listOf(50), vm.state.value.items.map { it.sourceId })
        assertEquals("5", vm.filter.value.genres)
    }

    @Test fun loadMoreStopsAtLastPage() = runTest(main.dispatcher) {
        api.onCatalog = { p -> if (p["page"] == "1") page(1) else page(2, last = true) }
        val vm = CatalogViewModel(CatalogRepository(api))
        advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()
        assertEquals(listOf(1, 2), vm.state.value.items.map { it.sourceId })
        assertTrue(vm.state.value.endReached)
        assertEquals(2, api.calls.count { it.startsWith("catalog") })
    }

    @Test fun activeCountCountsPanelFilters() = runTest(main.dispatcher) {
        api.onCatalog = { page(1) }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.update { it.copy(genres = "5", yearFrom = 2020, yearTo = 2022, sorting = "year") }
        advanceUntilIdle()
        assertEquals(2, vm.state.value.activeCount)
        vm.update { it.copy(kpFrom = 7.0, quality = "3") }
        advanceUntilIdle()
        assertEquals(4, vm.state.value.activeCount)
    }

    @Test fun switchingOrderRetainsEveryFilterAndClosingDoesNotRefetch() = runTest(main.dispatcher) {
        val requests = mutableListOf<Map<String, String>>()
        api.onCatalog = { p ->
            requests += p
            page(p.getValue("page").toInt()).copy(total = 16)
        }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.togglePanel()
        vm.update { it.copy(kpFrom = 6.0, kpTo = 8.0) }
        vm.update { it.copy(yearFrom = 2025, yearTo = 2026) }
        vm.update { it.copy(genres = "1,14", country = 198, quality = "2,3", sorting = "kinopoisk") }
        advanceUntilIdle()
        vm.update { it.copy(sorting = "year", ascending = true) }
        advanceUntilIdle()
        vm.closePanel()
        vm.loadMore()
        advanceUntilIdle()
        val common = mapOf(
            "type" to "film", "genres" to "1,14", "quality" to "2,3", "country" to "198",
            "kpFrom" to "6", "kpTo" to "8", "yearFrom" to "2025", "yearTo" to "2026",
        )
        assertEquals(listOf(
            common + mapOf("page" to "1", "sorting" to "kinopoisk"),
            common + mapOf("page" to "1", "sorting" to "year", "sortOrder" to "asc"),
            common + mapOf("page" to "2", "sorting" to "year", "sortOrder" to "asc"),
        ), requests)
        assertEquals(5, vm.state.value.activeCount)
        assertEquals(16, vm.state.value.total)
        vm.resetFilters()
        assertEquals(null, vm.state.value.total)
        advanceUntilIdle()
        assertEquals(mapOf("type" to "film", "page" to "1"), requests.last())
        assertEquals(0, vm.state.value.activeCount)
    }

    @Test fun errorState() = runTest(main.dispatcher) {
        val vm = CatalogViewModel(CatalogRepository(api))
        advanceUntilIdle()
        assertEquals("Сервер недоступен", vm.state.value.error)
    }
}
