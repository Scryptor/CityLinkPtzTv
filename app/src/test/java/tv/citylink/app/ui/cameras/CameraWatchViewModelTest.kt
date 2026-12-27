package tv.citylink.app.ui.cameras

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.citylink.app.camera.Camera
import tv.citylink.app.camera.CameraRepository
import tv.citylink.app.camera.CameraSource
import tv.citylink.app.data.CameraPreferences
import tv.citylink.app.player.CameraAudio
import tv.citylink.app.player.CameraEvent
import tv.citylink.app.player.CameraPlayback

@OptIn(ExperimentalCoroutinesApi::class)
class CameraWatchViewModelTest {
    @get:Rule val main = tv.citylink.app.testutil.MainDispatcherRule(StandardTestDispatcher())
    @get:Rule val tmp = TemporaryFolder()

    private class Playback : CameraPlayback {
        var audible = false
        var playing = false
        var starts = 0
        val callbacks = mutableListOf<(CameraEvent) -> Unit>()
        override fun load(url: String, onEvent: (CameraEvent) -> Unit) {
            assertFalse("previous player must be stopped before switching", playing)
            starts++
            callbacks += onEvent
            playing = true
        }
        override fun setSound(enabled: Boolean) { audible = enabled }
        override fun stop() { playing = false; audible = false }
        override fun release() = stop()
        fun emit(event: CameraEvent) = callbacks.last()(event)
    }

    private val engine = Playback()
    private val requested = mutableListOf<String>()
    private val repo = CameraRepository {
        object : CameraSource {
            override suspend fun list() = (1..4).map { Camera("$it", "Двор") }
            override suspend fun playlist(id: String): String {
                requested += id
                return "demo-${requested.size}"
            }
        }
    }
    private lateinit var grid: CameraGridViewModel
    private lateinit var vm: CameraWatchViewModel

    private suspend fun TestScope.open(favorites: Boolean = false, sound: Boolean = true) {
        val prefs = CameraPreferences(
            PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("settings.preferences_pb") },
        )
        prefs.setSound(sound)
        prefs.toggleFavorite("1")
        prefs.toggleFavorite("3")
        grid = CameraGridViewModel(repo, prefs)
        grid.load()
        runCurrent()
        grid.showFavorites(favorites)
        vm = CameraWatchViewModel(grid, "1", favorites, engine, SavedStateHandle()) { testScheduler.currentTime }
        vm.start()
        runCurrent()
        assertEquals(listOf("1"), requested)
    }

    private fun live(audio: CameraAudio = CameraAudio.Available) {
        engine.emit(CameraEvent.Playlist(0, 3, 5_000, ended = false))
        engine.emit(CameraEvent.Tracks(audio))
        engine.emit(CameraEvent.Frame)
        engine.emit(CameraEvent.Playlist(1, 3, 5_000, ended = false))
    }

    @Test fun browsingDoesNotStartStreamsAndConfirmStartsSelectedOnly() = runTest(main.dispatcher) {
        open()
        live()
        vm.openStrip()
        vm.moveStrip(1)
        vm.moveStrip(1)
        assertEquals("3", vm.state.value.stripId)
        assertEquals("1", vm.state.value.playingId)
        assertTrue(engine.audible)
        assertEquals(1, engine.starts)
        vm.closeStrip()
        assertEquals("1", vm.state.value.playingId)
        vm.openStrip()
        vm.confirmStrip()
        assertEquals(1, engine.starts)
        vm.openStrip()
        vm.moveStrip(1)
        vm.confirmStrip()
        runCurrent()
        assertEquals(listOf("1", "2"), requested)
        assertFalse(engine.audible)
        assertEquals("2", grid.state.value.focusedId)
        assertNull(vm.state.value.stripId)
    }

    @Test fun muteSurvivesSilentCameraAndDetectsUnsupportedAudio() = runTest(main.dispatcher) {
        open()
        live()
        assertTrue(engine.audible)
        vm.toggleSound()
        assertFalse(engine.audible)
        vm.step(1)
        runCurrent()
        live(CameraAudio.None)
        assertFalse(engine.audible)
        assertEquals(CameraAudio.None, vm.state.value.audio)
        vm.step(1)
        runCurrent()
        live(CameraAudio.Unsupported)
        assertEquals(CameraAudio.Unsupported, vm.state.value.audio)
        vm.step(1)
        runCurrent()
        live()
        assertFalse(engine.audible)
        vm.toggleSound()
        assertTrue(engine.audible)
    }

    @Test fun defaultOffAndBackgroundStopsAudioAndStaleCallbackIgnored() = runTest(main.dispatcher) {
        open(sound = false)
        live()
        assertFalse(engine.audible)
        vm.toggleSound()
        assertTrue(engine.audible)
        val old = engine.callbacks.single()
        vm.stop()
        old(CameraEvent.Tracks(CameraAudio.Available))
        assertFalse(engine.audible)
        assertFalse(engine.playing)
        vm.start()
        runCurrent()
        assertEquals(2, engine.starts)
        vm.step(-1)
        runCurrent()
        live(CameraAudio.None)
        old(CameraEvent.Failure(denied = true))
        assertEquals(CameraPhase.Live, vm.state.value.phase)
        assertEquals("4", vm.state.value.playingId)
        assertEquals("4", grid.state.value.focusedId)
        assertFalse(engine.audible)
    }

    @Test fun staysInsideFavoritesUntilPlayingCameraIsRemoved() = runTest(main.dispatcher) {
        open(favorites = true)
        vm.step(1)
        runCurrent()
        assertEquals("3", vm.state.value.playingId)
        vm.step(1)
        runCurrent()
        assertEquals("1", vm.state.value.playingId)
        vm.toggleFavorite("1")
        runCurrent()
        assertFalse(grid.state.value.favoritesOnly)
        assertEquals("1", vm.state.value.playingId)
        assertEquals("1", grid.state.value.focusedId)
        assertEquals(3, engine.starts)
    }

    @Test fun lossOfNetworkStopsVideoAndDoesNotExposePreviousYard() = runTest(main.dispatcher) {
        open()
        live()
        repo.networkChanged(false)
        runCurrent()
        assertFalse(engine.playing)
        assertFalse(engine.audible)
        assertEquals(CameraPhase.Offline, vm.state.value.phase)
        assertTrue(vm.state.value.grid.all.isEmpty())
        repo.networkChanged(true)
        runCurrent()
        assertEquals(2, engine.starts)
        assertEquals(CameraPhase.Connecting, vm.state.value.phase)
    }

    @Test fun expiredAddressRefreshesOnceThenSkipsUntilManualRetry() = runTest(main.dispatcher) {
        open()
        engine.emit(CameraEvent.Failure())
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(listOf("1", "1"), requested)
        engine.emit(CameraEvent.Failure())
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(2, engine.starts)
        assertEquals(CameraPhase.Unavailable, vm.state.value.phase)
        assertFalse(engine.playing)
        vm.step(1)
        runCurrent()
        vm.step(-1)
        runCurrent()
        assertEquals("4", vm.state.value.playingId)
        vm.openStrip()
        vm.moveStrip(1)
        vm.confirmStrip()
        runCurrent()
        live()
        assertEquals("1", vm.state.value.playingId)
        assertFalse(grid.state.value.offline.contains("1"))
    }

    @Test fun deniedNeverAutoRetries() = runTest(main.dispatcher) {
        open()
        live()
        assertTrue(vm.state.value.keepScreenOn)
        engine.emit(CameraEvent.Failure(denied = true))
        assertFalse(vm.state.value.keepScreenOn)
        advanceTimeBy(90_000)
        assertEquals(1, engine.starts)
        assertFalse(engine.playing)
        assertEquals(CameraPhase.Denied, vm.state.value.phase)
        vm.stop()
        vm.start()
        runCurrent()
        assertEquals(1, engine.starts)
        assertEquals(CameraPhase.Denied, vm.state.value.phase)
        vm.retry()
        runCurrent()
        assertEquals(2, engine.starts)
    }

    @Test fun replacingTheSessionStopsOldSourceBeforeOpeningANewOne() = runTest(main.dispatcher) {
        open()
        live()
        val old = engine.callbacks.single()
        vm.openStrip()
        repo.installationChanged("replacement")
        runCurrent()
        assertEquals(2, engine.starts)
        assertFalse(engine.audible)
        assertNull(vm.state.value.stripId)
        assertTrue(vm.state.value.grid.audioIds.isEmpty())
        old(CameraEvent.Frame)
        old(CameraEvent.Tracks(CameraAudio.Available))
        assertFalse(engine.audible)
        assertEquals(CameraPhase.Connecting, vm.state.value.phase)
    }

    @Test fun endedOrStalledCameraDoesNotLoopAndMarkExpires() = runTest(main.dispatcher) {
        open()
        engine.emit(CameraEvent.Playlist(0, 1, 10_000, ended = true))
        assertFalse(engine.playing)
        advanceTimeBy(800)
        engine.emit(CameraEvent.Playlist(0, 1, 10_000, ended = true))
        runCurrent()
        assertEquals(CameraPhase.Unavailable, vm.state.value.phase)
        assertTrue("1" in grid.state.value.offline)
        advanceTimeBy(60_001)
        assertTrue(grid.state.value.offline.isEmpty())
        assertEquals(2, engine.starts)
    }

    @Test fun noFramesRetriesOnlyOnceAndAllUnavailableStopsSearch() = runTest(main.dispatcher) {
        open()
        advanceTimeBy(26_000)
        runCurrent()
        assertEquals(2, engine.starts)
        assertEquals(CameraPhase.Unavailable, vm.state.value.phase)
        listOf("2", "3", "4").forEach(grid::markOffline)
        runCurrent()
        vm.step(-1)
        vm.step(1)
        assertEquals(2, engine.starts)
        assertEquals("1", vm.state.value.playingId)
    }
}
