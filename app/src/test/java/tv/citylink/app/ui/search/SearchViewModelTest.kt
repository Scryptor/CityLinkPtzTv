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
import tv.citylink.app.data.RecentSearch
import tv.citylink.app.data.SearchRepository
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule
import tv.citylink.app.testutil.items

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    private val api = FakeApi().apply { onSearch = { _, _ -> items(1) } }
    private val recent = RecentSearch(42, "serial", 1001, "Маршрут", "image", "мар", "series")

    @Test fun visiblePostersKeepTheirOwnQueryAndFilterDuringDebounce() = runTest(main.dispatcher) {
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery(" мар ")
        vm.setType("series")
        advanceTimeBy(401)
        vm.input('с')
        vm.setType("film")
        val shown = vm.results.value as SearchUiState.Results
        assertEquals("мар", shown.query)
        assertEquals("series", shown.type)
    }

    @Test fun repeatSearchIsImmediateAndTargetsTheChosenPosterEvenWhenItsDatabaseIdWasZero() = runTest(main.dispatcher) {
        val otherResult = ContentDto(sourceSite = "serial", sourceId = 1002, title = "Марс")
        val selectedResult = ContentDto(sourceSite = "serial", sourceId = 1001, title = "Маршрут")
        api.onSearch = { _, _ -> ItemsResponse(items = listOf(otherResult, selectedResult)) }
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery("ават")
        vm.setType("film")
        vm.repeatSearch(recent)
        runCurrent()
        assertEquals("мар", vm.query.value)
        assertEquals("series", vm.type.value)
        assertEquals("src:serial:1001", (vm.results.value as SearchUiState.Results).focusKey)
        vm.resultFocused("src:serial:1001")
        assertEquals(null, (vm.results.value as SearchUiState.Results).focusKey)
        advanceTimeBy(600)
        assertEquals(listOf("search:мар:series"), api.calls)
    }

    @Test fun repeatingSameTextAfterAnErrorRetriesAndFallsBackToFirstAvailablePoster() = runTest(main.dispatcher) {
        val vm = SearchViewModel(SearchRepository(api))
        api.onSearch = { _, _ -> throw java.io.IOException() }
        vm.repeatSearch(recent)
        runCurrent()
        assertTrue(vm.results.value is SearchUiState.Error)
        api.onSearch = { _, _ -> items(14, 29) }
        vm.repeatSearch(recent)
        runCurrent()
        assertEquals("id:14", (vm.results.value as SearchUiState.Results).focusKey)
    }

    @Test fun typingAfterRecallCancelsPendingFocusAndOldResults() = runTest(main.dispatcher) {
        val vm = SearchViewModel(SearchRepository(api))
        api.onSearch = { q, _ -> if (q == "мар") { delay(300); items(1) } else items(2) }
        vm.repeatSearch(recent)
        runCurrent()
        vm.input('с')
        advanceTimeBy(310)
        assertFalse(vm.results.value is SearchUiState.Results)
        advanceTimeBy(100)
        val shown = vm.results.value as SearchUiState.Results
        assertEquals("марс", shown.query)
        assertEquals(null, shown.focusKey)
    }

    @Test fun lateRepeatCannotStealFocusAfterOpeningHistory() = runTest(main.dispatcher) {
        val vm = SearchViewModel(SearchRepository(api))
        api.onSearch = { _, _ -> delay(250); items(1) }
        vm.repeatSearch(recent)
        runCurrent()
        vm.recentOpened(recent)
        advanceTimeBy(300)
        assertEquals(null, (vm.results.value as SearchUiState.Results).focusKey)
        assertEquals("serial:1001", vm.lastRecentKey)
    }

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
