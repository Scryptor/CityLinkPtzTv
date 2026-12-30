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
import androidx.test.platform.app.InstrumentationRegistry
import tv.citylink.app.App
import tv.citylink.app.data.*
import tv.citylink.app.ui.phone.LocalPhone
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
        ui.onNodeWithText("Сезон 1 из 2").performTouchInput { click() }
        ui.onNodeWithText("Сезон 2").performTouchInput { click() }
        ui.onNodeWithText("Серия 2").performScrollTo().performTouchInput { click() }
        ui.onNodeWithText("Заставка и титры").performScrollTo().performTouchInput { click() }
        ui.runOnIdle { assertEquals(22, played); assertEquals(2, edited) }
    }

    @Test fun twelveSeasonsAndLongCaptionsKeepTheRightFileTappable() {
        val long = "Очень длинное название ".repeat(30)
        val seasons = (1..12).map { s ->
            SeasonDto(id = s, seasonNum = s, episodes = listOf(
                EpisodeDto(id = s, seasonNum = s, episodeNum = 0, sourceTitle = long,
                    translation = long, durationSec = 3600)))
        } + SeasonDto(id = 13, title = "Неудавшиеся дубли и доп. материалы", episodes = listOf(
            EpisodeDto(id = 20, sourceTitle = "Интервью"), EpisodeDto(id = 21, sourceTitle = "Съёмки")))
        val card = ContentDto(contentType = "series", seasons = seasons)
        var played = 0
        ui.setContent {
            var season by remember { mutableIntStateOf(0) }
            CityLinkTheme {
                LazyColumn(Modifier.width(320.dp)) {
                    phoneEpisodes(card, season, null, { season = it }, null) { played = it.id }
                }
            }
        }
        ui.onNodeWithText("Сезон 1 из 12").performClick()
        ui.onNode(hasScrollToIndexAction() and isDialog().not() and hasAnyAncestor(isDialog()))
            .performScrollToIndex(11)
        ui.onNodeWithText("Сезон 12").performClick()
        val caption = ui.onNodeWithText("Серия 0 — Очень", substring = true, useUnmergedTree = true)
        val lines = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        caption.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(lines) }
        assertEquals(2, lines.single().lineCount)
        assertEquals(true, lines.single().isLineEllipsized(1))
        ui.onNodeWithText("Серия 0 — Очень", substring = true).performClick()
        ui.runOnIdle { assertEquals(12, played) }
        ui.onNodeWithText("Сезон 12 из 12").performClick()
        ui.onNodeWithText("Неудавшиеся дубли", substring = true).performScrollTo().performClick()
        ui.onNodeWithText("Съёмки").performClick()
        ui.runOnIdle { assertEquals(21, played) }
    }

    @Test fun equalIntroBoundsAreRejectedUnlessBothAreZero() {
        var saved: List<Int>? = null
        ui.setContent {
            CityLinkTheme {
                PhoneSkipEditor(SeasonDto(id = 1), { a, b, c -> saved = listOf(a, b, c) }, {})
            }
        }
        val start = ui.onNodeWithContentDescription("Начало заставки, сек.")
        val end = ui.onNodeWithContentDescription("Конец заставки, сек.")
        start.performTextReplacement("30")
        end.performTextReplacement("30")
        ui.onNodeWithText("Сохранить").assertDoesNotExist()
        ui.onNodeWithText("Конец заставки должен", substring = true).assertExists()
        end.performTextReplacement("31")
        ui.onNodeWithText("Сохранить").performScrollTo().performTouchInput { click() }
        ui.runOnIdle { assertEquals(listOf(30, 31, 0), saved) }
        start.performTextReplacement("0")
        end.performTextReplacement("0")
        ui.onNodeWithText("Сохранить").performScrollTo().performTouchInput { click() }
        ui.runOnIdle { assertEquals(listOf(0, 0, 0), saved) }
    }

    @Test fun cloudEditorNamesTheProviderBeforeAcceptingAKey() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
        val actual = app.container.backend.aiReviews ?: return
        val ai = object : AiReviews by actual {
            override suspend fun summary(content: ContentDto, refresh: Boolean, model: AiModel,
                stage: (AiStage) -> Unit) = AiSummary(listOf("Тестовый обзор"), 1, emptyList())
        }
        ui.setContent {
            CompositionLocalProvider(LocalPhone provides true) {
                CityLinkTheme { AiReviewsDialog(ContentDto(id = 1), ai, AiModel.FOUR) {} }
            }
        }
        ui.onNodeWithContentDescription("Ключ Cloud.ru").assertIsDisplayed().performClick()
        ui.onNodeWithText("Cloud.ru").assertIsDisplayed()
        ui.onNodeWithText("Key Secret").assertExists()
    }

    @Test fun movieVersionsHaveTheirOwnPlayAction() {
        val card = ContentDto(contentType = "film", seasons = listOf(SeasonDto(id = 1,
            episodes = listOf(EpisodeDto(id = 101), EpisodeDto(id = 102)))))
        var played = 0
        ui.setContent {
            CityLinkTheme {
                LazyColumn(Modifier.width(360.dp)) {
                    phoneEpisodes(card, 0, card.seasons.first().episodes[0], {}, {}, { played = it.id })
                }
            }
        }
        ui.onNodeWithText("Версия 1").assert(hasContentDescription("Выбранная версия"))
        ui.onNodeWithText("Версия 2").assert(hasContentDescription("Выбранная версия").not()).performTouchInput { click() }
        ui.onNodeWithText("Заставка и титры").assertDoesNotExist()
        ui.runOnIdle { assertEquals(102, played) }
    }
}
