package tv.citylink.app.ui.phone

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.CatalogRepository
import tv.citylink.app.data.SearchRepository
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule
import tv.citylink.app.testutil.items
import tv.citylink.app.ui.catalog.CatalogViewModel
import tv.citylink.app.ui.search.SearchUiState
import tv.citylink.app.ui.search.SearchViewModel

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PhoneOfflineTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())

    @Test fun interruptedSearchCanRetryWithoutWaitingForATimeout() = runTest(main.dispatcher) {
        val api = FakeApi().apply { onSearch = { _, _ -> delay(60_000); items(1) } }
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery("Кино")
        advanceTimeBy(401)
        vm.onNetworkLost()
        assertTrue(vm.results.value is SearchUiState.Error)
        assertEquals("Кино", vm.query.value)
        api.onSearch = { _, _ -> items(2) }
        vm.retry()
        advanceTimeBy(401)
        vm.onNetworkLost()
        assertEquals(2, (vm.results.value as SearchUiState.Results).items.single().id)
    }

    @Test fun catalogKeepsLoadedPageOnDisconnectAndRetriesTheMissingOne() = runTest(main.dispatcher) {
        val api = FakeApi().apply { onCatalog = { params ->
            if (params["page"] == "2") delay(60_000)
            items(1).copy(isLastPage = false)
        } }
        val vm = CatalogViewModel(CatalogRepository(api))
        runCurrent()
        vm.loadMore()
        runCurrent()
        vm.onNetworkLost()
        assertFalse(vm.state.value.loading)
        assertNotNull(vm.state.value.error)
        assertEquals(1, vm.state.value.items.single().id)
        api.onCatalog = { params -> items(params["page"]!!.toInt()).copy(isLastPage = true) }
        vm.retry()
        runCurrent()
        assertEquals(listOf(1, 2), vm.state.value.items.map { it.id })
        assertNull(vm.state.value.error)
    }
}
