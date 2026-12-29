package tv.citylink.app.ui.films

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FilmPanelTest {
    @get:Rule val compose = createComposeRule()

    private val cycle = FilmCycle(
        "saga", "Звёздные войны",
        listOf(
            FilmPart(333, 1977, "Эпизод IV", 47),
            FilmPart(338, 1980, "Эпизод V", 46),
            FilmPart(447, 1983, "Эпизод VI", 45),
            FilmPart(6695, 1999, "Эпизод I", 7763),
            FilmPart(844, 2002, "Эпизод II", 7762),
            FilmPart(5619, 2005, "Эпизод III", 50),
            FilmPart(714888, 2015, "Эпизод VII", 18706),
            FilmPart(718223, 2017, "Эпизод VIII", 23034),
            FilmPart(718222, 2019, "Эпизод IX", 29493),
        ),
        chronology = listOf(4, 5, 6, 1, 2, 3, 7, 8, 9),
        extras = listOf(FilmPart(840152, 2016, "Изгой-один", 20737)),
    )
    private val current = cycle.releases[2]
    private val service = object : FilmOrders {
        override suspend fun find(film: ContentDto) = cycle.ordered(false)
        override suspend fun suggest(query: String, results: List<ContentDto>) = null
        override suspend fun discover(film: ContentDto, model: AiModel?) = null
        override suspend fun saveOrder(order: FilmOrder) {}
        override suspend fun watched(cycle: FilmCycle) = setOf(333)
        override suspend fun available(cycle: FilmCycle) = cycle.parts.map { it.kp }.toSet() - 844
        override suspend fun resolve(part: FilmPart) = null
    }

    private fun key(key: Key) {
        compose.onNode(isDialog()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun retryUsesOnlyTheRequestedModel() {
        val calls = mutableListOf<AiModel?>()
        val orders = object : FilmOrders by service {
            override suspend fun discover(film: ContentDto, model: AiModel?): FilmOrder? {
                calls.add(model)
                return null
            }
        }
        val ai = object : AiReviews {
            override suspend fun hasKey(provider: AiProvider) = false
            override suspend fun checkKey(model: AiModel) = error("No key check")
            override suspend fun configure(key: String, model: AiModel) = error("No key change")
            override suspend fun models(provider: AiProvider) = error("No keys")
            override suspend fun summary(content: ContentDto, refresh: Boolean, model: AiModel, stage: (AiStage) -> Unit) =
                error("No review")
        }
        compose.setContent {
            CityLinkTheme {
                FilmPanel(orders, ContentDto(), null, null, true, null, null, {}, {}, {}, ai = ai)
            }
        }
        compose.onNodeWithText(AiModel.ULTRA.label).performClick()
        compose.onNodeWithText("Cloud.ru").performClick()
        compose.onNodeWithText("4 708B").performClick()
        compose.onNodeWithText(AiModel.FOUR.label).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(AiModel.ULTRA, AiModel.FOUR), calls) }
    }

    @Test fun remoteSwitchesOrderAndGoesBackToSameMovie() {
        var chosen: FilmPart? = null
        var changed: FilmOrder? = null
        compose.setContent {
            CityLinkTheme {
                var order by remember { mutableStateOf(cycle.ordered(false)) }
                FilmPanel(
                    service, ContentDto(), current, order, false, null, null,
                    onOrder = { order = it; changed = it }, onChoose = { chosen = it }, onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("Эпизод VI").assertIsFocused()
        compose.onNodeWithContentDescription("Просмотрено").assertExists()
        compose.onNodeWithText("Найти").assertExists()
        repeat(3) { key(Key.DirectionUp) }
        compose.onNodeWithText("По дате выхода").assertIsFocused()
        key(Key.DirectionRight)
        key(Key.DirectionCenter)
        assertEquals(current, changed?.movies?.get(5))
        assertNull(chosen)
        key(Key.DirectionDown)
        compose.onNodeWithText("Эпизод VI").assertIsFocused()
        key(Key.DirectionDown)
        key(Key.DirectionCenter)
        assertEquals(714888, chosen?.kp)
        compose.onNodeWithText("Изгой-один").assertDoesNotExist()
        compose.onNodeWithText("Дополнительно").performScrollTo().performClick()
        compose.onNodeWithText("Изгой-один").performScrollTo().performClick()
        assertEquals(840152, chosen?.kp)
    }

    @Test fun nextMovieDoesNotStartOnItsOwn() {
        val order = cycle.ordered(true)
        val offer = FilmContinuation(order, order.next(current)!!)
        var plays = 0
        var cards = 0
        compose.setContent {
            CityLinkTheme {
                NextFilmPrompt(offer, null, loading = false, available = true, onPlay = { plays++ },
                    onCard = { cards++ }, onRetry = {}, onDismiss = {})
            }
        }
        compose.mainClock.advanceTimeBy(12_000)
        assertEquals(0, plays)
        compose.onNodeWithText("Смотреть").assertIsFocused()
        compose.onNodeWithText("Эпизод VII").assertIsDisplayed()
        key(Key.DirectionRight)
        key(Key.DirectionCenter)
        assertEquals(1, cards)
        assertEquals(0, plays)
        key(Key.DirectionLeft)
        key(Key.DirectionCenter)
        assertEquals(1, plays)
    }
}
