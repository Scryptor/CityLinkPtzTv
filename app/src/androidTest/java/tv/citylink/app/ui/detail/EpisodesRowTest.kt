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
