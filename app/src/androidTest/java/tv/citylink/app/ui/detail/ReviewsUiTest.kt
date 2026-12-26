package tv.citylink.app.ui.detail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tv.citylink.app.data.Review
import tv.citylink.app.data.ReviewState
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ReviewsUiTest {
    @get:Rule val compose = createComposeRule()
    private val rows = (1L..30L).map {
        Review(it, "Автор $it", null, "23 декабря 2026 г.", if (it == 2L) "Очень длинный отзыв.\n".repeat(75) else "Отзыв $it")
    }
    private var data by mutableStateOf(ReviewState(43, 111, items = rows, next = 55))
    private var requests = 0

    private fun open() {
        compose.setContent {
            CityLinkTheme {
                var opened by remember { mutableStateOf(false) }
                ReviewsButton(data.count, { opened = true })
                if (opened) ReviewsDialog(
                    ContentDto(title = "Сериал", contentType = "series"),
                    null, data, onMore = { requests++ }, onDismiss = { opened = false },
                )
            }
        }
        compose.onNodeWithText("Отзывы").performClick()
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onNode(isDialog()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun panelChangesSizeAndKeepsCurrentReview() {
        open()
        compose.onNodeWithText("Автор 1").assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithText("Автор 2").assertIsFocused()
        press(Key.DirectionRight)
        compose.onNodeWithContentDescription("Свернуть в панель").assertExists()
        compose.onNodeWithText("Автор 2").assertIsFocused()
        compose.onNodeWithText("Читать целиком").assertExists()
        press(Key.DirectionCenter)
        compose.onNodeWithText("Свернуть").assertExists()
        press(Key.DirectionDown)
        compose.onNodeWithText("Автор 2").assertIsFocused()
        press(Key.DirectionCenter)
        press(Key.DirectionLeft)
        compose.onNodeWithText("Автор 2").assertIsFocused()
        press(Key.DirectionLeft)
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.onNodeWithText("Отзывы").assertExists()
    }

    @Test fun loadingErrorEmptyAndRetryStayInsidePanel() {
        data = ReviewState(null, null, loading = true)
        open()
        compose.onNodeWithText("Загружаем отзывы…").assertExists()
        compose.runOnIdle { data = data.copy(loading = false, error = "Сервер недоступен") }
        compose.onNodeWithText("Повторить").assertIsFocused()
        press(Key.DirectionCenter)
        compose.runOnIdle {
            assertEquals(1, requests)
            data = ReviewState(0, 0)
        }
        compose.onNodeWithText("Пока нет отзывов").assertExists()
        compose.onNodeWithContentDescription("Закрыть отзывы").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test fun paginatesOnlyNearEndAndKeepsFocus() {
        open()
        compose.runOnIdle { assertEquals(0, requests) }
        repeat(27) { press(Key.DirectionDown) }
        compose.runOnIdle {
            assertEquals(1, requests)
            data = data.copy(items = rows + rows.take(13).map { it.copy(id = it.id + 30, author = "Другой") }, next = null)
        }
        compose.onNodeWithText("Автор 28").assertIsFocused()
        press(Key.DirectionRight)
        compose.onNodeWithText("Автор 28").assertIsFocused()
    }
}
