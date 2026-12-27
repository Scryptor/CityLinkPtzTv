package tv.citylink.app.ui.cameras

import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.camera.Camera
import tv.citylink.app.camera.CameraRepository
import tv.citylink.app.camera.CameraSource
import tv.citylink.app.data.CameraPreferences
import tv.citylink.app.ui.theme.CityLinkTheme
import java.io.File

@OptIn(ExperimentalTestApi::class)
class CameraFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val job = SupervisorJob()
    private lateinit var file: File

    @Before fun initFile() {
        file = File(ui.activity.cacheDir, "cameras-${System.nanoTime()}.preferences_pb")
    }

    private val prefs by lazy {
        CameraPreferences(PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file })
    }
    private val repo = CameraRepository {
        object : CameraSource {
            override suspend fun list() = (1..17).map { Camera("$it", "Двор $it") }
            override suspend fun playlist(id: String): String = error("Сетка не должна запрашивать поток")
        }
    }

    @After fun close() {
        runBlocking { job.cancelAndJoin() }
        file.delete()
    }

    private fun press(key: Key) {
        ui.onRoot().performKeyInput { pressKey(key) }
        ui.waitForIdle()
    }

    @Test fun remoteControlSelectsFavoriteOnceAndNavigatesLastPage() {
        lateinit var grid: CameraGridViewModel
        var opened: String? = null
        ui.setContent {
            grid = viewModel { CameraGridViewModel(repo, prefs) }
            CityLinkTheme { CameraScreen(grid) { id, _ -> opened = id } }
        }
        ui.waitUntil(5_000) { ui.waitForIdle(); grid.state.value.all.size == 17 }
        ui.onNodeWithText("Двор 1").assertIsSelected()
        press(Key.DirectionRight)
        ui.onNodeWithText("Двор 2").assertIsSelected()
        ui.onRoot().performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(900)
            keyUp(Key.DirectionCenter)
        }
        ui.waitUntil(5_000) { ui.waitForIdle(); grid.state.value.favorites.map { it.id } == listOf("2") }
        assertNull(opened)
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertTrue(grid.state.value.favoritesOnly)
        ui.onNodeWithText("Двор 2").assertIsSelected()
        press(Key.DirectionUp)
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        repeat(2) { press(Key.ChannelUp) }
        ui.onNodeWithText("3 из 3").assertIsDisplayed()
        ui.onNodeWithText("Двор 17").assertIsSelected()
        press(Key.DirectionCenter)
        assertEquals("17", opened)
    }
}
