package tv.citylink.app.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.EpisodeDto
import tv.citylink.app.data.api.dto.SeasonDto
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.CityLinkTheme

class FilmVersionPickerTest {
    @get:Rule val ui = createComposeRule()
    private val a = EpisodeDto(id = 24, quality = "720p", translation = "Любительский", fileSize = "3.73 ГБ")
    private val b = EpisodeDto(id = 12, quality = "1080p", translation = "Дублированный", fileSize = "6.84 ГБ")
    private val film = ContentDto(id = 2, title = "Матрица", contentType = "film",
        seasons = listOf(SeasonDto(episodes = listOf(a, b))))
    private val played = mutableListOf<Int>()
    private val state = mutableStateOf(DetailUiState(content = film, playTarget = a))

    private fun show() {
        ui.setContent {
            CompositionLocalProvider(LocalPhone provides true) {
                CityLinkTheme {
                    val s = state.value
                    WithFilmVersionPicker(s, { played.add(it.id) }) { play, change ->
                        Box(Modifier.width(288.dp).verticalScroll(rememberScrollState())) {
                            PhoneDetailActions(s, play, {}, {}, {}, null, null, {}, null, {}, {}, onVersions = change)
                        }
                    }
                }
            }
        }
    }

    @Test fun watchAsksBeforePlaybackAndReturnsTheExactId() {
        show()
        ui.onNodeWithText("Выбрать версию").assertDoesNotExist()
        ui.onNodeWithText("Версия 1").assertDoesNotExist()
        ui.onNodeWithText("Смотреть").performTouchInput { click() }
        ui.onNodeWithText("Выберите версию").assertIsDisplayed()
        listOf("Версия 1", "720p", "Любительский", "3.73 ГБ", "Версия 2", "1080p", "Дублированный", "6.84 ГБ")
            .forEach { ui.onNodeWithText(it, substring = true).assertIsDisplayed() }
        ui.runOnIdle { assertTrue(played.isEmpty()) }
        ui.onNodeWithText("Версия 2").performTouchInput { click() }
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(b.id), played) }
    }

    @Test fun resumeGoesStraightToTheSavedFileAndChangeIsExplicit() {
        state.value = state.value.copy(
            content = film.copy(watchProgress = WatchProgressDto(episodeId = b.id, positionSec = 74, durationSec = 900)),
            playTarget = b, playLabel = "Продолжить (1:14)",
        )
        show()
        ui.onNodeWithText("Продолжить (1:14)").performClick()
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(b.id), played) }
        ui.onNodeWithText("Выбрать версию").performClick()
        ui.onAllNodes(hasText("Продолжить с 1:14") and hasAnyAncestor(isDialog())).assertCountEquals(1)
        ui.onNodeWithText("Версия 2").assert(hasContentDescription("Последняя выбранная версия"))
        ui.onNodeWithText("Версия 1").assert(!hasText("1:14", substring = true))
        ui.onNodeWithContentDescription("Закрыть").performClick()
        ui.runOnIdle { assertEquals(listOf(b.id), played) }
        ui.onNodeWithText("Выбрать версию").performClick()
        ui.onNodeWithText("Версия 1").performClick()
        ui.runOnIdle { assertEquals(listOf(b.id, a.id), played) }
    }

    @Test fun singleFileAndSeriesStartWithoutDialog() {
        state.value = state.value.copy(content = film.copy(seasons = listOf(SeasonDto(episodes = listOf(a)))))
        show()
        ui.onNodeWithText("Смотреть").performClick()
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle {
            state.value = state.value.copy(content = film.copy(contentType = "series"), playTarget = b, playLabel = "Смотреть S1E1")
        }
        ui.onNodeWithText("Смотреть S1E1").performClick()
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(a.id, b.id), played) }
    }

    @Test fun longListScrollsAndRefreshingToOneFileDoesNotStartIt() {
        val many = (1..24).map { a.copy(id = it, translation = "Очень длинный перевод ".repeat(12)) }
        state.value = state.value.copy(content = film.copy(seasons = listOf(SeasonDto(episodes = many))), playTarget = many.first())
        show()
        ui.onNodeWithText("Смотреть").performClick()
        ui.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog())).performScrollToIndex(23)
        ui.onNodeWithText("Версия 24").assertIsDisplayed().performClick()
        ui.onNodeWithText("Смотреть").performClick()
        ui.runOnIdle {
            state.value = state.value.copy(content = film.copy(seasons = listOf(SeasonDto(episodes = listOf(a)))), playTarget = a)
        }
        ui.onNode(isDialog()).assertDoesNotExist()
        ui.runOnIdle {
            assertEquals(listOf(24), played)
            state.value = state.value.copy(content = film)
        }
        ui.onNode(isDialog()).assertDoesNotExist()
    }
}
