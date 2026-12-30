package tv.citylink.app.ui.detail

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.LibraryRepository
import tv.citylink.app.data.SettingsStore
import tv.citylink.app.data.SkipRepository
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.ApiJson
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.data.api.dto.StatusResponse
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.data.api.fixture
import tv.citylink.app.testutil.TestListPlayback
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule
import tv.citylink.app.ui.nav.Detail
import java.util.concurrent.ConcurrentHashMap

private fun ep(id: Int, s: Int, e: Int, pos: Int = 0, dur: Int = 0, watched: Boolean = false) =
    EpisodeDto(id = id, seasonId = 100 + s, seasonNum = s, episodeNum = e, positionSec = pos, durationSec = dur, watched = watched)

private fun series(vararg seasons: List<EpisodeDto>, wp: WatchProgressDto? = null, status: String = "", rating: Int? = null) = ContentDto(
    id = 7, title = "Сериал", contentType = "series", watchProgress = wp, libraryStatus = status, libraryRating = rating,
    seasons = seasons.mapIndexed { i, eps -> SeasonDto(id = 101 + i, seasonNum = i + 1, episodes = eps) },
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DetailViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    @get:Rule val tmp = TemporaryFolder()

    private val api = FakeApi()
    private val pending = ConcurrentHashMap<String, ContentDto>()
    private lateinit var watch: WatchRepository
    private lateinit var settings: SettingsStore

    private fun vm(route: Detail = Detail(id = 7), lists: TestListPlayback? = null): DetailViewModel {
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(main.dispatcher + SupervisorJob())) {
            tmp.newFile("s.preferences_pb").also { it.delete() }
        }
        watch = WatchRepository(api)
        settings = SettingsStore(store, CoroutineScope(main.dispatcher + SupervisorJob()))
        return DetailViewModel(
            route, ContentRepository(api), LibraryRepository(api), watch, SkipRepository(api),
            settings, pending, lists,
        )
    }

    @Test fun changingSeasonAlsoChangesPlayTargetWithoutDiscardingSavedBonus() = runTest(main.dispatcher) {
        val saved = WatchProgressDto(episodeId = 33, positionSec = 78, durationSec = 900)
        val bonus = SeasonDto(id = 100, title = "За кадром", episodes = listOf(ep(31, 0, 0), ep(33, 0, 0)))
        val regular = SeasonDto(id = 101, seasonNum = 1, episodes = listOf(ep(34, 1, 0), ep(35, 1, 1)))
        api.onContent = { series(wp = saved).copy(seasons = listOf(bonus, regular)) }
        val vm = vm()
        advanceUntilIdle()
        assertEquals(listOf(1, 0), vm.state.value.content?.seasons?.map { it.seasonNum })
        assertEquals(1, vm.state.value.seasonIndex)
        assertEquals(33, vm.state.value.playTarget?.id)
        vm.selectSeason(0)
        assertEquals("Смотреть S1E0", vm.state.value.playLabel)
        assertEquals(34, vm.state.value.playTarget?.id)
        assertNull(vm.state.value.playProgress)
        vm.selectSeason(1)
        assertEquals(33, vm.state.value.playTarget?.id)
        assertTrue(vm.state.value.playLabel.contains("1:18"))
        assertEquals(78, vm.state.value.playProgress?.positionSec)
        assertFalse(vm.state.value.playLabel.contains("S0E0"))
    }

    @Test fun returningFromLastBonusRestoresInProgressEpisodeOfMainStory() = runTest(main.dispatcher) {
        val saved = WatchProgressDto(episodeId = 2, seasonNum = 1, episodeNum = 2, positionSec = 330, durationSec = 1200)
        val regular = SeasonDto(id = 101, seasonNum = 1, episodes = listOf(ep(1, 1, 1), ep(2, 1, 2, 330, 1200)))
        val extras = SeasonDto(id = 100, title = "За кадром", episodes = listOf(ep(9, 0, 0)))
        api.onContent = { series(wp = saved).copy(seasons = listOf(regular, extras)) }
        val vm = vm()
        advanceUntilIdle()
        watch.saveProgress(7, 9, 110, 800)
        advanceUntilIdle()
        assertEquals(9, vm.state.value.playTarget?.id)
        vm.selectSeason(0)
        assertEquals("Продолжить S1E2 (5:30)", vm.state.value.playLabel)
        vm.selectSeason(1)
        watch.saveProgress(7, 9, 799, 800)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.playTarget?.id)
        assertEquals(330, vm.state.value.content?.watchProgress?.positionSec)
    }

    @Test fun finishingABonusRestoresTheMostRecentOfSeveralStartedSeasons() = runTest(main.dispatcher) {
        val earlier = WatchProgressDto(episodeId = 1, seasonNum = 1, episodeNum = 1, positionSec = 11, durationSec = 1200)
        val latest = WatchProgressDto(episodeId = 2, seasonNum = 2, episodeNum = 1, positionSec = 44, durationSec = 1200)
        val bonus = WatchProgressDto(episodeId = 9, positionSec = 37, durationSec = 800)
        val card = series(wp = bonus).copy(seasons = listOf(
            SeasonDto(id = 101, seasonNum = 1, episodes = listOf(ep(1, 1, 1, 11, 1200)), latestProgress = earlier),
            SeasonDto(id = 102, seasonNum = 2, episodes = listOf(ep(2, 2, 1, 44, 1200)), latestProgress = latest),
            SeasonDto(id = 100, title = "За кадром", episodes = listOf(ep(9, 0, 0, 37, 800))),
        ))
        api.onContent = { card }
        api.onContinue = { ItemsResponse(items = listOf(card.copy(watchProgress = latest))) }
        val vm = vm()
        advanceUntilIdle()
        watch.saveProgress(7, 9, 799, 800)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.playTarget?.id)
        assertEquals("Продолжить S2E1 (0:44)", vm.state.value.playLabel)
    }

    @Test fun watchListSelectsSeasonTwoInsteadOfLatestProgressInSeasonOne() = runTest(main.dispatcher) {
        val c = series(listOf(ep(1,1,1)),listOf(ep(2,2,1,pos=150,dur=1200), ep(3,2,2)),
            wp=WatchProgressDto(episodeId=1,positionSec=55)).copy(sourceSite="serial",sourceId=35212)
        val lists = TestListPlayback(c, 2)
        val vm = vm(Detail(listEntryId=42),lists)
        advanceUntilIdle()
        assertEquals(2,vm.state.value.playTarget?.id)
        assertEquals("Продолжить S2E1 (2:30)", vm.state.value.playLabel)
        assertEquals(listOf(2),vm.state.value.content?.seasons?.map { it.seasonNum })
        assertEquals(87,vm.state.value.step?.next?.id)
        assertNull(lists.started)
        assertTrue(settings.searchHistory.entries.first().isEmpty())
    }

    @Test fun missingListedSeasonNeverFallsBackToFirst() = runTest(main.dispatcher) {
        val c = series(listOf(ep(1,1,1))).copy(sourceSite="serial",sourceId=35212)
        val vm = vm(Detail(listEntryId=42,playListItem=true),TestListPlayback(c,2))
        advanceUntilIdle()
        assertNull(vm.state.value.playTarget)
        assertTrue(!vm.state.value.error.isNullOrBlank())
    }

    @Test fun remembersSearchOnlyAfterSuccessfulResolveEvenWithoutPlayback() = runTest(main.dispatcher) {
        val vm = vm(Detail(sourceSite = "serial", sourceId = 1001, searchQuery = "мар", searchType = "series"))
        advanceUntilIdle()
        assertTrue(settings.searchHistory.entries.first().isEmpty())
        api.onResolve = { it.copy(id = 7, title = "Маршрут") }
        vm.retry()
        advanceUntilIdle()
        val remembered = settings.searchHistory.entries.first().single()
        assertEquals("Маршрут", remembered.title)
        assertEquals("мар", remembered.query)
        assertEquals("series", remembered.type)
        assertEquals(7, remembered.contentId)
    }

    @Test fun catalogResolveDoesNotCreateSearches() = runTest(main.dispatcher) {
        api.onResolve = { it.copy(id = 7, title = "Маршрут") }
        vm(Detail(sourceSite = "serial", sourceId = 1001))
        advanceUntilIdle()
        assertTrue(settings.searchHistory.entries.first().isEmpty())
    }

    @Test fun resolvesBySourceWhenIdZero() = runTest(main.dispatcher) {
        val card = ContentDto(sourceSite = "serial", sourceId = 555, title = "Из каталога")
        pending["serial:555"] = card
        var sent: ContentDto? = null
        api.onResolve = { sent = it; series(listOf(ep(1, 1, 1))) }
        val vm = vm(Detail(sourceSite = "serial", sourceId = 555))
        advanceUntilIdle()
        assertEquals("Из каталога", sent?.title)
        assertEquals(7, vm.state.value.content?.id)
        assertFalse(vm.state.value.loading)
    }

    @Test fun errorStateOnFailure() = runTest(main.dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        assertEquals("Сервер недоступен", vm.state.value.error)
        api.onContent = { series(listOf(ep(1, 1, 1))) }
        vm.retry()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
    }

    @Test fun playLabelContinueSeries() = runTest(main.dispatcher) {
        api.onContent = { series(listOf(ep(1, 1, 4, watched = true), ep(2, 1, 5, pos = 754, dur = 1500)), wp = WatchProgressDto(episodeId = 2, positionSec = 754)) }
        val vm = vm()
        advanceUntilIdle()
        assertEquals("Продолжить S1E5 (12:34)", vm.state.value.playLabel)
        assertEquals(2, vm.state.value.playTarget?.id)
    }

    @Test fun playLabelFilm() = runTest(main.dispatcher) {
        api.onContent = { ApiJson.decodeFromString<ContentDto>(fixture("detail_film.json")) }
        val vm = vm()
        advanceUntilIdle()
        assertEquals("Смотреть", vm.state.value.playLabel)
    }

    @Test fun filmResumeNearEndAndCompletionAcrossVersions() = runTest(main.dispatcher) {
        val saved = WatchProgressDto(episodeId = 1, positionSec = 7100, durationSec = 7200)
        val season = SeasonDto(
            episodes = listOf(ep(1, 0, 1, pos = 7100, dur = 7200), ep(2, 0, 2)),
            latestProgress = saved,
        )
        api.onContent = {
            ContentDto(id = 7, contentType = "film", seasons = listOf(season), watchProgress = saved)
        }
        api.onSaveProgress = { StatusResponse("ok", libraryStatus = if (it.filmCompleted == true) "completed" else "watching") }
        val vm = vm()
        advanceUntilIdle()
        assertEquals("Продолжить (1:58:20)", vm.state.value.playLabel)
        watch.saveProgress(7, 2, 7080, 7200, filmCompleted = false)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.playTarget?.id)
        assertEquals("Продолжить (1:58:00)", vm.state.value.playLabel)
        assertFalse(vm.state.value.playTarget!!.watched)
        watch.saveProgress(7, 2, 6600, 7200, filmCompleted = true)
        advanceUntilIdle()
        val film = vm.state.value.content!!
        assertEquals("Смотреть", vm.state.value.playLabel)
        assertEquals("completed", film.libraryStatus)
        assertNull(film.watchProgress)
        assertNull(film.seasons.single().latestProgress)
        val versions = film.seasons.single().episodes
        assertTrue(versions.all { it.positionSec == 0 && it.durationSec == 0 })
        assertEquals(listOf(2), versions.filter { it.watched }.map { it.id })
        assertEquals(1, api.calls.count { it == "content:7" })
    }

    @Test fun filmConfirmationShowsManualWatchingStatusFromLibrary() = runTest(main.dispatcher) {
        api.onContent = { series(listOf(ep(1, 0, 1)), status = "watching", rating = 8).copy(contentType = "film") }
        api.onSaveProgress = { StatusResponse("ok", libraryStatus = "watching") }
        val vm = vm()
        advanceUntilIdle()
        watch.saveProgress(7, 1, 6600, 7200, filmCompleted = true)
        advanceUntilIdle()
        assertEquals("watching", vm.state.value.content!!.libraryStatus)
        assertEquals(8, vm.state.value.content!!.libraryRating)
        assertNull(vm.state.value.content!!.watchProgress)
        assertTrue(vm.state.value.playTarget!!.watched)
    }

    @Test fun progressEventUpdatesEpisodeLocally() = runTest(main.dispatcher) {
        api.onContent = { series(listOf(ep(1, 1, 1), ep(2, 1, 2)), listOf(ep(3, 2, 1))) }
        val vm = vm()
        advanceUntilIdle()
        watch.saveProgress(7, 2, 600, 1500)
        advanceUntilIdle()
        val s = vm.state.value
        assertEquals(600, s.content!!.seasons[0].episodes[1].positionSec)
        assertEquals("Продолжить S1E2 (10:00)", s.playLabel)
        assertEquals("watching", s.content.libraryStatus)

        // досмотр последней серии сезона → следующая (S2E1), сезон переключается
        watch.saveProgress(7, 2, 1450, 1500)
        advanceUntilIdle()
        val s2 = vm.state.value
        assertTrue(s2.content!!.seasons[0].episodes[1].watched)
        assertEquals(3, s2.playTarget?.id)
        assertEquals("Смотреть S2E1", s2.playLabel)
        assertEquals(1, s2.seasonIndex)
    }

    @Test fun progressEventOtherContentIgnored() = runTest(main.dispatcher) {
        api.onContent = { series(listOf(ep(1, 1, 1))) }
        val vm = vm()
        advanceUntilIdle()
        watch.saveProgress(8, 1, 600, 1500)
        advanceUntilIdle()
        assertEquals(0, vm.state.value.content!!.seasons[0].episodes[0].positionSec)
    }

    @Test fun clearingListSeasonDoesNotClearTheWholeSeries() = runTest(main.dispatcher) {
        val c = series(listOf(ep(1, 1, 1, pos=120, dur=900)), listOf(ep(2, 2, 1, pos=180, dur=900)))
            .copy(sourceSite = "serial", sourceId = 35212)
        val lists = TestListPlayback(c, 1)
        val vm = vm(Detail(listEntryId=42), lists)
        advanceUntilIdle()
        assertEquals(120, vm.state.value.content!!.watchProgress!!.positionSec)
        vm.resetProgress()
        advanceUntilIdle()
        assertFalse("dismiss:7" in api.calls)
        assertEquals(7 to 1, lists.reset)
        assertNull(vm.state.value.content!!.watchProgress)
        assertEquals(0, vm.state.value.playTarget?.positionSec)
    }

    @Test fun resetProgressClearsPositions() = runTest(main.dispatcher) {
        api.onContent = { series(listOf(ep(1, 1, 1, pos = 100, dur = 1500), ep(2, 1, 2)), wp = WatchProgressDto(episodeId = 1, positionSec = 100)) }
        val vm = vm()
        advanceUntilIdle()
        vm.resetProgress()
        advanceUntilIdle()
        assertTrue("dismiss:7" in api.calls)
        assertNull(vm.state.value.content!!.watchProgress)
        assertEquals(0, vm.state.value.content!!.seasons[0].episodes[0].positionSec)
        assertEquals("Смотреть S1E1", vm.state.value.playLabel)
    }

    @Test fun setStatusNullRemoves() = runTest(main.dispatcher) {
        api.onContent = { series(listOf(ep(1, 1, 1)), status = "planned", rating = 8) }
        val vm = vm()
        advanceUntilIdle()
        vm.setStatus(null)
        advanceUntilIdle()
        assertTrue("remove:7" in api.calls)
        assertEquals("", vm.state.value.content!!.libraryStatus)
        assertNull(vm.state.value.content!!.libraryRating)
        vm.setStatus("completed")
        advanceUntilIdle()
        assertTrue("upsert:7:completed:null" in api.calls)
        assertEquals("completed", vm.state.value.content!!.libraryStatus)
    }

    @Test fun ratingTogglesAndDefaultsStatus() = runTest(main.dispatcher) {
        api.onContent = { series(listOf(ep(1, 1, 1))) }
        val vm = vm()
        advanceUntilIdle()
        vm.setRating(8)
        advanceUntilIdle()
        assertEquals(8, vm.state.value.content!!.libraryRating)
        assertEquals("watching", vm.state.value.content!!.libraryStatus)
        vm.setRating(8) // повторно та же — снять
        advanceUntilIdle()
        assertTrue("upsert:7:null:0" in api.calls)
        assertNull(vm.state.value.content!!.libraryRating)
    }

    @Test fun saveSkipUpdatesSeason() = runTest(main.dispatcher) {
        api.onContent = { series(listOf(ep(1, 1, 1))) }
        val vm = vm()
        advanceUntilIdle()
        vm.saveSkip(101, 5, 85, 90)
        advanceUntilIdle()
        assertEquals(85, vm.state.value.content!!.seasons[0].skipSegment?.introEndSec)
        vm.saveSkip(101, 0, 0, 0)
        advanceUntilIdle()
        assertNull(vm.state.value.content!!.seasons[0].skipSegment)
    }

    @Test fun monoPersistsPerTitle() = runTest(main.dispatcher) {
        api.onContent = { series(listOf(ep(1, 1, 1))) }
        val vm = vm()
        advanceUntilIdle()
        assertFalse(vm.state.value.mono)
        vm.toggleMono()
        advanceUntilIdle()
        assertTrue(vm.state.value.mono)
    }
}

class DetailUiStateTest {
    @Test fun singleSeasonHasNoTabs() {
        assertFalse(DetailUiState(content = series(listOf(ep(1, 1, 1), ep(2, 1, 2)))).showSeasonTabs)
        assertTrue(DetailUiState(content = series(listOf(ep(1, 1, 1)), listOf(ep(2, 2, 1)))).showSeasonTabs)
    }

    private val a = ep(32, 0, 0).copy(quality = "720p")
    private val b = ep(17, 0, 0).copy(quality = "1080p")
    private val film = ContentDto(contentType = "film", filesCount = 12,
        seasons = listOf(SeasonDto(episodes = listOf(a, b))))

    @Test fun actualFilesInDisplayOrderReplaceFilmTiles() {
        val s = DetailUiState(content = film, playTarget = a)
        assertEquals(listOf(32, 17), s.filmVersions.map { it.id })
        assertTrue(s.askForVersion)
        assertFalse(s.canChangeVersion)
        assertFalse(s.showEpisodes)
        val single = s.copy(content = film.copy(seasons = listOf(SeasonDto(episodes = listOf(a)))))
        assertFalse(single.askForVersion || single.canChangeVersion || single.showEpisodes)
        val empty = DetailUiState(content = film.copy(seasons = emptyList()))
        assertFalse(empty.askForVersion || empty.canChangeVersion || empty.showEpisodes)
    }

    @Test fun onlyResumableProgressOfFilmSkipsPicker() {
        val stored = WatchProgressDto(episodeId = b.id, positionSec = 480, durationSec = 7200)
        val s = DetailUiState(content = film.copy(watchProgress = stored), playTarget = b)
        assertFalse(s.askForVersion)
        assertTrue(s.canChangeVersion)
        assertTrue(s.copy(playTarget = a).canChangeVersion)
        assertTrue(s.copy(content = film.copy(watchProgress = stored.copy(positionSec = 0))).askForVersion)
        assertTrue(s.copy(content = film.copy(watchProgress = stored.copy(positionSec = 7200))).askForVersion)
        assertTrue(s.copy(content = film, playTarget = b.copy(positionSec = 123, durationSec = 7200)).canChangeVersion)
    }

    @Test fun versionsAcrossFoldersKeepDistinctFilesAndSeriesKeepEpisodes() {
        val multi = film.copy(seasons = listOf(SeasonDto(episodes = listOf(a)), SeasonDto(episodes = listOf(b, a))))
        val s = DetailUiState(content = multi, playTarget = a)
        assertEquals(listOf(a, b), s.filmVersions)
        val serial = s.copy(content = series(listOf(a, b)))
        assertTrue(serial.showEpisodes)
        assertFalse(serial.askForVersion || serial.canChangeVersion)
        assertTrue(serial.filmVersions.isEmpty())
    }

    @Test fun formatTime() {
        assertEquals("12:34", formatTime(754))
        assertEquals("1:02:03", formatTime(3723))
        assertEquals("0:05", formatTime(5))
    }
}
