package tv.citylink.app.ui.search

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.SearchRepository
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule
import tv.citylink.app.testutil.items

class SearchViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    private val api = FakeApi().apply { onSearch = { _, _ -> items(1) } }

    @Test fun debouncesAndRequiresTwoChars() = runTest(main.dispatcher) {
        val vm = SearchViewModel(SearchRepository(api))
        vm.input('м')
        advanceTimeBy(500); runCurrent()
        assertTrue(api.calls.none { it.startsWith("search") })
        assertEquals(SearchUiState.Idle, vm.results.value)
        vm.input('а')
        advanceTimeBy(399); runCurrent()
        assertTrue(api.calls.none { it.startsWith("search") })
        advanceTimeBy(2); runCurrent()
        assertEquals(listOf("search:ма:null"), api.calls)
        assertEquals(listOf(1), (vm.results.value as SearchUiState.Results).items.map { it.id })
    }

    @Test fun staleResultIgnored() = runTest(main.dispatcher) {
        api.onSearch = { q, _ -> if (q == "ма") { delay(1000); items(1) } else items(2) }
        val vm = SearchViewModel(SearchRepository(api))
        vm.input('м'); vm.input('а')
        advanceTimeBy(450); runCurrent() // «ма» ушёл, медленный
        vm.input('т')
        advanceTimeBy(450); runCurrent() // «мат» отменяет «ма»
        advanceTimeBy(2000); runCurrent()
        assertEquals(listOf(2), (vm.results.value as SearchUiState.Results).items.map { it.id })
    }

    @Test fun typeChangeResearches() = runTest(main.dispatcher) {
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery("матрица")
        advanceTimeBy(500); runCurrent()
        vm.setType("film")
        advanceTimeBy(500); runCurrent()
        assertEquals(listOf("search:матрица:null", "search:матрица:film"), api.calls)
    }

    @Test fun backspaceOnEmptyReturnsFalse() = runTest(main.dispatcher) {
        val vm = SearchViewModel(SearchRepository(api))
        assertFalse(vm.backspace())
        vm.input('a')
        assertTrue(vm.backspace())
        assertEquals("", vm.query.value)
    }

    @Test fun emptyAndError() = runTest(main.dispatcher) {
        api.onSearch = { _, _ -> items() }
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery("zz")
        advanceTimeBy(500); runCurrent()
        assertEquals(SearchUiState.Empty, vm.results.value)
        api.onSearch = { _, _ -> throw java.io.IOException() }
        vm.setQuery("zzz")
        advanceTimeBy(500); runCurrent()
        assertEquals(SearchUiState.Error("Сервер недоступен"), vm.results.value)
    }
}
