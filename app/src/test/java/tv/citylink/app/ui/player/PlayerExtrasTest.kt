package tv.citylink.app.ui.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.AppSettings
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.SkipMode
import tv.citylink.app.data.SkipRepository
import tv.citylink.app.data.WatchRepository
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.data.api.dto.SkipSegmentDto
import tv.citylink.app.data.api.dto.StreamResponse
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule

class SkipMarkStateTest {
    @Test fun pointsNormalized() {
        val m = SkipMarkState()
        m.enter()
        assertEquals(MarkStep.POINT2, m.press(90))
        assertEquals(MarkStep.CHOOSE, m.press(10))
        assertEquals(10, m.p1)
        assertEquals(90, m.p2)
    }

    @Test fun results() {
        val m = SkipMarkState()
        m.enter(); m.press(5); m.press(85)
        val existing = SkipSegmentDto(introStartSec = 1, introEndSec = 2, outroOffsetSec = 60)
        assertEquals(Triple(5, 85, 60), m.result(MarkType.INTRO, 1500, existing))
        assertEquals(Triple(1, 2, 1495), m.result(MarkType.OUTRO, 1500, existing))
        assertEquals(Triple(0, 0, 0), m.result(MarkType.CLEAR, 1500, existing))
        assertEquals(Triple(5, 85, 0), m.result(MarkType.INTRO, 1500, null))
    }

    @Test fun backSteps() {
        val m = SkipMarkState()
        m.enter(); m.press(5); m.press(85)
        assertTrue(m.back()); assertEquals(MarkStep.POINT2, m.step)
        assertTrue(m.back()); assertEquals(MarkStep.POINT1, m.step)
        assertFalse(m.back())
    }
}

private fun ep(id: Int, e: Int, seasonId: Int = 101, s: Int = 1) =
    EpisodeDto(id = id, seasonId = seasonId, seasonNum = s, episodeNum = e)

class PlayerExtrasTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())

    private val seg = SkipSegmentDto(seasonId = 101, introStartSec = 10, introEndSec = 90, outroOffsetSec = 60)
    private val series = ContentDto(
        id = 7, title = "Сериал", contentType = "series",
        seasons = listOf(
            SeasonDto(id = 101, seasonNum = 1, skipSegment = seg, episodes = listOf(ep(1, 1), ep(2, 2))),
            SeasonDto(id = 102, seasonNum = 2, episodes = listOf(ep(3, 1, 102, 2))),
        ),
    )
    private val film = ContentDto(id = 8, contentType = "film", seasons = listOf(SeasonDto(id = 200, episodes = listOf(EpisodeDto(id = 5)))))
    private val api = FakeApi().apply {
        onContent = { if (it == 7) series else film }
        onStream = { StreamResponse(url = "/p/$it", directUrl = "http://s/$it") }
    }
    private val engine = FakeEngine()
    private val settings = MutableStateFlow(AppSettings())
    private var savedMono: Boolean? = null

    private fun TestScope.vm(contentId: Int = 7, episodeId: Int = 1, mono: Boolean = false): PlayerViewModel {
        val vm = PlayerViewModel(
            contentId, episodeId, ContentRepository(api), WatchRepository(api), SkipRepository(api), settings,
            absolute = { "http://srv$it" }, engine = engine,
            loadMono = { mono }, saveMono = { savedMono = it },
        )
        runCurrent()
        return vm
    }

    @Test fun introButtonThenEnterSkips() = runTest(main.dispatcher) {
        val vm = vm()
        engine.positionMs = 30_000
        vm.tick()
        assertEquals("Пропустить заставку", vm.state.value.skipButton)
        vm.onKey(PlayerKey.ENTER, repeat = false)
        assertEquals("seek:90000", engine.log.last())
        assertFalse(vm.state.value.controlsVisible)
    }

    @Test fun autoModeSkipsIntroWithoutButton() = runTest(main.dispatcher) {
        settings.value = AppSettings(skipMode = SkipMode.AUTO)
        val vm = vm()
        engine.positionMs = 30_000
        vm.tick()
        assertEquals("seek:90000", engine.log.last())
        assertNull(vm.state.value.skipButton)
    }

    @Test fun offModeNothing() = runTest(main.dispatcher) {
        settings.value = AppSettings(skipMode = SkipMode.OFF)
        val vm = vm()
        engine.positionMs = 30_000
        vm.tick()
        assertNull(vm.state.value.skipButton)
        assertFalse(engine.log.any { it.startsWith("seek") })
    }

    @Test fun outroAutoTriggersOnce() = runTest(main.dispatcher) {
        settings.value = AppSettings(skipMode = SkipMode.AUTO)
        val vm = vm()
        engine.positionMs = engine.durationMs - 50_000
        vm.tick(); runCurrent()
        assertEquals("http://s/2", engine.loads.last().first)
        vm.tick(); runCurrent()
        assertEquals(2, engine.loads.size)
    }

    @Test fun outroButtonShowsNextEpisode() = runTest(main.dispatcher) {
        val vm = vm()
        engine.positionMs = engine.durationMs - 50_000
        vm.tick()
        assertEquals("Следующая серия", vm.state.value.skipButton)
    }

    @Test fun filmHasNoPanelNoMarkMode() = runTest(main.dispatcher) {
        val vm = vm(contentId = 8, episodeId = 5)
        vm.onKey(PlayerKey.DOWN, repeat = false)
        assertNull(vm.state.value.mark)
        vm.onKey(PlayerKey.BACK, repeat = false)
        vm.onKey(PlayerKey.UP, repeat = false)
        assertNull(vm.state.value.panel)
        assertEquals(listOf(PlayerButton.PLAY_PAUSE, PlayerButton.MONO, PlayerButton.SPEED), vm.state.value.buttons)
    }

    @Test fun markModeSavesIntro() = runTest(main.dispatcher) {
        val vm = vm()
        engine.positionMs = 5_000
        vm.onKey(PlayerKey.DOWN, repeat = false)
        assertNotNull(vm.state.value.mark)
        assertEquals("pause", engine.log.last())
        vm.onKey(PlayerKey.ENTER, repeat = false) // точка 1 = 5
        vm.onKey(PlayerKey.RIGHT, repeat = false) // шаг 1 с
        assertEquals("seek:6000", engine.log.last())
        engine.positionMs = 85_000
        vm.onKey(PlayerKey.ENTER, repeat = false) // точка 2 = 85
        assertEquals(MarkStep.CHOOSE, vm.state.value.mark?.step)
        vm.onKey(PlayerKey.ENTER, repeat = false) // «Заставка»
        runCurrent()
        assertTrue("skip:101:5:85:60" in api.calls)
        assertNull(vm.state.value.mark)
        assertEquals("play", engine.log.last()) // играло до разметки — продолжаем
    }

    @Test fun markModeBackExits() = runTest(main.dispatcher) {
        val vm = vm()
        vm.onKey(PlayerKey.DOWN, repeat = false)
        vm.onKey(PlayerKey.BACK, repeat = false)
        assertNull(vm.state.value.mark)
        assertFalse(vm.state.value.exit)
    }

    @Test fun episodesPanelPlaysSelected() = runTest(main.dispatcher) {
        val vm = vm()
        vm.onKey(PlayerKey.UP, repeat = false)
        val p = vm.state.value.panel!!
        assertEquals(0, p.seasonIndex)
        assertEquals(0, p.episodeIndex)
        vm.onKey(PlayerKey.DOWN, repeat = false)
        vm.onKey(PlayerKey.ENTER, repeat = false); runCurrent()
        assertNull(vm.state.value.panel)
        assertEquals("http://s/2", engine.loads.last().first)

        vm.onKey(PlayerKey.UP, repeat = false)
        vm.onKey(PlayerKey.RIGHT, repeat = false) // сезон 2
        assertEquals(1, vm.state.value.panel!!.seasonIndex)
        vm.onKey(PlayerKey.BACK, repeat = false)
        assertNull(vm.state.value.panel)
    }

    @Test fun monoToggleRebuildsAndPersists() = runTest(main.dispatcher) {
        val vm = vm()
        vm.toggleMono(); runCurrent()
        assertTrue(vm.state.value.mono)
        assertEquals("mono:true", engine.log.last())
        assertEquals(true, savedMono)
    }

    @Test fun monoAppliedBeforeLoad() = runTest(main.dispatcher) {
        val vm = vm(mono = true)
        assertTrue(vm.state.value.mono)
        assertTrue(engine.log.indexOf("mono:true") >= 0)
        assertEquals(1, engine.loads.size)
    }

    @Test fun speedCycles() = runTest(main.dispatcher) {
        val vm = vm()
        vm.cycleSpeed()
        assertEquals(1.25f, vm.state.value.speed)
        assertEquals("speed:1.25", engine.log.last())
        vm.cycleSpeed(); vm.cycleSpeed(); vm.cycleSpeed()
        assertEquals(1f, vm.state.value.speed)
    }
}
