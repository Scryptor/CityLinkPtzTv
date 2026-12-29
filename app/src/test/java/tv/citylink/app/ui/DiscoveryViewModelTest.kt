package tv.citylink.app.ui

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.*
import tv.citylink.app.data.api.CityLinkApi
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.GenreDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule
import tv.citylink.app.testutil.items
import tv.citylink.app.ui.catalog.CatalogViewModel
import tv.citylink.app.ui.home.HomeUiState
import tv.citylink.app.ui.home.HomeViewModel
import tv.citylink.app.ui.search.SearchUiState
import tv.citylink.app.ui.search.SearchViewModel
import java.io.IOException

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DiscoveryViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    private val fake = FakeApi()
    private val requests = mutableListOf<String>()
    private var onPage: suspend (String, Map<String, Int>?) -> SearchPage = { _, _ -> error("missing test response") }
    private var onGenres: suspend (String) -> List<GenreDto> = { emptyList() }
    private val api = object : CityLinkApi by fake, DiscoverySource {
        override suspend fun catalogGenres(type: String) = onGenres(type)
        override suspend fun searchPage(query: String, type: String?, pages: Map<String, Int>?): SearchPage {
            requests += "$query:$type:$pages"
            return onPage(query, pages)
        }
    }

    private fun card(id: Int, site: String = "video") = ContentDto(sourceSite = site, sourceId = id, title = "Тест $id")
    private fun state(vm: SearchViewModel) = vm.results.value as SearchUiState.Results

    @Test fun searchAppendsOnceDeduplicatesWithinSiteAndKeepsFocus() = runTest(main.dispatcher) {
        onPage = { _, pages ->
            if (pages == null) SearchPage(listOf(card(1), card(1, "anime")), mapOf("video" to 2))
            else {
                assertEquals(mapOf("video" to 2), pages)
                delay(120)
                SearchPage(listOf(card(1), card(2)))
            }
        }
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery("тест")
        advanceUntilIdle()
        vm.resultFocused("src:video:1")
        vm.loadMore()
        vm.loadMore()
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(2, requests.size)
        assertEquals(listOf(card(1), card(1, "anime"), card(2)), state(vm).items)
        assertEquals("src:video:1", vm.lastFocusKey)
        assertTrue(state(vm).next.isEmpty())
    }

    @Test fun switchingQueriesDuringAppendDropsLateResponsesAndDoesNotRestartOldPages() = runTest(main.dispatcher) {
        onPage = { query, pages ->
            when {
                pages != null -> {
                    delay(1_000)
                    SearchPage(listOf(card(9)))
                }
                query == "один" -> SearchPage(listOf(card(1)), mapOf("video" to 2))
                else -> SearchPage(listOf(card(2)))
            }
        }
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery("один")
        advanceUntilIdle()
        vm.loadMore()
        runCurrent()
        vm.setQuery("два")
        vm.loadMore()
        advanceTimeBy(300)
        assertEquals("один", state(vm).query)
        advanceUntilIdle()
        assertEquals(listOf(card(2)), state(vm).items)
        assertEquals(3, requests.size)
    }

    @Test fun disconnectDuringDebounceRetriesNewQueryOrCategory() = runTest(main.dispatcher) {
        onPage = { _, pages ->
            if (pages != null) delay(60_000)
            SearchPage(listOf(card(1)), mapOf("video" to 2))
        }
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery("кино")
        advanceUntilIdle()
        for (changeType in listOf(false, true)) {
            vm.loadMore()
            runCurrent()
            assertTrue(state(vm).loadingMore)
            if (changeType) vm.setType("series") else vm.setQuery("дом")
            advanceTimeBy(100)
            vm.onNetworkLost()
            assertTrue(vm.results.value is SearchUiState.Error)
            vm.retry()
            advanceUntilIdle()
            assertEquals("дом", state(vm).query)
            assertEquals(if (changeType) "series" else "", state(vm).type)
            assertEquals(if (changeType) "дом:series:null" else "дом:null:null", requests.last())
        }
    }

    @Test fun disconnectAppendingTheSameSearchKeepsItsCardsAndPage() = runTest(main.dispatcher) {
        onPage = { _, pages ->
            if (pages != null) delay(60_000)
            SearchPage(listOf(card(1)), mapOf("video" to 2))
        }
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery("кино")
        advanceUntilIdle()
        vm.loadMore()
        runCurrent()
        vm.onNetworkLost()
        assertNotNull(state(vm).moreError)
        assertEquals(listOf(card(1)), state(vm).items)
        onPage = { _, pages ->
            assertEquals(mapOf("video" to 2), pages)
            SearchPage(listOf(card(2)))
        }
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(card(1), card(2)), state(vm).items)
    }

    @Test fun failedSecondPageKeepsCardsAndCanRetry() = runTest(main.dispatcher) {
        var fail = true
        onPage = { _, pages ->
            when {
                pages == null -> SearchPage(listOf(card(1)), mapOf("video" to 2))
                fail -> throw IOException()
                else -> SearchPage(listOf(card(2)))
            }
        }
        val vm = SearchViewModel(SearchRepository(api))
        vm.setQuery("дом")
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        assertEquals(listOf(card(1)), state(vm).items)
        assertNotNull(state(vm).moreError)
        fail = false
        vm.loadMore()
        advanceUntilIdle()
        assertNull(state(vm).moreError)
        assertEquals(listOf(card(1), card(2)), state(vm).items)
    }

    @Test fun sectionSwitchResetsPagingAndCannotLeaveCinemaOnSeries() = runTest(main.dispatcher) {
        fake.onCatalog = { params -> items(params.getValue("page").toInt()) }
        val vm = CatalogViewModel(CatalogRepository(api))
        advanceUntilIdle()
        vm.update { it.copy(sorting = "year") }
        vm.selectSection(CatalogSection.CINEMA)
        advanceUntilIdle()
        vm.loadMore()
        advanceUntilIdle()
        assertEquals("", vm.filter.value.sorting)
        assertEquals(listOf(1, 2), vm.state.value.items.map { it.id })
        assertTrue(fake.calls.last().contains("section=cinema"))
        vm.update { it.copy(type = "series") }
        advanceUntilIdle()
        assertEquals(CatalogSection.CATALOG, vm.filter.value.section)
        assertFalse(fake.calls.last().contains("section="))
        assertEquals(listOf(1), vm.state.value.items.map { it.id })
    }

    @Test fun catalogUsesSiteSpecificGenresAndIgnoresDelayedPreviousResponse() = runTest(main.dispatcher) {
        fake.onCatalog = { items(1) }
        onGenres = { type ->
            if (type == "film") {
                delay(400)
                listOf(GenreDto(5, "Боевик"))
            } else listOf(GenreDto(88, "Исекай"))
        }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.togglePanel()
        runCurrent()
        vm.update { it.copy(type = "anime") }
        advanceUntilIdle()
        assertEquals(listOf(88 to "Исекай"), vm.state.value.genres)
        onGenres = { throw IOException() }
        vm.update { it.copy(type = "cartoon") }
        advanceUntilIdle()
        assertTrue(vm.state.value.genres.isNotEmpty())
        assertNull(vm.state.value.error)
    }

    @Test fun picksAreIndependentOfLocalHomeAndPaginate() = runTest(main.dispatcher) {
        fake.onContinue = { items(1) }
        fake.onUpdates = { items(2) }
        fake.onHistory = { items(3) }
        fake.onCatalog = { params ->
            if (params["section"] == "week") throw IOException()
            delay(500)
            val page = params.getValue("page").toInt()
            ItemsResponse(listOf(card(page)), isLastPage = page == 2)
        }
        val vm = HomeViewModel(WatchRepository(api), ContentRepository(api), CatalogRepository(api))
        runCurrent()
        assertEquals(2, (vm.state.value as HomeUiState.Ready).updates.single().id)
        advanceUntilIdle()
        assertEquals(listOf(card(1)), vm.picks.value[CatalogSection.CINEMA])
        assertNull(vm.picks.value[CatalogSection.WEEK])
        vm.loadMorePicks(CatalogSection.CINEMA)
        vm.loadMorePicks(CatalogSection.CINEMA)
        advanceUntilIdle()
        assertEquals(listOf(card(1), card(2)), vm.picks.value[CatalogSection.CINEMA])
        assertEquals(2, fake.calls.count { it.startsWith("catalog") && "section=cinema" in it })
    }

    @Test fun repeatSearchCanFocusAResultFromTheNextPageWithoutRefetchingOtherSites() = runTest(main.dispatcher) {
        onPage = { _, pages ->
            if (pages == null) SearchPage(listOf(card(1)), mapOf("video" to 2, "anime" to 2))
            else {
                assertEquals(mapOf("video" to 2), pages)
                SearchPage(listOf(card(2)))
            }
        }
        val vm = SearchViewModel(SearchRepository(api))
        vm.repeatSearch(RecentSearch(12, "video", 2, "Фильм", "", "тест", ""))
        advanceUntilIdle()
        assertEquals("src:video:2", state(vm).focusKey)
        assertEquals(listOf(card(1), card(2)), state(vm).items)
        assertEquals(mapOf("anime" to 2), state(vm).next)
    }

    @Test fun genreCannotRemainActiveAfterMovingToAnUnrelatedType() = runTest(main.dispatcher) {
        fake.onCatalog = { items(1) }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.update { it.copy(type = "anime", yearFrom = 2020) }
        vm.update { it.copy(genres = "88") }
        vm.update { it.copy(type = "film") }
        advanceUntilIdle()
        assertEquals("", vm.filter.value.genres)
        assertEquals(2020, vm.filter.value.yearFrom)
        assertEquals(1, vm.state.value.activeCount)
    }

    @Test fun failedCollectionPageRetriesInPlaceWithoutLosingEarlierCards() = runTest(main.dispatcher) {
        var down = true
        fake.onCatalog = { params ->
            when {
                params["page"] == "1" -> ItemsResponse(listOf(card(1), card(2)))
                down -> throw IOException()
                else -> ItemsResponse(listOf(card(2), card(3)), isLastPage = true)
            }
        }
        val vm = CatalogViewModel(CatalogRepository(api))
        vm.selectSection(CatalogSection.MONTH)
        advanceUntilIdle()
        vm.lastFocusKey = "src:video:2"
        vm.loadMore()
        advanceUntilIdle()
        assertNotNull(vm.state.value.error)
        assertEquals(listOf(1, 2), vm.state.value.items.map { it.sourceId })
        down = false
        vm.retry()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.endReached)
        assertEquals(listOf(1, 2, 3), vm.state.value.items.map { it.sourceId })
        assertEquals("src:video:2", vm.lastFocusKey)
        assertEquals(2, fake.calls.count { it.startsWith("catalog") })
    }

    @Test fun newLocalSnapshotReplacesExpiredCardsAndRefreshesCollections() = runTest(main.dispatcher) {
        val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        var now = 0L
        fake.onContinue = { items() }
        fake.onHistory = { items() }
        fake.onUpdates = { page -> if (page == 1) items(1, 2) else items() }
        fake.onCatalog = { ItemsResponse(listOf(card(3)), isLastPage = true) }
        val vm = HomeViewModel(WatchRepository(api), ContentRepository(api, changed), CatalogRepository(api) { now })
        advanceUntilIdle()
        vm.loadMoreUpdates()
        advanceUntilIdle()
        now += 1_800_000
        fake.onUpdates = { page -> if (page == 1) items(4, 5) else items(6) }
        fake.onCatalog = { params ->
            if (params["section"] == "week") throw IOException()
            ItemsResponse(listOf(card(8)), isLastPage = true)
        }
        changed.emit(Unit)
        advanceUntilIdle()
        vm.loadMoreUpdates()
        advanceUntilIdle()
        assertEquals(listOf(4, 5, 6), (vm.state.value as HomeUiState.Ready).updates.map { it.id })
        assertEquals(listOf(card(8)), vm.picks.value[CatalogSection.CINEMA])
        assertEquals(listOf(card(3)), vm.picks.value[CatalogSection.WEEK])
    }

    @Test fun repeatedFeedEventsPreserveCurrentLocalPagesAndRemoveDroppedTitles() = runTest(main.dispatcher) {
        val changed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        fake.onContinue = { items() }
        fake.onHistory = { items() }
        fake.onUpdates = { page -> if (page == 1) items(1, 2) else items(3, 4) }
        val vm = HomeViewModel(WatchRepository(api), ContentRepository(api, changed), CatalogRepository(api))
        advanceUntilIdle()
        vm.loadMoreUpdates()
        advanceUntilIdle()
        fake.onUpdates = { page -> if (page == 1) items(5, 1) else items(2, 3) }
        changed.emit(Unit)
        advanceUntilIdle()
        assertEquals(listOf(5, 1, 2, 3), (vm.state.value as HomeUiState.Ready).updates.map { it.id })
    }
}
