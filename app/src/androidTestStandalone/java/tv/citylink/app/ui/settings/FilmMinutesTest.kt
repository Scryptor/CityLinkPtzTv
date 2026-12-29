package tv.citylink.app.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
class FilmMinutesTest {
    @get:Rule val compose = createComposeRule()

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun remoteEditsAndPersistsBothFilmThresholds() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val container = (context.applicationContext as App).container
        val store = container.settings
        val initial = runBlocking { store.current() }
        try {
            runBlocking { store.update { it.copy(filmAutoMinutes = 5, filmPromptMinutes = 14) } }
            compose.setContent {
                CompositionLocalProvider(LocalAppContainer provides container) {
                    CityLinkTheme { SettingsScreen(rememberNavController()) }
                }
            }
            compose.waitForIdle()
            repeat(5) { press(Key.DirectionDown) }
            compose.onNodeWithText("5 мин").assertIsFocused()
            press(Key.DirectionCenter)
            press(Key.DirectionLeft)
            compose.waitUntil(3_000) { store.settings.value.filmAutoMinutes == 4 }
            press(Key.DirectionCenter)
            press(Key.DirectionDown)
            compose.onNodeWithText("14 мин").assertIsFocused()
            press(Key.DirectionCenter)
            press(Key.DirectionRight)
            compose.waitUntil(3_000) { store.settings.value.filmPromptMinutes == 15 }
            press(Key.DirectionCenter)
            val saved = runBlocking { store.current() }
            assertEquals(4, saved.filmAutoMinutes)
            assertEquals(15, saved.filmPromptMinutes)
        } finally {
            runBlocking {
                store.update { it.copy(filmAutoMinutes = initial.filmAutoMinutes, filmPromptMinutes = initial.filmPromptMinutes) }
            }
        }
    }
}
