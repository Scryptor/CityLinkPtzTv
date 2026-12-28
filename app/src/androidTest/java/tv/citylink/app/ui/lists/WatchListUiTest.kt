package tv.citylink.app.ui.lists

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.isTelevisionDevice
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
            throw AssertionError(compose.onAllNodes(isRoot()).printToString(maxDepth = 10), e)
        }
    }

    private fun key(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private val tvMode get() = InstrumentationRegistry.getInstrumentation().targetContext.isTelevisionDevice()

    @Test fun remoteCanLeaveTheFieldAndReachSave() {
        compose.setContent {
            CityLinkTheme {
                EditTextDialog("Список", "Мой список", {}) {}
            }
        }
        waitFor((if (tvMode) hasText("Мой список") else hasSetTextAction()) and isFocused())
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Сохранить").assertIsFocused()
    }

    @Test fun finishingInputReleasesTheKeyboardBeforeSearchReturns() {
        val service = backend.watchLists ?: return
        val pending = kotlinx.coroutines.CompletableDeferred<SearchPage>()
        val slow = object : WatchLists by service {
            override suspend fun search(query: String, pages: Map<String, Int>?) = pending.await()
        }
        var chosen: ListTitle? = null
        compose.setContent {
            CityLinkTheme {
                FindTitleDialog(slow, {}) { chosen = it }
            }
        }
        if (tvMode) {
            fun press(key: Key) = compose.onNode(isDialog()).performKeyInput { pressKey(key) }
            waitFor(hasText("Название фильма или сериала") and isFocused())
            press(Key.DirectionCenter)
            waitFor(hasText("й") and isFocused())
            for (letter in "локи") compose.onNodeWithText(letter.toString()).performClick()
            compose.onNodeWithText("Локи").assertExists()
            repeat(4) { press(Key.DirectionDown) }
            compose.onNodeWithText("Найти").assertIsFocused()
            press(Key.DirectionCenter)
        } else {
            waitFor(hasSetTextAction() and isFocused())
            compose.onNode(hasSetTextAction()).performTextInput("Локи")
            compose.onNode(hasSetTextAction()).performImeAction()
        }
        waitFor(hasText("Поиск…"))
        compose.onNodeWithText("Найти").assertIsFocused()
        val hits = listOf("Тори и Локита", "Локи").mapIndexed { i, title ->
            ContentDto(sourceSite = "video", sourceId = 100 + i, title = title, year = 2021, contentType = "film")
        }
        pending.complete(SearchPage(hits, emptyMap()))
        waitFor(hasText("Тори и Локита ·", substring = true) and isFocused())
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("Локи · 2021", substring = true).assertIsFocused()
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5000) { chosen != null }
        assertEquals(101, chosen?.sourceId)
    }

    @Test fun manualSelectionCanReachTheSecondPage() {
        val real = backend.watchLists ?: return
        val paged = object : WatchLists by real {
            override suspend fun search(query: String, pages: Map<String, Int>?): SearchPage {
                val second = pages?.get("video") == 2
                val movie = ContentDto(sourceSite = "video", sourceId = if (second) 2 else 1,
                    title = "Премьера", year = if (second) 2022 else 2001, contentType = "film")
                return SearchPage(listOf(movie), if (second) emptyMap() else mapOf("video" to 2))
            }
        }
        var chosen: ListTitle? = null
        compose.setContent {
            CityLinkTheme {
                FindTitleDialog(paged, {}, initial = "Премьера") { chosen = it }
            }
        }
        fun press(key: Key) = compose.onNode(isDialog()).performKeyInput { pressKey(key) }
        waitFor(hasText("Премьера · 2001", substring = true) and isFocused())
        press(Key.DirectionDown)
        compose.onNodeWithText("Показать ещё").assertIsFocused()
        press(Key.DirectionCenter)
        waitFor(hasText("Премьера · 2022", substring = true) and isFocused())
        press(Key.DirectionCenter)
        compose.waitUntil(5000) { chosen != null }
        assertEquals(2, chosen?.sourceId)
    }

    @Test fun remoteBackCancelsThenReturnsFromCardBelowTheFold() {
        val service = backend.watchLists ?: return
        val titles = (1..20).map { ListTitle("video", 900000 + it, "Фильм $it", 2021) }
        val id = runBlocking { service.create("Длинный список", titles) }
        var card by mutableStateOf<WatchEntry?>(null)
        fun back() {
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitForIdle()
        }
        try {
            compose.setContent {
                CityLinkTheme {
                    val holder = rememberSaveableStateHolder()
                    if (card == null) {
                        holder.SaveableStateProvider("library") {
                            WatchListPane(service, backend.listDocuments, initialListId = id, onEpisode = { fail() }) { card = it }
                        }
                    } else {
                        BackHandler { card = null }
                        ActionButton("Вернуться", { card = null })
                    }
                }
            }
            waitFor(hasText("Фильм 1") and isFocused())
            repeat(13) { key(Key.DirectionDown) }
            compose.onNodeWithText("Фильм 14").assertIsFocused()
            key(Key.DirectionRight)
            key(Key.DirectionCenter)
            compose.onNodeWithText("Переместить").performClick()
            waitFor(hasText("Готово") and isFocused())
            key(Key.DirectionDown)
            back()
            waitFor(hasText("Фильм 14") and isFocused())
            val ordered = runBlocking { service.lists().single { it.id == id }.entries }
            assertEquals(titles, ordered.map { it.item })
            key(Key.DirectionCenter)
            waitFor(hasText("Вернуться"))
            back()
            waitFor(hasText("Фильм 14") and isFocused())
        } finally { runBlocking { service.delete(id) } }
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
            compose.waitUntil(5000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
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
                    if (chosen == null) WatchListPane(service,backend.listDocuments,initialListId=id, onEpisode = { fail() }) { chosen=it }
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
