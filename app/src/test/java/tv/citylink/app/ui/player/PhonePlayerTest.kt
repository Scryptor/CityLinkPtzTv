package tv.citylink.app.ui.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.*
import tv.citylink.app.testutil.FakeApi
import tv.citylink.app.testutil.MainDispatcherRule

@OptIn(ExperimentalCoroutinesApi::class)
class PhonePlayerTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    private val engine = FakeEngine()
    private val api = FakeApi().apply {
        onContent = { ContentDto(id = 1, contentType = "series", seasons = listOf(
            SeasonDto(id = 10, seasonNum = 1, episodes = (1..2).map {
                EpisodeDto(id = it, seasonId = 10, seasonNum = 1, episodeNum = it)
            })
        )) }
        onStream = { StreamResponse(url = "stream-$it") }
    }

    private fun TestScope.start() = PlayerViewModel(
        1, 1, ContentRepository(api), WatchRepository(api), SkipRepository(api),
        MutableStateFlow(AppSettings()), { it }, engine,
    ).also { runCurrent() }

    @Test fun doubleTapSeeksTenSecondsWithoutRunningOffTheEdges() = runTest(main.dispatcher) {
        val vm = start()
        engine.positionMs = 5200
        vm.phoneSkip(forward = false)
        assertEquals(0L, engine.positionMs)
        vm.phoneSkip(forward = true)
        assertEquals(10_000L, engine.positionMs)
        engine.positionMs = engine.durationMs - 2000
        vm.phoneSkip(forward = true)
        assertEquals(engine.durationMs - 1000L, engine.positionMs)
        engine.durationMs = 0
        engine.log.clear()
        vm.phoneSkip(forward = false)
        assertTrue(engine.log.isEmpty())
    }

    @Test fun lateStreamCannotStartInBackground() = runTest(main.dispatcher) {
        val ready = CompletableDeferred<Unit>()
        api.onStream = { ready.await(); StreamResponse(url = "late") }
        val vm = start()
        vm.phoneVisibility(false)
        ready.complete(Unit)
        runCurrent()
        assertTrue(engine.loads.isEmpty())
        assertFalse(engine.isPlaying)
        vm.phoneVisibility(true)
        runCurrent()
        assertEquals("late", engine.loads.single().first)
        vm.phoneVisibility(false)
        vm.phoneVisibility(true)
        assertFalse(engine.isPlaying)
        assertTrue(vm.state.value.controlsVisible)
    }

    @Test fun countdownWaitsUntilPhoneReturns() = runTest(main.dispatcher) {
        val vm = start()
        engine.listener.onEnded()
        runCurrent()
        assertEquals(5, vm.state.value.countdown)
        vm.phoneVisibility(false)
        advanceTimeBy(12_000)
        runCurrent()
        assertEquals(1, engine.loads.size)
        assertFalse(engine.isPlaying)
        vm.phoneVisibility(true)
        advanceTimeBy(5200)
        runCurrent()
        assertEquals("stream-2", engine.loads.last().first)
    }
}
