package tv.citylink.app.ui.lists

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.*
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.nav.Player
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
class ListEpisodesUiTest {
    @get:Rule val compose = createComposeRule()
    private val backend get() =
        (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container.backend

    private fun waitFor(matcher: SemanticsMatcher) {
        try {
            compose.waitUntil(5000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError(compose.onAllNodes(isRoot()).printToString(maxDepth = 9), e)
        }
    }

    private fun key(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun season(num: Int, count: Int, seen: Int = 0) = SeasonDto(seasonNum = num,
        episodes = (1..count).map { ep ->
            EpisodeDto(id = 100 * num + ep, seasonNum = num, episodeNum = ep, watched = ep <= seen,
                positionSec = if (ep == seen + 1) 74 else 0, durationSec = 1500)
        })

    private fun card(seen: Int = 1) = ContentDto(id = 31, sourceSite = "serial", sourceId = 35212,
        title = "Локи", year = 2021, contentType = "series",
        seasons = listOf(season(1,3,seen), season(2,3)), watchProgress = WatchProgressDto(episodeId = 101 + seen))

    private fun service(real: WatchLists, season: Int?, load: suspend () -> ContentDto?) = object : WatchLists by real {
        val entry = WatchEntry(15, card().listTitle(season), false)
        val film = WatchEntry(16, ListTitle("video", 11179, "Железный человек", 2008), false)
        override suspend fun lists() = listOf(WatchList(10, "Проверка серий", listOf(entry, film)))
        override suspend fun open(item: ListTitle): ContentDto? {
            assertEquals(entry.item, item)
            return load()
        }
    }

    @Test fun selectEpisodeReturnAndNavigateToFollowingMovie() {
        val real = backend.watchLists ?: return
        var player by mutableStateOf<Player?>(null)
        var seen = 1
        var detail: Int? = null
        val service = service(real, 1) { card(seen) }
        compose.setContent {
            CityLinkTheme {
                val holder = rememberSaveableStateHolder()
                if (player == null) holder.SaveableStateProvider("library") {
                    WatchListPane(service, null, onEpisode = { player = it }) { detail = it.id }
                } else ActionButton("Вернуться", { seen = 2; player = null })
            }
        }
        waitFor(hasText("Локи · Сезон 1") and isFocused())
        waitFor(hasText("Просмотрено 1 из 3"))
        compose.onNodeWithText("Серия 2 · 1:14").assertIsDisplayed()
        key(Key.DirectionDown)
        compose.onNodeWithContentDescription("Локи · Сезон 1, серия 2").assertIsFocused()
        key(Key.DirectionRight)
        compose.onNodeWithContentDescription("Локи · Сезон 1, серия 3").assertIsFocused()
        key(Key.DirectionCenter)
        waitFor(hasText("Вернуться"))
        assertEquals(Player(31,103,15), player)
        assertNull(detail)
        compose.onNodeWithText("Вернуться").performClick()
        waitFor(hasText("Просмотрено 2 из 3"))
        waitFor(hasContentDescription("Локи · Сезон 1, серия 3") and isFocused())
        key(Key.DirectionUp)
        compose.onNodeWithText("Локи · Сезон 1").assertIsFocused()
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        compose.onNodeWithText("Железный человек").assertIsFocused()
        key(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(16, detail) }
    }

    @Test fun manySeasonsFocusTheCurrentEpisodeEvenBeyondTheInitiallyVisibleButtons() {
        val real = backend.watchLists ?: return
        val service = service(real, null) { card().copy(seasons = listOf(season(1,32,32),season(2,20,3)),
            watchProgress = WatchProgressDto(episodeId = 204)) }
        var play: Player? = null
        compose.setContent { CityLinkTheme { WatchListPane(service, null, onEpisode = { play = it }) {} } }
        waitFor(hasText("Просмотрено 35 из 52"))
        waitFor(hasText("Локи") and isFocused())
        key(Key.DirectionDown)
        waitFor(hasText("S2E4") and isFocused())
        repeat(4) { key(Key.DirectionLeft) }
        compose.onNodeWithText("S1E32").assertIsFocused()
        key(Key.DirectionCenter)
        assertEquals(Player(31,132,15),play)
    }

    @Test fun missingEpisodesAllowRetryWithoutOpeningTheCard() {
        val real = backend.watchLists ?: return
        var calls = 0
        val service = service(real, 2) { if (++calls == 1) null else card() }
        compose.setContent { CityLinkTheme {
            WatchListPane(service, null, onEpisode = { fail() }) { fail() }
        } }
        waitFor(hasText("Повторить загрузку серий"))
        key(Key.DirectionDown)
        compose.onNodeWithText("Повторить загрузку серий").assertIsFocused()
        key(Key.DirectionCenter)
        waitFor(hasText("Просмотрено 0 из 3"))
        assertEquals(2,calls)
    }
}
