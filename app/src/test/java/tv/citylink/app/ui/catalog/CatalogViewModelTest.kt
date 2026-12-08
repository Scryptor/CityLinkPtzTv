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

    @Test fun errorState() = runTest(main.dispatcher) {
        val vm = CatalogViewModel(CatalogRepository(api))
        advanceUntilIdle()
        assertEquals("Сервер недоступен", vm.state.value.error)
    }
}
