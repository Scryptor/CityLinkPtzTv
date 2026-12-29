package tv.citylink.app.ui.search

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.citylink.app.data.SearchHistory
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule

class RecentSearchesTest {
    @get:Rule val main = MainDispatcherRule()
    @get:Rule val tmp = TemporaryFolder()

    private val item = ContentDto(id = 7, sourceSite = "serial", sourceId = 1001, title = "Маршрут")
    private val episode = WatchProgressDto(episodeId = 401, seasonNum = 4, episodeNum = 1, positionSec = 3)
    private val api = FakeApi()

    @Test fun liveProgressIsReadOnReturnAndNotCopiedToTheHistory() = runTest(main.dispatcher) {
        val history = SearchHistory(PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("test.preferences_pb") })
        history.record(item, "мар", "")
        val vm = RecentSearchesViewModel(history, WatchRepository(api))
        assertNull(vm.rows.first().single().resume)
        api.onContinue = { ItemsResponse(items = listOf(item.copy(watchProgress = episode))) }
        assertEquals(401, vm.rows.first().single().resume?.episodeId)
        api.onContinue = { ItemsResponse(items = emptyList()) }
        val row = vm.rows.first().single()
        assertNull(row.resume)
        assertEquals("Маршрут", row.entry.title)
    }

    @Test fun explicitNextEpisodeAtZeroIsPlayableButCompletedOrMissingEpisodeOpensCard() = runTest(main.dispatcher) {
        val history = SearchHistory(PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("test.preferences_pb") })
        history.record(item, "мар", "")
        val vm = RecentSearchesViewModel(history, WatchRepository(api))
        suspend fun resumeFor(progress: WatchProgressDto): Int? {
            api.onContinue = { ItemsResponse(items = listOf(item.copy(watchProgress = progress))) }
            return vm.rows.first().single().resume?.episodeId
        }
        assertEquals(401, resumeFor(episode.copy(positionSec = 0)))
        assertNull(resumeFor(episode.copy(completed = true)))
        assertNull(resumeFor(episode.copy(episodeId = 0)))
        assertNull(resumeFor(episode.copy(positionSec = 990, durationSec = 1000)))
    }

    @Test fun movieFromUnfilteredSearchResumesInLastMinutesUntilMarkedComplete() = runTest(main.dispatcher) {
        val history = SearchHistory(PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("test.preferences_pb") })
        val movie = item.copy(sourceSite = "video", contentType = "film")
        history.record(movie, "мар", "")
        val vm = RecentSearchesViewModel(history, WatchRepository(api))
        val saved = WatchProgressDto(episodeId = 10, positionSec = 7150, durationSec = 7200)
        api.onContinue = { ItemsResponse(items = listOf(movie.copy(watchProgress = saved))) }
        assertEquals(saved, vm.rows.first().single().resume)
        api.onContinue = { ItemsResponse(items = listOf(movie.copy(watchProgress = saved.copy(completed = true)))) }
        assertNull(vm.rows.first().single().resume)
        api.onContinue = { ItemsResponse(items = listOf(movie.copy(watchProgress = saved.copy(positionSec = 7200)))) }
        assertNull(vm.rows.first().single().resume)
    }

    @Test fun directResumeMovesTheEntryUpAndDeletionDoesNotResurrectIt() = runTest(main.dispatcher) {
        val history = SearchHistory(PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("test.preferences_pb") })
        history.record(item, "мар", "series")
        history.record(item.copy(id = 8, sourceId = 1002, title = "Марс"), "мар", "")
        val vm = RecentSearchesViewModel(history, WatchRepository(api))
        val older = vm.rows.first().last().entry
        history.promote(older)
        assertEquals(listOf(7, 8), vm.rows.first().map { it.entry.contentId })
        history.remove(older)
        history.promote(older)
        assertEquals(listOf(8), vm.rows.first().map { it.entry.contentId })
    }
}
