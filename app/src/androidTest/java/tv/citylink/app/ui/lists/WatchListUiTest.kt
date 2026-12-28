package tv.citylink.app.ui.lists

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
class WatchListUiTest {
    @get:Rule val compose = createComposeRule()
    private val container get() =
        (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container
    private val backend get() = container.backend

    private fun waitFor(matcher: SemanticsMatcher) {
        try {
            compose.waitUntil(5000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError(compose.onAllNodes(isRoot()).printToString(), e)
        }
    }

    private fun key(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun addSeasonThenAppendSeriesOfFilmsInChosenOrder() {
        assumeNotNull(backend.watchLists)
        val service = backend.watchLists!!
        val name = "Проверка добавления"
        val id = runBlocking { service.create(name) }
        val card = ContentDto(sourceSite = "serial", sourceId = 35212, title = "Локи", year = 2021,
            contentType = "series", seasons = (1..2).map {
                SeasonDto(id = it, seasonNum = it, episodes = listOf(EpisodeDto(id = it, seasonNum = it)))
            })
        val cycle = FilmCycle("star", "Звёздные войны", listOf(
            FilmPart(333, 1977, "Эпизод IV", 47), FilmPart(6695, 1999, "Эпизод I", 7763)
        ), chronology = listOf(2, 1))
        var showCycle by mutableStateOf(false)
        try {
            compose.setContent {
                CompositionLocalProvider(LocalAppContainer provides container) {
                    CityLinkTheme {
                        if (showCycle) AddToListButton(cycle = cycle.ordered(true))
                        else AddToListButton(card = card)
                    }
                }
            }
            compose.onNodeWithText("+ В список").performClick()
            waitFor(hasText("Сезон 2"))
            compose.onNodeWithText("Сезон 2").performClick()
            compose.onNodeWithText(name).performScrollTo().performClick()
            waitFor(hasText("Готово"))
            compose.onNodeWithText("Готово").performClick()
            compose.runOnIdle { showCycle = true }
            compose.onNodeWithText("+ Весь цикл в список").performClick()
            waitFor(hasText(name))
            compose.onNodeWithText(name).performScrollTo().performClick()
            waitFor(hasText("Готово"))
            val entries = runBlocking { service.lists().single { it.id == id }.entries }
            assertEquals(listOf(35212, 7763, 47), entries.map { it.item.sourceId })
            assertEquals(2, entries.first().item.season)
        } finally { runBlocking { service.delete(id) } }
    }

    @Test fun remoteEditsRealOrderAndReturnsToTheChosenEntry() {
        assumeNotNull(backend.watchLists)
        val service = backend.watchLists!!
        val first = ListTitle("video",6311,"Первый тестовый",2011)
        val second = ListTitle("video",6235,"Второй тестовый",2011)
        val id = runBlocking {
            service.create("Тест пульта", listOf(first, second)).also { listId ->
                // Независимо от того, какие фильмы уже досмотрены на тестовом устройстве.
                val entries = service.lists().single { it.id == listId }.entries
                for (entry in entries) service.setWatched(entry.id, false)
            }
        }
        fun list() = runBlocking { service.lists().single { it.id == id } }
        var chosen by mutableStateOf<WatchEntry?>(null)
        try {
            compose.setContent {
                CityLinkTheme {
                    if (chosen == null) WatchListPane(service,backend.listDocuments,initialListId=id) { chosen=it }
                }
            }
            waitFor(hasText(first.title) and isFocused())
            compose.onNodeWithText(first.title).assertIsFocused()
            key(Key.DirectionRight)
            key(Key.DirectionCenter)
            compose.onNodeWithText("Переместить").assertIsDisplayed().performClick()
            waitFor(hasText("Готово") and isFocused())
            key(Key.DirectionLeft)
            compose.onNodeWithText("Готово").assertIsFocused()
            key(Key.DirectionDown)
            compose.onNodeWithText("Отмена").performClick()
            assertEquals(first,list().entries.first().item)
            compose.onNodeWithContentDescription("Действия · Первый тестовый").performClick()
            compose.onNodeWithText("Переместить").performClick()
            waitFor(hasText("Готово") and isFocused())
            key(Key.DirectionDown)
            key(Key.DirectionCenter)
            compose.waitUntil(5000) { list().entries.first().item == second }
            waitFor(hasText(first.title) and isFocused())
            compose.onNodeWithText(first.title).assertIsFocused()
            key(Key.DirectionCenter)
            compose.waitUntil(5000) { chosen != null }
            assertEquals(first,chosen?.item)
        } finally { runBlocking { service.delete(id) } }
    }
}
