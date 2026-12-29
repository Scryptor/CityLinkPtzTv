package tv.citylink.app.ui.library

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.LibraryRepository
import tv.citylink.app.data.LibraryTab
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.LibraryResponse
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    private val api = FakeApi().apply {
        onLibrary = { status, newEp, page ->
            LibraryResponse(
                items = listOf(ContentDto(id = page * 10 + (if (newEp == 1) 1 else 0))),
                page = page,
                pages = 2,
                counts = mapOf("all" to 5, "watching" to 2, "newEpisodes" to 1, "planned" to 1, "completed" to 1, "dropped" to 0),
            )
        }
    }

    @Test fun countsMappedFromServerKeys() = runTest(main.dispatcher) {
        val vm = LibraryViewModel(LibraryRepository(api))
        advanceUntilIdle()
        val c = vm.state.value.counts
        assertEquals(5, c[LibraryTab.ALL])
        assertEquals(1, c[LibraryTab.NEW])
        assertEquals(0, c[LibraryTab.DROPPED])
    }

    @Test fun tabSwitchReloads() = runTest(main.dispatcher) {
        val vm = LibraryViewModel(LibraryRepository(api))
        advanceUntilIdle()
        vm.selectTab(LibraryTab.NEW)
        advanceUntilIdle()
        assertEquals(LibraryTab.NEW, vm.state.value.tab)
        assertEquals(listOf(11), vm.state.value.items.map { it.id })
        assertTrue("library:null:1:1" in api.calls)
    }

    @Test fun loadMoreUntilLastPage() = runTest(main.dispatcher) {
        val vm = LibraryViewModel(LibraryRepository(api))
        advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()
        vm.loadMore(); advanceUntilIdle()
        assertEquals(listOf(10, 20), vm.state.value.items.map { it.id })
        assertTrue(vm.state.value.endReached)
    }

    @Test fun returningWithADistantFocusKeepsTheLoadedRows() = runTest(main.dispatcher) {
        val vm = LibraryViewModel(LibraryRepository(api))
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        vm.lastFocusKey = "id:20"
        vm.onResume()
        advanceUntilIdle()
        assertEquals(listOf(10, 20), vm.state.value.items.map { it.id })
        assertTrue(vm.state.value.endReached)
    }

    @Test fun failedRefreshNeverReplacesTheScrolledGridWithAHalfLoadedPage() = runTest(main.dispatcher) {
        val vm = LibraryViewModel(LibraryRepository(api))
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        val original = vm.state.value
        api.onLibrary = { _, _, page ->
            if (page == 2) throw java.io.IOException()
            LibraryResponse(listOf(ContentDto(id = 77)), page, pages = 2)
        }
        vm.refreshLoadedPages()
        advanceUntilIdle()
        assertEquals(original.items, vm.state.value.items)
        assertEquals(original.counts, vm.state.value.counts)
        assertTrue(vm.state.value.error != null)
        api.onLibrary = { _, _, page -> LibraryResponse(listOf(ContentDto(id = page)), page, pages = 2) }
        vm.refreshLoadedPages()
        advanceUntilIdle()
        assertEquals(listOf(1, 2), vm.state.value.items.map { it.id })
        assertEquals(null, vm.state.value.error)
    }

    @Test fun removingTheLastItemOnPageTwoShrinksTheLibraryAndUpdatesCounts() = runTest(main.dispatcher) {
        val vm = LibraryViewModel(LibraryRepository(api))
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        api.onLibrary = { _, _, page ->
            assertEquals(1, page)
            LibraryResponse(listOf(ContentDto(id = 10)), page, pages = 1, counts = mapOf("all" to 1))
        }
        vm.refreshLoadedPages()
        advanceUntilIdle()
        assertEquals(listOf(10), vm.state.value.items.map { it.id })
        assertEquals(1, vm.state.value.counts[LibraryTab.ALL])
        assertTrue(vm.state.value.endReached)
    }

    @Test fun onResumeReloads() = runTest(main.dispatcher) {
        val vm = LibraryViewModel(LibraryRepository(api))
        advanceUntilIdle()
        vm.onResume()
        advanceUntilIdle()
        assertEquals(2, api.calls.count { it == "library:null:null:1" })
    }
}
