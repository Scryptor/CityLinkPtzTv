package tv.citylink.app.ui.films

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.CityLinkTheme

class PhoneFilmActionsTest {
    @get:Rule val ui = createComposeRule()
    private val first = FilmPart(1, 2000, "Первая часть", 10)
    private val next = FilmPart(2, 2001, "Длинное название ".repeat(30), 11)
    private val cycle = FilmCycle("test", "Серия", listOf(first, next), chronology = listOf(2, 1))
    private val opened = mutableListOf<Int>()
    private val resolved = mutableListOf<Int>()

    private fun FilmPart.card() = ContentDto(sourceSite = "video", contentType = "film", sourceId = sourceId,
        title = title, year = year, ratingKpId = kp.toString())

    private fun show(
        anchor: FilmPart,
        order: FilmOrder?,
        phone: Boolean = true,
        tv: Boolean = false,
        lookup: suspend (FilmPart) -> ContentDto? = { it.card() },
    ) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
        val service = object : FilmOrders {
            override suspend fun find(film: ContentDto) = order
            override suspend fun suggest(query: String, results: List<ContentDto>) = null
            override suspend fun discover(film: ContentDto, model: AiModel?) = null
            override suspend fun saveOrder(order: FilmOrder) {}
            override suspend fun watched(cycle: FilmCycle) = emptySet<Int>()
            override suspend fun available(cycle: FilmCycle) = emptySet<Int>()
            override suspend fun resolve(part: FilmPart): ContentDto? {
                resolved += part.kp
                return lookup(part)
            }
        }
        ui.setContent {
            CompositionLocalProvider(LocalAppContainer provides app.container, LocalPhone provides phone) {
                CityLinkTheme {
                    FilmActions(service, FilmSuggestion(anchor.card(), order), fromSearch = false,
                        onOpen = { opened += it.sourceId }, modifier = Modifier.width(if (tv) 840.dp else 288.dp), tvLayout = tv)
                }
            }
        }
    }

    @Test fun longTitleStaysInsideTheNextPartAndTheCardOnlyOpensAfterTap() {
        show(first, cycle.ordered(false))
        val top = ui.onNodeWithText("Все части").fetchSemanticsNode().boundsInRoot
        val bottom = ui.onNodeWithText("Следующая часть")
        assertTrue(top.bottom <= bottom.fetchSemanticsNode().boundsInRoot.top + 1f)
        ui.onNodeWithText("1 из 2").assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        ui.onNodeWithText(next.title.trim(), substring = true, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val text = layouts.single()
        assertTrue(text.lineCount <= 2 && text.isLineEllipsized(text.lineCount - 1))
        ui.runOnIdle { assertTrue(opened.isEmpty()) }
        bottom.performTouchInput { click() }
        ui.waitUntil(timeoutMillis = 4000) { opened.isNotEmpty() }
        ui.mainClock.advanceTimeBy(500)
        ui.runOnIdle {
            assertEquals(listOf(next.sourceId), opened)
            assertEquals(listOf(next.kp), resolved)
        }
    }

    @Test fun tapDuringThumbnailLoadingSharesTheRequest() {
        val ready = CompletableDeferred<Unit>()
        show(first, cycle.ordered(false)) { ready.await(); it.card() }
        ui.mainClock.advanceTimeBy(350)
        ui.runOnIdle { assertEquals(listOf(next.kp), resolved) }
        ui.onNodeWithText("Следующая часть").performClick()
        ui.onNodeWithText("Ищем в каталоге…").assertExists()
        ui.runOnIdle { assertTrue(opened.isEmpty()); ready.complete(Unit) }
        ui.waitUntil(timeoutMillis = 4000) { opened.isNotEmpty() }
        ui.runOnIdle {
            assertEquals(listOf(next.sourceId), opened)
            assertEquals(listOf(next.kp), resolved)
        }
    }

    @Test fun failedThumbnailDoesNotPreventExplicitLookup() {
        show(first, cycle.ordered(false)) { if (resolved.size == 1) null else it.card() }
        ui.mainClock.advanceTimeBy(350)
        ui.runOnIdle { assertEquals(listOf(next.kp), resolved); assertTrue(opened.isEmpty()) }
        ui.onNodeWithText("Следующая часть").performClick()
        ui.waitUntil(timeoutMillis = 4000) { opened.isNotEmpty() }
        ui.runOnIdle { assertEquals(listOf(next.sourceId), opened) }
    }

    @Test fun tvShowsPartCounterAndNextFilmSideBySide() {
        show(first, cycle.ordered(false), phone = false, tv = true)
        ui.mainClock.advanceTimeBy(350)
        val left = ui.onNodeWithText("Все части").assertHasClickAction().fetchSemanticsNode().boundsInRoot
        val right = ui.onNodeWithText("Следующая часть").assertHasClickAction().fetchSemanticsNode().boundsInRoot
        assertTrue(left.right <= right.left)
        assertEquals(left.height, right.height, 1f)
        ui.onNodeWithText("1 из 2").assertIsDisplayed()
        ui.runOnIdle { assertTrue(opened.isEmpty()) }
        ui.onNodeWithText("Следующая часть").performClick()
        ui.waitUntil(timeoutMillis = 4000) { opened.isNotEmpty() }
        ui.runOnIdle { assertEquals(listOf(next.kp), resolved) }
    }

    @Test fun tabletRetainsTwoActionsAndDoesNotFetchPosters() {
        show(first, cycle.ordered(false), phone = false)
        ui.mainClock.advanceTimeBy(750)
        ui.onNodeWithText("Все части  ·  1 из 2").assertHasClickAction()
        ui.runOnIdle { assertTrue(resolved.isEmpty()) }
        ui.onNodeWithText("Следующая часть").performClick()
        ui.waitUntil(timeoutMillis = 4000) { opened.isNotEmpty() }
        ui.runOnIdle { assertEquals(listOf(next.sourceId), opened) }
    }

    @Test fun lastPartHasNoBogusNextAction() {
        show(next, cycle.ordered(false))
        ui.onNodeWithText("2 из 2").assertIsDisplayed()
        ui.onNodeWithText("Последняя часть").assertIsDisplayed()
        ui.onNodeWithText("Следующая часть").assertDoesNotExist()
        ui.runOnIdle { assertTrue(opened.isEmpty() && resolved.isEmpty()) }
    }

    @Test fun storyOrderTargetsTheCorrectPart() {
        show(next, cycle.ordered(true))
        ui.onNodeWithText("Дальше по сюжету").performClick()
        ui.waitUntil(timeoutMillis = 4000) { opened.isNotEmpty() }
        ui.runOnIdle { assertEquals(listOf(first.sourceId), opened) }
    }

    @Test fun unknownCycleOnlyShowsTheLookupAction() {
        show(first, null)
        ui.onNodeWithText("Найти все части").assertHasClickAction()
        ui.onNodeWithText("Следующая часть").assertDoesNotExist()
        ui.runOnIdle { assertTrue(opened.isEmpty() && resolved.isEmpty()) }
    }
}
