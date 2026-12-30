package tv.citylink.app.ui.detail

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.theme.CityLinkTheme

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class EpisodesRowTest {
    @get:Rule val compose = createComposeRule()

    private val seasons = (1..4).map { s ->
        SeasonDto(id = s, seasonNum = s, episodes = (1..6).map { e ->
            EpisodeDto(id = 100 * s + e, seasonId = s, seasonNum = s, episodeNum = e)
        })
    }
    private var played: Int? = null

    private fun open(target: EpisodeDto = seasons.first().episodes.first()) {
        val tab = FocusRequester()
        val series = ContentDto(contentType = "series", seasons = seasons)
        compose.setContent {
            var season by remember { mutableStateOf(seasons.first()) }
            CityLinkTheme {
                LazyColumn {
                    item {
                        FilterChip(
                            "Сезон 4", season == seasons.last(), { season = seasons.last() },
                            Modifier.focusRequester(tab),
                        )
                    }
                    item { EpisodesRow(series, season, target) { played = it.id } }
                }
            }
        }
        compose.runOnIdle { tab.requestFocus() }
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun longEpisodeTitleIsEllipsizedInsideTvTileWithoutLosingItsCheckmark() {
        val episode = EpisodeDto(id = 1, seasonNum = 4, episodeNum = 0, watched = true,
            sourceTitle = "Название ".repeat(80), translation = "Озвучка ".repeat(30))
        val season = SeasonDto(id = 4, seasonNum = 4, episodes = listOf(episode))
        val series = ContentDto(contentType = "series", seasons = listOf(season))
        compose.setContent { CityLinkTheme { EpisodesRow(series, season, episode) { played = it.id } } }
        val label = compose.onNodeWithText("Серия 0 — Название", substring = true, useUnmergedTree = true)
        val result = mutableListOf<TextLayoutResult>()
        label.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(result) }
        assertEquals(2, result.single().lineCount)
        assertEquals(true, result.single().isLineEllipsized(1))
        val check = compose.onNodeWithText("✓", substring = true, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(true, check.boundsInRoot.width > 0 && check.boundsInRoot.left >= label.fetchSemanticsNode().boundsInRoot.right)
    }

    @Test fun changingSeasonDropsOldEpisodeFocus() {
        open()
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        compose.onNodeWithText("Серия 2").assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithText("Сезон 4").assertIsFocused()
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        compose.onNodeWithText("Серия 1").assertIsFocused()
        press(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(401, played) }
    }

    @Test fun sameSeasonStartsAtResumeTargetAndRestoresLastFocus() {
        open(target = seasons.first().episodes[2])
        press(Key.DirectionDown)
        compose.onNodeWithText("Серия 3").assertIsFocused()
        press(Key.DirectionRight)
        press(Key.DirectionUp)
        press(Key.DirectionDown)
        compose.onNodeWithText("Серия 4").assertIsFocused()
    }
}
