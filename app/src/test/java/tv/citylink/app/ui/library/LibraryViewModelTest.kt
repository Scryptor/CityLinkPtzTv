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

    @Test fun onResumeReloads() = runTest(main.dispatcher) {
        val vm = LibraryViewModel(LibraryRepository(api))
        advanceUntilIdle()
        vm.onResume()
        advanceUntilIdle()
        assertEquals(2, api.calls.count { it == "library:null:null:1" })
    }
}
