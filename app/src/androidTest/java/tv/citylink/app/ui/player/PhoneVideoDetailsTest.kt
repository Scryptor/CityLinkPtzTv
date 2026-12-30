package tv.citylink.app.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.ui.theme.CityLinkTheme

class PhoneVideoDetailsTest {
    @get:Rule val ui = createComposeRule()

    @Test fun inlineSelectionUsesFileIdAndFollowsChangesFromFullscreen() {
        val first = EpisodeDto(id = 101, seasonNum = 1, episodeNum = 1, sourceTitle = "Завязка")
        val prologue = EpisodeDto(id = 206, seasonNum = 2, episodeNum = 0, sourceTitle = "Вступление")
        val second = EpisodeDto(id = 202, seasonNum = 2, episodeNum = 1, sourceTitle = "Апрель")
        val card = ContentDto(title = "Сериал", contentType = "series", seasons = listOf(
            SeasonDto(id = 1, seasonNum = 1, episodes = listOf(first)),
            SeasonDto(id = 2, seasonNum = 2, episodes = listOf(prologue, second)),
        ))
        val current = mutableStateOf(first)
        val played = mutableListOf<Int>()
        ui.setContent {
            CityLinkTheme {
                Box(Modifier.size(320.dp, 320.dp)) {
                    PhoneVideoDetails(CurrentVideo(card, current.value), "Описание") { id ->
                        played += id
                        current.value = card.seasons.flatMap { it.episodes }.first { it.id == id }
                    }
                }
            }
        }
        ui.onNodeWithText("Сезон 1 из 2").performClick()
        ui.onNodeWithText("Сезон 2").performClick()
        ui.onNodeWithText("Серия 0 — Вступление").performScrollTo().performTouchInput { click() }
        ui.runOnIdle { assertEquals(listOf(prologue.id), played) }
        ui.onNodeWithText("Сезон 2 из 2").assertExists()
        ui.runOnIdle { current.value = first }
        ui.onNodeWithText("Сезон 1 из 2").assertIsDisplayed()
        ui.onNodeWithText("Серия 1 — Завязка").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(prologue.id), played) }
    }
}
