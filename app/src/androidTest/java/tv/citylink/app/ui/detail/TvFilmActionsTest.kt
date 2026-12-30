package tv.citylink.app.ui.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.CityLinkTheme

class TvFilmActionsTest {
    @get:Rule val ui = createComposeRule()
    private val first = EpisodeDto(id = 8, quality = "720p")
    private val second = EpisodeDto(id = 29, quality = "1080p", translation = "Дубляж")
    private val film = ContentDto(id = 12, title = "Фильм", contentType = "film",
        seasons = listOf(SeasonDto(episodes = listOf(first, second))))
    private val events = mutableListOf<String>()

    private fun show(resume: Boolean = false, extras: Boolean = true, width: Int = 620) {
        val card = if (resume) film.copy(libraryStatus = "planned", libraryRating = 8,
            watchProgress = WatchProgressDto(episodeId = second.id, positionSec = 85, durationSec = 3600)) else film
        val s = DetailUiState(content = card, playTarget = if (resume) second else first,
            playLabel = if (resume) "Продолжить (1:25)" else "Смотреть")
        ui.setContent {
            val primary = remember { FocusRequester() }
            val reviews = remember { FocusRequester() }
            val ai = remember { FocusRequester() }
            CityLinkTheme {
                WithFilmVersionPicker(s, { events.add("play:${it.id}") }) { play, versions ->
                    Column(Modifier.width(width.dp)) {
                        TvFilmActions(
                            s, primary, reviews, ai, onPlay = { play(s.playTarget!!) },
                            onStatus = { events.add("status") }, onList = if (extras) ({ events.add("list") }) else null,
                            onRating = { events.add("rate:$it") }, reviewCount = 42,
                            onReviews = if (extras) ({ events.add("reviews") }) else null,
                            onAi = if (extras) ({ events.add("ai") }) else null, chooseAi = { events.add("model") },
                            onMono = { events.add("mono") }, onRefresh = { events.add("refresh") },
                        )
                        TvFilmProgress(s, versions) { events.add("reset") }
                    }
                }
                LaunchedEffect(Unit) { primary.requestFocusWhenReady() }
            }
        }
    }

    private fun key(key: Key) {
        // Диалог и карточка имеют разные окна. Отправляем код пульта в активное окно.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key.nativeKeyCode)
        ui.waitForIdle()
    }

    @Test fun remotePicksSecondVersionAndBackKeepsTheCard() {
        show()
        ui.onNodeWithText("Смотреть").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNodeWithText("Версия 1").assertIsFocused()
        key(Key.Back)
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.onNodeWithText("Смотреть").assertIsFocused()
        ui.runOnIdle { assertTrue(events.isEmpty()) }
        key(Key.DirectionCenter)
        key(Key.DirectionDown)
        ui.onNodeWithText("Версия 2").assertIsFocused()
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf("play:29"), events) }
    }

    @Test fun resumeUsesSavedVersionWhilePickerFocusStartsThere() {
        show(resume = true)
        key(Key.DirectionCenter)
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf("play:29"), events) }
        ui.onNodeWithText("Выбрать версию").performClick()
        ui.onNodeWithText("Версия 2").assertIsFocused()
        key(Key.DirectionUp)
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf("play:29", "play:8"), events) }
    }

    @Test fun twoEqualRowsHavePredictableFocusAndARatingDialog() {
        show()
        val upper = listOf("Смотреть", "В библиотеку", "В список", "Оценить")
        val lower = listOf("Отзывы", "Обзор ИИ", "Моно", "Обновить")
        for ((a, b) in upper.zip(lower)) {
            val row1 = ui.onNodeWithText(a).fetchSemanticsNode().boundsInRoot
            val row2 = ui.onNodeWithText(b).fetchSemanticsNode().boundsInRoot
            assertEquals(row1.left, row2.left, 1f)
            assertEquals(row1.width, row2.width, 1f)
            assertTrue(row1.bottom < row2.top)
        }
        key(Key.DirectionDown)
        ui.onNodeWithText("Отзывы").assertIsFocused()
        key(Key.DirectionRight)
        ui.onNodeWithText("Обзор ИИ").assertIsFocused()
        key(Key.DirectionRight)
        ui.onNodeWithText("Моно").assertIsFocused()
        key(Key.DirectionRight)
        ui.onNodeWithText("Обновить").assertIsFocused()
        key(Key.DirectionUp)
        ui.onNodeWithText("Оценить").assertIsFocused()
        key(Key.DirectionCenter)
        ui.onNodeWithText("Моя оценка").assertIsDisplayed()
        ui.onNodeWithText("1").assertIsFocused()
        key(Key.DirectionDown)
        key(Key.DirectionRight)
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf("rate:7"), events) }
        ui.onNodeWithText("Оценить").assertIsFocused()
    }

    @Test fun currentRatingIsFocusedAndCanBeRemoved() {
        show(resume = true)
        ui.onNodeWithText("8 / 10").performClick()
        ui.onNodeWithText("8").assertIsFocused()
        key(Key.DirectionDown)
        ui.onNodeWithText("Снять оценку").assertIsFocused()
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf("rate:8"), events) }
        ui.onNode(isDialog()).assertDoesNotExist()
    }

    @Test fun largerScaleUsesTwoColumnsAndLongPressOnlyOpensTheModelList() {
        show(width = 410)
        key(Key.DirectionDown)
        ui.onNodeWithText("В список").assertIsFocused()
        key(Key.DirectionDown)
        ui.onNodeWithText("Отзывы").assertIsFocused()
        key(Key.DirectionRight)
        ui.onNodeWithText("Обзор ИИ").assertIsFocused().performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.OnLongClick)
        ui.runOnIdle { assertEquals(listOf("model"), events) }
        key(Key.DirectionDown)
        ui.onNodeWithText("Обновить").assertIsFocused()
    }

    @Test fun hiddenServicesLeaveAllOtherActionsReachable() {
        show(extras = false)
        ui.onNodeWithText("В список").assertDoesNotExist()
        ui.onNodeWithText("Обзор ИИ").assertDoesNotExist()
        ui.onNodeWithText("Отзывы").assertDoesNotExist()
        ui.onNodeWithText("Моно").assertHasClickAction().performClick()
        ui.onNodeWithText("Обновить").assertHasClickAction().performClick()
        ui.runOnIdle { assertEquals(listOf("mono", "refresh"), events) }
    }
}
