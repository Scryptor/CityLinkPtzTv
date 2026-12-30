package tv.citylink.app.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.ReviewState
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.ui.theme.CityLinkTheme

class PhoneActionGridTest {
    @get:Rule val ui = createComposeRule()
    private val episode = EpisodeDto(id = 17)
    private val initial = DetailUiState(content = ContentDto(id = 1, contentType = "film"), playTarget = episode)
    private val state = mutableStateOf(initial)
    private val events = mutableListOf<String>()

    private fun open(
        width: Int = 288, scale: Float = 1f, lists: Boolean = true,
        reviews: Boolean = true, ai: Boolean = true, count: Int? = 42,
    ) {
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                CityLinkTheme {
                    Box(Modifier.width(width.dp).verticalScroll(rememberScrollState())) {
                        PhoneDetailActions(
                            state = state.value, onPlay = { events.add("play:${it.id}") },
                            onReset = { events.add("reset") }, onStatus = { events.add("status") },
                            onRate = { events.add("rate") },
                            onList = if (lists) ({ events.add("list") }) else null,
                            reviews = if (reviews) ReviewState(count = count, likes = 7) else null,
                            onReviews = { events.add("reviews") },
                            onAi = if (ai) ({ events.add("summary") }) else null,
                            chooseAi = { events.add("model") },
                            onMono = { state.value = state.value.copy(mono = !state.value.mono); events.add("mono") },
                        )
                    }
                }
            }
        }
    }

    private fun bounds(text: String) = ui.onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    private fun checkLabel(text: String) {
        val results = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(text, useUnmergedTree = true).performScrollTo()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertFalse("Обрезана подпись $text", results.single().hasVisualOverflow)
        assertEquals("Перенос в подписи $text", 1, results.single().lineCount)
    }

    @Test fun equalColumnsAndSeparateAiActionsAt320dp() {
        open()
        val left = bounds("В библиотеку")
        val right = bounds("В список")
        val model = ui.onNodeWithContentDescription("Выбрать модель для обзора")
        val arrow = model.fetchSemanticsNode().boundsInRoot
        val play = bounds("Смотреть")
        assertEquals(left.width, right.width, 1f)
        assertEquals(play.left, left.left, 1f)
        assertEquals(play.right, right.right, 1f)
        assertEquals(left.width, bounds("Оценить").width, 1f)
        assertEquals(right.left, bounds("Отзывы").left, 1f)
        assertEquals(left.left, bounds("Обзор ИИ").left, 1f)
        assertEquals(left.right, arrow.right, 1f)
        assertTrue(arrow.left >= bounds("Обзор ИИ").right - 1f)
        assertEquals(right.left, bounds("Моно").left, 1f)
        assertEquals(bounds("Моно").height, bounds("Обзор ИИ").height, 1f)
        model.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        listOf("В библиотеку", "В список", "Оценить", "Отзывы", "Обзор ИИ", "Моно").forEach(::checkLabel)
        ui.onNodeWithText("42").assertExists()
        for (name in listOf("Смотреть", "В библиотеку", "В список", "Оценить", "Отзывы", "Обзор ИИ")) {
            ui.onNodeWithText(name).performScrollTo().performTouchInput { click() }
        }
        model.performTouchInput { click() }
        ui.onNodeWithText("Моно").assertIsOff().performTouchInput { click() }
        ui.onNodeWithText("Моно").assertIsOn()
        ui.runOnIdle { assertEquals(listOf("play:17", "status", "list", "rate", "reviews", "summary", "model", "mono"), events) }
    }

    @Test fun changingStatusRatingAndProgressDoesNotRearrangeButtons() {
        open(ai = false)
        val before = bounds("Отзывы")
        assertEquals(bounds("Смотреть").width, bounds("Моно").width, 1f)
        ui.onNodeWithText("Обзор ИИ").assertDoesNotExist()
        ui.onNodeWithContentDescription("Сбросить прогресс").assertDoesNotExist()
        ui.runOnIdle {
            state.value = initial.copy(
                content = initial.content!!.copy(libraryRating = 10, libraryStatus = "planned",
                    watchProgress = WatchProgressDto(episodeId = 17, positionSec = 4289, durationSec = 8226)),
                playLabel = "Продолжить (1:11:29)",
            )
        }
        assertEquals(before.left, bounds("Отзывы").left, 1f)
        assertEquals(before.top, bounds("Отзывы").top, 1f)
        checkLabel("Запланировано")
        checkLabel("Продолжить (1:11:29)")
        ui.onNodeWithText("10 / 10").performClick()
        ui.onNodeWithContentDescription("Сбросить прогресс").assertWidthIsAtLeast(48.dp).performClick()
        ui.onNodeWithText("Продолжить (1:11:29)").performClick()
        ui.runOnIdle { assertEquals(listOf("rate", "reset", "play:17"), events) }
    }

    @Test fun multiLineResumeAndResetHaveMatchingHeight() {
        val label = "Продолжить S12E24 (1:11:29)"
        state.value = initial.copy(
            content = initial.content!!.copy(watchProgress = WatchProgressDto(episodeId = 17)),
            playLabel = label,
        )
        open(scale = 1.6f)
        val reset = ui.onNodeWithContentDescription("Сбросить прогресс").fetchSemanticsNode().boundsInRoot
        assertEquals(bounds(label).height, reset.height, 1f)
        val layouts = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertFalse(layouts.single().hasVisualOverflow)
    }

    @Test fun plannedStatusStaysOnOneLineAt360dp() {
        state.value = initial.copy(content = initial.content!!.copy(libraryStatus = "planned"))
        open(width = 328)
        checkLabel("Запланировано")
        checkLabel("Обзор ИИ")
        assertEquals(bounds("Запланировано").height, bounds("Оценить").height, 1f)
    }

    @Test fun enlargedFontKeepsTheCounterAndStatusReadable() {
        state.value = initial.copy(content = initial.content!!.copy(libraryStatus = "planned"))
        open(width = 352, scale = 1.2f, count = 1250)
        listOf("Запланировано", "Обзор ИИ", "Отзывы", "1250", "Моно").forEach(::checkLabel)
    }

    @Test fun unavailableVideoAndUnknownCountDoNotCreateFakeButtons() {
        state.value = initial.copy(playTarget = null)
        open(count = null, lists = false)
        ui.onNodeWithText("Видео недоступно").assertIsDisplayed()
        ui.onNodeWithText("Смотреть").assertDoesNotExist()
        ui.onNodeWithText("0").assertDoesNotExist()
        ui.onNodeWithText("Отзывы").performClick()
        ui.runOnIdle { assertEquals(listOf("reviews"), events) }
    }

    @Test fun hiddenServicesUseTheAvailableWidthAndLargeFontsStack() {
        open(scale = 1.6f, lists = false, reviews = false)
        ui.onNodeWithText("В список").assertDoesNotExist()
        ui.onNodeWithText("Отзывы").assertDoesNotExist()
        assertEquals(bounds("Смотреть").width, bounds("В библиотеку").width, 1f)
        assertTrue(bounds("Оценить").top > bounds("В библиотеку").bottom)
        listOf("В библиотеку", "Оценить", "Обзор ИИ", "Моно").forEach(::checkLabel)
        ui.onNodeWithContentDescription("Выбрать модель для обзора").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("model"), events) }
    }
}
