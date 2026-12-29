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
    private var selected by mutableStateOf(AiModel.ULTRA)
    private var enabled by mutableStateOf(true)
    private var saved = ""
    private var checks = 0
    private val repo = object : AiReviews {
        override suspend fun hasKey(provider: AiProvider) = saved.isNotEmpty()
        override suspend fun checkKey(model: AiModel) { checks++ }
        override suspend fun configure(key: String, model: AiModel) {
            if (key == "bad") throw AiReviewError("Ключ отклонён", true)
            saved = key
        }
        override suspend fun models(provider: AiProvider) = AiModel.entries.filter { it.provider == provider }.map { AiModelInfo(it) }
        override suspend fun summary(content: ContentDto, refresh: Boolean, model: AiModel, stage: (AiStage) -> Unit): AiSummary =
            error("Settings must not request reviews")
    }

    private fun open() {
        compose.setContent { CityLinkTheme { AiSettingsEntry(repo, enabled, selected, { selected = it }) { enabled = it } } }
        compose.onNodeWithText("Настроить GigaChat").performClick()
        compose.waitForIdle()
    }

    @Test fun choosesDefaultWithoutCheckingOrOverwritingCredentials() {
        saved = "existing"
        open()
        compose.onNodeWithText("Проверить").performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithText(AiModel.ULTRA.label).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("✓ 3 Ultra").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithText("Сбер").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Cloud.ru").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("4 708B").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText(AiModel.FOUR.label).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(AiModel.FOUR, selected)
            assertEquals("existing", saved)
            assertEquals(0, checks)
        }
        compose.onNodeWithText("Заменить").performClick()
        compose.onNodeWithText("Key Secret").assertIsDisplayed()
    }

    @Test fun paidModelsRequireExplicitChoiceAndCanBeCancelled() {
        open()
        compose.onNodeWithText(AiModel.ULTRA.label).performClick()
        compose.onNodeWithText("Cloud.ru").performClick()
        compose.onNodeWithText("4 37B").performClick()
        compose.onNodeWithText("могут быть платными", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Назад").assertIsFocused().performClick()
        compose.runOnIdle { assertEquals(AiModel.ULTRA, selected) }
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
