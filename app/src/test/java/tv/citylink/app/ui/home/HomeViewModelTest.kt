package tv.citylink.app.ui.home

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule
import tv.citylink.app.testutil.items

class HomeViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())

    private val api = FakeApi()
    private fun vm() = HomeViewModel(WatchRepository(api), ContentRepository(api))

    @Test fun loadsThreeRowsInParallel() = runTest(main.dispatcher) {
        api.onContinue = { delay(100); items(1) }
        api.onUpdates = { delay(100); items(2, 3) }
        api.onHistory = { delay(100); items(4) }
        val vm = vm()
        advanceTimeBy(150)
        val s = vm.state.value as HomeUiState.Ready
        assertEquals(listOf(1), s.continueItems.map { it.id })
        assertEquals(listOf(2, 3), s.updates.map { it.id })
        assertEquals(listOf(4), s.history.map { it.id })
    }

    @Test fun networkErrorGivesErrorState() = runTest(main.dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        assertEquals(HomeUiState.Error("Сервер недоступен"), vm.state.value)

        api.onUpdates = { items(2) }
        vm.retry()
        advanceUntilIdle()
        val s = vm.state.value as HomeUiState.Ready
        assertTrue(s.continueItems.isEmpty())
        assertEquals(listOf(2), s.updates.map { it.id })
    }

    @Test fun emptyGivesEmpty() = runTest(main.dispatcher) {
        api.onContinue = { items() }
        api.onUpdates = { items() }
        api.onHistory = { items() }
        val vm = vm()
        advanceUntilIdle()
        assertEquals(HomeUiState.Empty, vm.state.value)
    }

    @Test fun progressEventMarksStaleAndResumeReloads() = runTest(main.dispatcher) {
        api.onContinue = { items(1) }
        api.onUpdates = { items(2) }
        api.onHistory = { items(3) }
        val watch = WatchRepository(api)
        val vm = HomeViewModel(watch, ContentRepository(api))
        advanceUntilIdle()
        vm.onResume()
        advanceUntilIdle()
        assertEquals(1, api.calls.count { it == "continue" }) // не stale — без перезагрузки

        api.onContinue = { items(1, 5) }
        watch.saveProgress(5, 50, 10, 100)
        advanceUntilIdle()
        vm.onResume()
        advanceUntilIdle()
        assertEquals(2, api.calls.count { it == "continue" })
        assertEquals(1, api.calls.count { it == "updates:1" })
        assertEquals(listOf(1, 5), (vm.state.value as HomeUiState.Ready).continueItems.map { it.id })
    }

    @Test fun dismissRemovesFromContinue() = runTest(main.dispatcher) {
        api.onContinue = { items(1, 2) }
        api.onUpdates = { items(3) }
        api.onHistory = { items() }
        val vm = vm()
        advanceUntilIdle()
        vm.dismiss(1)
        advanceUntilIdle()
        assertTrue("dismiss:1" in api.calls)
        assertEquals(listOf(2), (vm.state.value as HomeUiState.Ready).continueItems.map { it.id })
    }

    @Test fun loadMoreAppendsPage2() = runTest(main.dispatcher) {
        api.onContinue = { items() }
        api.onHistory = { items() }
        api.onUpdates = { p -> if (p == 1) items(1, 2) else if (p == 2) items(3) else items() }
        val vm = vm()
        advanceUntilIdle()
        vm.loadMoreUpdates()
        vm.loadMoreUpdates() // дубль во время загрузки игнорируется
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3), (vm.state.value as HomeUiState.Ready).updates.map { it.id })
        assertEquals(1, api.calls.count { it == "updates:2" })
        vm.loadMoreUpdates()
        advanceUntilIdle()
        vm.loadMoreUpdates() // страница 3 пустая — конец, больше не грузим
        advanceUntilIdle()
        assertEquals(1, api.calls.count { it == "updates:3" })
        assertEquals(0, api.calls.count { it == "updates:4" })
    }

    @Test fun backgroundSyncFillsEmptyScreen() = runTest(main.dispatcher) {
        val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        api.onContinue = { items() }
        api.onUpdates = { items() }
        api.onHistory = { items() }
        val vm = HomeViewModel(WatchRepository(api), ContentRepository(api, changed))
        advanceUntilIdle()
        assertEquals(HomeUiState.Empty, vm.state.value)

        api.onUpdates = { items(7, 8) }
        changed.emit(Unit)
        advanceUntilIdle()
        assertEquals(listOf(7, 8), (vm.state.value as HomeUiState.Ready).updates.map { it.id })
    }

    @Test fun backgroundSyncPrependsFreshUpdatesKeepingLoadedPages() = runTest(main.dispatcher) {
        val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        api.onContinue = { items(1) }
        api.onHistory = { items() }
        api.onUpdates = { p -> if (p == 1) items(2, 3) else items(4) }
        val vm = HomeViewModel(WatchRepository(api), ContentRepository(api, changed))
        advanceUntilIdle()
        vm.loadMoreUpdates()
        advanceUntilIdle()

        api.onContinue = { items(1, 9) }
        api.onUpdates = { p -> if (p == 1) items(5, 2) else items() }
        changed.emit(Unit)
        advanceUntilIdle()
        val s = vm.state.value as HomeUiState.Ready
        assertEquals(listOf(5, 2, 3, 4), s.updates.map { it.id })
        assertEquals(listOf(1, 9), s.continueItems.map { it.id })
    }
}
