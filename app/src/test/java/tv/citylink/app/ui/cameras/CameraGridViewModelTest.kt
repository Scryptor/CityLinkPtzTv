package tv.citylink.app.ui.cameras

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tv.citylink.app.camera.Camera
import tv.citylink.app.camera.CameraListState
import tv.citylink.app.camera.CameraRepository
import tv.citylink.app.camera.CameraSource
import tv.citylink.app.data.CameraPreferences
import tv.citylink.app.testutil.MainDispatcherRule

@OptIn(ExperimentalCoroutinesApi::class)
class CameraGridViewModelTest {
    @get:Rule val main = MainDispatcherRule(StandardTestDispatcher())
    @get:Rule val tmp = TemporaryFolder()

    private var cameras = (1..7).map { Camera("$it", "Двор") }
    private var plays = 0
    private val repo = CameraRepository {
        object : CameraSource {
            override suspend fun list() = cameras
            override suspend fun playlist(id: String): String? { plays++; return null }
        }
    }

    private fun TestScope.prefs() = CameraPreferences(
        PreferenceDataStoreFactory.create(scope = backgroundScope) { tmp.root.resolve("settings.preferences_pb") },
    )

    @Test fun refreshKeepsSelectionAndPicksNearestRemainingCamera() = runTest(main.dispatcher) {
        val prefs = prefs()
        prefs.setLast("6")
        val vm = CameraGridViewModel(repo, prefs)
        vm.load()
        runCurrent()
        assertEquals("6", vm.state.value.focusedId)
        vm.select("3")
        cameras = cameras.reversed()
        vm.load(force = true)
        runCurrent()
        assertEquals("3", vm.state.value.focusedId)
        assertEquals(4, vm.state.value.index)
        cameras = cameras.take(3)
        vm.load(force = true)
        runCurrent()
        assertEquals("5", vm.state.value.focusedId)
        assertEquals(0, plays)
    }

    @Test fun favoritesKeepSourceNumbersAndEmptyFilterCanReturnToAll() = runTest(main.dispatcher) {
        val prefs = prefs()
        listOf("7", "99", "2").forEach { prefs.toggleFavorite(it) }
        val vm = CameraGridViewModel(repo, prefs)
        vm.load()
        runCurrent()
        vm.showFavorites(true)
        assertEquals(listOf(2, 7), vm.state.value.visible.map { it.number })
        vm.select("7")
        vm.toggleFavorite("7")
        runCurrent()
        assertEquals("2", vm.state.value.focusedId)
        vm.toggleFavorite("2")
        runCurrent()
        assertTrue(vm.state.value.visible.isEmpty())
        assertTrue(vm.state.value.favoritesOnly)
        vm.showFavorites(false)
        assertEquals(7, vm.state.value.visible.size)
        assertEquals(0, plays)
    }

    @Test fun backRestoresPlayingTileAndNetworkChangeClearsCovers() = runTest(main.dispatcher) {
        val prefs = prefs()
        val vm = CameraGridViewModel(repo, prefs)
        vm.load()
        runCurrent()
        vm.watched("7")
        runCurrent()
        assertEquals("7", vm.state.value.focusedId)
        val again = CameraGridViewModel(repo, prefs)
        again.load()
        runCurrent()
        assertEquals("7", again.state.value.focusedId)
        repo.networkChanged(false)
        runCurrent()
        assertEquals(CameraListState.Offline, vm.state.value.list)
        assertTrue(vm.state.value.all.isEmpty())
    }
}
