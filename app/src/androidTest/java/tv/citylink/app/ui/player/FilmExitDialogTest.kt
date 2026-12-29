package tv.citylink.app.ui.player

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tv.citylink.app.data.*
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FilmExitDialogTest {
    @get:Rule val compose = createComposeRule()

    private val film = FilmExitPrompt(
        "Орбита ветра. Часть 2", poster = null, positionMs = 6_678_000, durationMs = 7_200_000, wasPlaying = true,
    )
    private val order = FilmCycle(
        "orbit", "Орбита ветра",
        listOf(FilmPart(1, 2020, "Маяк за Нептуном", 101), FilmPart(2, 2023, film.title, 102)),
        chronology = listOf(2, 1),
    ).ordered(story = true)
    private val cycle = film.copy(sequel = FilmContinuation(order, order.movies.last()))
    private var prompt by mutableStateOf(film)
    private val actions = mutableListOf<String>()

    private fun show(initial: FilmExitPrompt) {
        prompt = initial
        compose.setContent {
            CityLinkTheme {
                FilmExitDialog(
                    prompt,
                    onMark = { actions.add("mark") }, onPlayNext = { actions.add("next") },
                    onLater = { actions.add("later") }, onBack = { actions.add("back") },
                )
            }
        }
    }

    private fun press(key: Key) {
        compose.onNode(isDialog()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun back() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
    }

    @Test fun singleMovieOffersMarkOrLaterAndBackReturnsToPlayer() {
        show(film)
        compose.onNodeWithText("До конца 8 мин 42 с").assertIsDisplayed()
        compose.onNodeWithText("Отметить и смотреть дальше").assertDoesNotExist()
        compose.onNodeWithText("Да, отметить").assertIsFocused()
        press(Key.DirectionRight)
        compose.onNodeWithText("Досмотрю позже").assertIsFocused()
        press(Key.DirectionCenter)
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        back()
        assertEquals(listOf("later", "mark", "back"), actions)
    }

    @Test fun cycleFollowsStoryOrderAndWaitsForExplicitChoice() {
        show(cycle)
        compose.mainClock.advanceTimeBy(12_000)
        compose.onNodeWithText("Дальше по сюжету  ·  2 из 2").assertIsDisplayed()
        compose.onNodeWithText("Маяк за Нептуном").assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithText("Отметить и выйти").assertIsFocused()
        press(Key.DirectionRight)
        compose.onNodeWithText("Досмотрю позже").assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithText("Отметить и смотреть дальше").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(listOf("next"), actions)
    }

    @Test fun watchListShowsNoteAndNextSeasonButMarkAloneDoesNotPlayIt() {
        val step = WatchStep(
            "Космос", 4, 12,
            WatchEntry(41, ListTitle("video", 102, film.title, 2023, note = "Есть сцена после титров"), false),
            WatchEntry(42, ListTitle("serial", 103, "Спутники", 2024, season = 3), false),
        )
        show(film.copy(list = step))
        compose.onNodeWithText("Есть сцена после титров").assertIsDisplayed()
        compose.onNodeWithText("Далее в списке «Космос»  ·  5 из 12").assertIsDisplayed()
        compose.onNodeWithText("Спутники · Сезон 3").assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(listOf("mark"), actions)
        compose.onNodeWithText("Спутники · Сезон 3").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("mark", "next"), actions) }
    }

    @Test fun busyBlocksRemoteTouchAndBackThenErrorRestoresFocusForRetry() {
        show(cycle)
        compose.onNodeWithText("Отметить и смотреть дальше").assertIsFocused()
        compose.runOnIdle { prompt = cycle.copy(busy = true) }
        compose.onNodeWithText("Подождите…").assertIsDisplayed()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Досмотрю позже").performTouchInput { click() }
        back()
        compose.runOnIdle { prompt = cycle.copy(error = "Фильм не найден") }
        compose.onNodeWithText("Фильм не найден").assertIsDisplayed()
        compose.onNodeWithText("Отметить и смотреть дальше").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(listOf("next"), actions)
    }

    @Test fun retryLaterNeverAccidentallyMarksTheFilm() {
        show(cycle)
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        compose.runOnIdle { prompt = cycle.copy(busy = true) }
        compose.waitForIdle()
        compose.runOnIdle { prompt = cycle.copy(error = "Не удалось сохранить просмотр") }
        compose.onNodeWithText("Досмотрю позже").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(listOf("later", "later"), actions)
    }
}
