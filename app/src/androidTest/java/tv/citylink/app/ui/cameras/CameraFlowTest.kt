package tv.citylink.app.ui.cameras

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.camera.Camera
import tv.citylink.app.camera.CameraRepository
import tv.citylink.app.camera.CameraSource
import tv.citylink.app.data.CameraPreferences
import tv.citylink.app.data.ContentRepository
import tv.citylink.app.data.NetworkModule
import tv.citylink.app.data.SettingsStore
import tv.citylink.app.player.CameraAudio
import tv.citylink.app.player.CameraEvent
import tv.citylink.app.player.CameraPlayback
import tv.citylink.app.ui.theme.CityLinkTheme
import tv.citylink.app.ui.settings.CameraSettings
import tv.citylink.app.ui.settings.SettingsViewModel
import java.io.File

@OptIn(ExperimentalTestApi::class)
class CameraFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val job = SupervisorJob()
    private lateinit var file: File

    @Before fun initFile() {
        file = File(ui.activity.cacheDir, "cameras-${System.nanoTime()}.preferences_pb")
    }

    private val scope = CoroutineScope(Dispatchers.IO + job)
    private val store by lazy { PreferenceDataStoreFactory.create(scope = scope) { file } }
    private val prefs by lazy { CameraPreferences(store) }
    private val streams = mutableListOf<String>()
    private val repo = CameraRepository {
        object : CameraSource {
            override suspend fun list() = (1..17).map { Camera("$it", "Двор $it") }
            override suspend fun playlist(id: String): String = id.also { streams += it }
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

    @Test fun settingsCancelIsDefaultAndRegenerationKeepsSoundAndFavorites() {
        val settings = SettingsStore(store, scope)
        val before = runBlocking {
            prefs.getOrCreateId()
            prefs.toggleFavorite("2")
            prefs.options.first()
        }
        val content = ContentRepository(NetworkModule.api("https://example.invalid/", OkHttpClient()))
        ui.setContent {
            val settingsVm = viewModel { SettingsViewModel(settings, content) {} }
            CityLinkTheme { CameraSettings(settingsVm) {} }
        }
        ui.onNodeWithText("Вкл").assertIsFocused()
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        ui.onNodeWithText("Отмена").assertIsFocused()
        ui.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionCenter) }
        ui.onNodeWithText("Создать новый").assertIsFocused()
        val canceled = runBlocking { prefs.options.first() }
        assertEquals(before.copy(sound = false), canceled)
        press(Key.DirectionCenter)
        ui.onNode(isDialog()).performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionCenter)
        }
        ui.waitUntil(5_000) {
            ui.waitForIdle()
            runBlocking { prefs.options.first().installationId != before.installationId }
        }
        val after = runBlocking { prefs.options.first() }
        assertEquals(canceled.copy(installationId = after.installationId), after)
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
        assertTrue(streams.isEmpty())
    }

    @Test fun compactGridGivesLongNamesTwoLines() {
        val name = "Парковка со стороны входа в подъезд"
        ui.setContent {
            CityLinkTheme {
                CameraCard(CameraTile(Camera("1", name), 1, false), false, {}, {},
                    Modifier.width(208.dp).height(160.dp), compact = true)
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(name, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(2, layouts.single().lineCount)
    }

    @Test fun fullScreenAndStripKeepOnePlayingCameraAndRestoreGridFocus() {
        val engine = object : CameraPlayback {
            var soundOn = false
            override fun setSound(enabled: Boolean) { soundOn = enabled }
            override fun stop() { soundOn = false }
            override fun release() = stop()
            override fun load(url: String, onEvent: (CameraEvent) -> Unit) {
                onEvent(CameraEvent.Playlist(0, 3, 10_000, false))
                onEvent(CameraEvent.Tracks(if (url == "1") CameraAudio.Available else CameraAudio.None))
                onEvent(CameraEvent.Frame)
                onEvent(CameraEvent.Playlist(1, 3, 10_000, false))
            }
        }
        val activity = ui.activity
        lateinit var grid: CameraGridViewModel
        ui.setContent {
            grid = viewModel { CameraGridViewModel(repo, prefs) }
            var id by remember { mutableStateOf<String?>(null) }
            CityLinkTheme {
                val camera = id
                if (camera == null) CameraScreen(grid) { target, _ -> id = target }
                else {
                    val watch = viewModel { CameraWatchViewModel(grid, camera, false, engine, SavedStateHandle()) }
                    CameraViewer(watch, 5_000, { id = null }) {}
                }
            }
        }
        ui.waitUntil(5_000) { ui.waitForIdle(); grid.state.value.all.size == 17 }
        press(Key.DirectionCenter)
        ui.onNodeWithText("Звук включён").assertIsDisplayed()
        assertTrue(engine.soundOn)
        ui.mainClock.advanceTimeBy(5_200)
        ui.onNodeWithText("Прямой эфир").assertDoesNotExist()
        press(Key.DirectionCenter)
        press(Key.DirectionRight)
        ui.onNodeWithText("Двор 2").assertIsSelected()
        assertEquals(listOf("1"), streams)
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        assertFalse(engine.soundOn)
        ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Звук выключен").assertIsDisplayed()
        assertEquals(listOf("1"), streams)
        press(Key.DirectionCenter)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        ui.onNodeWithText("Нет аудиодорожки").assertIsDisplayed()
        assertEquals(listOf("1", "2"), streams)
        ui.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Двор 2").assertIsSelected()
        assertFalse(engine.soundOn)
    }
}
