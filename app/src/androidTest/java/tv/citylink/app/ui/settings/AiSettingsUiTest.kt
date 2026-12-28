package tv.citylink.app.ui.settings

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AiSettingsUiTest {
    @get:Rule val compose = createComposeRule()
    private var enabled by mutableStateOf(true)
    private var saved = ""
    private var checks = 0
    private val repo = object : AiReviews {
        override suspend fun hasKey() = saved.isNotEmpty()
        override suspend fun checkKey() { checks++ }
        override suspend fun configure(key: String) {
            if (key == "bad") throw AiReviewError("Ключ отклонён", true)
            saved = key
        }
        override suspend fun summary(content: ContentDto, refresh: Boolean, stage: (AiStage) -> Unit): AiSummary =
            error("Settings must not request reviews")
    }

    private fun open() {
        compose.setContent { CityLinkTheme { AiSettingsEntry(repo, enabled) { enabled = it } } }
        compose.onNodeWithText("Настроить GigaChat").performClick()
        compose.waitForIdle()
    }

    @Test fun addsKeyAndChecksOnlyOnRequest() {
        open()
        compose.onNodeWithText("Добавить ключ").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("Из файла").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Вставить").assertIsFocused()
        compose.onNode(hasSetTextAction()).performTextInput("example")
        compose.onNodeWithText("Сохранить").performClick()
        compose.onNodeWithText("Ключ проверен и сохранён").assertIsDisplayed()
        compose.runOnIdle { assertEquals("example", saved); assertEquals(0, checks) }
        compose.onNodeWithText("Проверить").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("GigaChat принял ключ").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, checks) }
        compose.onNodeWithText("Готово").performClick()
        compose.onNodeWithText("Настроить GigaChat").assertIsFocused()
    }

    @Test fun hidesButtonAndConfirmsRemovalSeparately() {
        saved = "existing"
        open()
        compose.onNodeWithText("Проверить").assertIsFocused()
        compose.onNodeWithText("Выкл").performClick()
        compose.runOnIdle { assertFalse(enabled); assertEquals("existing", saved); assertEquals(0, checks) }
        compose.onNodeWithText("Удалить ключ").performClick()
        compose.onNodeWithText("Отмена").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals("existing", saved) }
        compose.onNodeWithText("Удалить ключ").performClick()
        compose.onNodeWithText("Отмена").performKeyInput { pressKey(Key.DirectionRight); pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("Ключ удалён с устройства").assertIsDisplayed()
        compose.onNodeWithText("Добавить ключ").assertIsFocused()
        compose.runOnIdle { assertEquals("", saved); assertFalse(enabled) }
    }

    @Test fun replacementNeverPrefillsOldKeyAndCanBeCancelledAfterFailure() {
        saved = "existing"
        open()
        compose.onNodeWithText("Заменить").performClick()
        compose.onNodeWithText("Authorization key").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("bad")
        compose.onNodeWithText("Сохранить").performClick()
        compose.onNodeWithText("Ключ отклонён").assertIsDisplayed()
        compose.onNodeWithText("Назад").performClick()
        compose.onNodeWithText("Проверить").assertIsFocused()
        compose.runOnIdle { assertEquals("existing", saved) }
    }
}
