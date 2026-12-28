package tv.citylink.app.ui.detail

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AiReviewsUiTest {
    @get:Rule val compose = createComposeRule()

    private val content = ContentDto(id = 1, title = "Тёмная материя", year = 2024, contentType = "series")
    private val summary = AiSummary(
        "Тревога нарастает даже в тихих семейных сценах. Актёрам хватает пауз и взглядов, чтобы в знакомой обстановке стало неуютно.",
        "Кому-то хочется быстрее получить ответы. Если вам интересно, как герои реагируют на перемены, неспешное начало вряд ли помешает.",
        7, listOf("MyShows", "Metacritic"),
    )
    private val requests = mutableListOf<Boolean>()
    private var reply: suspend () -> AiSummary = { summary }

    private fun open() {
        val repo = object : AiReviews {
            override suspend fun hasKey() = true
            override suspend fun checkKey() {}
            override suspend fun configure(key: String) {}
            override suspend fun summary(content: ContentDto, refresh: Boolean, stage: (AiStage) -> Unit): AiSummary {
                requests.add(refresh)
                stage(AiStage.WRITING)
                return reply()
            }
        }
        compose.setContent {
            CityLinkTheme {
                var visible by remember { mutableStateOf(false) }
                Row {
                    ReviewsButton(6, {})
                    AiButton({ visible = true })
                }
                if (visible) AiReviewsDialog(content, repo) { visible = false }
            }
        }
        compose.onNodeWithText("Отзывы").assertExists()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        compose.onNodeWithText("AI").performClick()
        compose.waitForIdle()
    }

    @Test fun readsBothParagraphsRefreshesAndCloses() {
        open()
        compose.onNodeWithText("Тёмная материя · 2024").assertIsDisplayed()
        compose.onNodeWithText(summary.impression).assertIsDisplayed()
        compose.onNodeWithText(summary.choice).assertIsDisplayed()
        compose.onNodeWithText("MyShows, Metacritic", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть AI").assertIsFocused()
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(false, true), requests) }
        compose.onNodeWithContentDescription("Закрыть AI").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test fun retryAndCancel() {
        reply = { throw AiReviewError("Пока мало мнений") }
        open()
        compose.onNodeWithText("Пока мало мнений").assertIsDisplayed()
        compose.onNodeWithContentDescription("Повторить").assertIsFocused()
        var cancelled = false
        reply = { try { awaitCancellation() } finally { cancelled = true } }
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("Сопоставляем мнения…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть AI").performClick()
        compose.runOnIdle { assertTrue(cancelled) }
    }

    @Test fun unconfiguredHasPrivateSetup() {
        reply = { throw AiReviewError("Нужен ключ", true) }
        open()
        compose.onNodeWithText("Нужен ключ").assertIsDisplayed()
        compose.onNodeWithText("Из файла").assertIsFocused()
        compose.onNodeWithText("Сохранить").performClick()
        compose.onNodeWithText("Сначала укажите ключ.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть AI").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
    }
}
