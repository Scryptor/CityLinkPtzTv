package tv.citylink.app.ui.detail

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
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

class PhoneDetailUiTest {
    @get:Rule val ui = createComposeRule()

    @Test fun seasonAndEpisodeAreTappableOnNarrowScreen() {
        val card = ContentDto(contentType = "series", seasons = (1..2).map { s ->
            SeasonDto(id = s, seasonNum = s, episodes = (1..3).map { n ->
                EpisodeDto(id = s * 10 + n, episodeNum = n, translation = "Многоголосая озвучка с длинным названием")
            })
        })
        var played = 0
        var edited = 0
        ui.setContent {
            var season by remember { mutableIntStateOf(0) }
            CityLinkTheme {
                LazyColumn(Modifier.width(360.dp)) {
                    phoneEpisodes(card, season, null, { season = it }, { edited = it.id }, { played = it.id })
                }
            }
        }
        ui.onNodeWithText("Сезон 2").performTouchInput { click() }
        ui.onNodeWithText("Серия 2").performScrollTo().performTouchInput { click() }
        ui.onNodeWithText("Заставка и титры").performScrollTo().performTouchInput { click() }
        ui.runOnIdle { assertEquals(22, played); assertEquals(2, edited) }
    }

    @Test fun movieVersionsHaveTheirOwnPlayAction() {
        val card = ContentDto(contentType = "film", seasons = listOf(SeasonDto(id = 1,
            episodes = listOf(EpisodeDto(id = 101), EpisodeDto(id = 102)))))
        var played = 0
        ui.setContent {
            CityLinkTheme {
                LazyColumn(Modifier.width(360.dp)) {
                    phoneEpisodes(card, 0, null, {}, {}, { played = it.id })
                }
            }
        }
        ui.onNodeWithText("Версия 2").performTouchInput { click() }
        ui.onNodeWithText("Заставка и титры").assertDoesNotExist()
        ui.runOnIdle { assertEquals(102, played) }
    }
}
