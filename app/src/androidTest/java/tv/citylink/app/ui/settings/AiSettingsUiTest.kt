package tv.citylink.app.ui.settings

import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tv.citylink.app.data.*
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.player.isUgoosX4q
import tv.citylink.app.ui.components.isTelevisionDevice
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AiSettingsUiTest {
    @get:Rule val compose = createComposeRule()
    private var selected by mutableStateOf(AiModel.ULTRA)
    private var enabled by mutableStateOf(true)
    private var saved = ""
    private var checks = 0
    private var transfer: AiKeyTransfer? = null
    private val repo = object : AiReviews {
        override val keyTransfer get() = transfer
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

    private fun session() = AiKeyTransferState(
        "http://192.168.199.201:65535", Array(33) { BooleanArray(33) }, "012345",
        SystemClock.elapsedRealtime() + 300_000,
    )

    @Test fun tvOpensOnlyWhenEditingAndShowsAddressDirectlyUnderQr() {
        assumeTrue(InstrumentationRegistry.getInstrumentation().targetContext.isTelevisionDevice() || isUgoosX4q())
        val submit = CompletableDeferred<Unit>()
        val checked = CompletableDeferred<Unit>()
        val requests = mutableListOf<AiModel>()
        selected = AiModel.FOUR
        val state = session()
        transfer = AiKeyTransfer { model, show ->
            requests += model
            show(state)
            submit.await()
            show(state.copy(phase = AiKeyPhase.CHECKING))
            checked.await()
            saved = "received"
        }
        open()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        compose.onNodeWithText("Добавить ключ").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText(AiModel.FOUR.label).assertIsDisplayed()
        compose.onNodeWithText("Ввести на ТВ").assertIsFocused()
        compose.onNodeWithText("012 345").assertIsDisplayed()
        compose.onNodeWithText("Не закрывайте это окно до завершения настройки.").assertIsDisplayed()
        compose.onNodeWithText("Новый код").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        val qr = compose.onNodeWithContentDescription("QR-код для настройки ключа").assertIsDisplayed()
        val address = compose.onNodeWithText(state.url).assertIsDisplayed()
        val layout = mutableListOf<TextLayoutResult>()
        address.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertFalse(layout.single().hasVisualOverflow)
        assertTrue(qr.fetchSemanticsNode().boundsInRoot.bottom <= address.fetchSemanticsNode().boundsInRoot.top)
        submit.complete(Unit)
        compose.onNodeWithText("Ключ получен. Проверяем доступ…").assertIsDisplayed()
        compose.onNodeWithText("Не закрывайте это окно до завершения настройки.").assertIsDisplayed()
        compose.onNodeWithText("Новый код").assertDoesNotExist()
        compose.onNodeWithText("Назад").assertIsFocused()
        compose.onNodeWithText(state.url).assertDoesNotExist()
        checked.complete(Unit)
        compose.onNodeWithText("Ключ проверен и сохранён").assertIsDisplayed()
        compose.onNodeWithText("Проверить").assertIsFocused()
        compose.runOnIdle { assertEquals(listOf(AiModel.FOUR), requests); assertEquals("received", saved) }
    }

    @Test fun browserFeedbackHidesCodesSupportsRetryAndCanIssueAFreshSession() {
        val state = session()
        lateinit var update: (AiKeyTransferState) -> Unit
        var starts = 0
        var stops = 0
        val receiver = AiKeyTransfer { _, show ->
            update = show
            show(if (++starts == 1) state else state.copy(code = "105296"))
            try { awaitCancellation() } finally { stops++ }
        }
        compose.setContent {
            CityLinkTheme {
                AiKeyTransferPanel(receiver, AiModel.ULTRA, "Добавить ключ", null, {}, {}, { fail() })
            }
        }
        fun display(phase: AiKeyPhase, problem: String? = null) {
            compose.runOnIdle { update(state.copy(phase = phase, problem = problem)) }
            compose.onNodeWithText("Не закрывайте это окно до завершения настройки.").assertIsDisplayed()
            compose.onNodeWithText("012 345").assertDoesNotExist()
            compose.onNodeWithText(state.url).assertDoesNotExist()
            compose.onNodeWithContentDescription("QR-код для настройки ключа").assertDoesNotExist()
        }
        compose.onNodeWithText("012 345").assertIsDisplayed()
        display(AiKeyPhase.CONNECTED)
        compose.onNodeWithText("Браузер подключён").assertIsDisplayed()
        compose.onNodeWithText("Вставьте ключ в браузере", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Новый код").assertIsDisplayed()
        display(AiKeyPhase.CHECKING)
        compose.onNodeWithText("Ключ получен. Проверяем доступ…").assertIsDisplayed()
        compose.onNodeWithText("Новый код").assertDoesNotExist()
        display(AiKeyPhase.CONNECTED, "Сервис отклонил ключ")
        compose.onNodeWithText("Сервис отклонил ключ").assertIsDisplayed()
        compose.onNodeWithText("повторите попытку", substring = true).assertIsDisplayed()
        display(AiKeyPhase.DISCONNECTED)
        compose.onNodeWithText("Связь с браузером потеряна").assertIsDisplayed()
        compose.onNodeWithText("Вернитесь на ту же страницу", substring = true).assertIsDisplayed()
        display(AiKeyPhase.CONNECTED)
        compose.onNodeWithText("Браузер подключён").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, starts) }
        compose.onNodeWithText("Ввести на ТВ").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Новый код").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("105 296").assertIsDisplayed()
        compose.onNodeWithText("Ввести на ТВ").assertIsFocused()
        compose.runOnIdle { assertEquals(2, starts); assertEquals(1, stops) }
    }

    @Test fun tvManualEntryAndBackBothStopWaitingForWebInput() {
        assumeTrue(InstrumentationRegistry.getInstrumentation().targetContext.isTelevisionDevice() || isUgoosX4q())
        saved = "existing"
        var stopped = 0
        transfer = AiKeyTransfer { _, show ->
            show(session())
            try { awaitCancellation() } finally { stopped++ }
        }
        open()
        compose.onNodeWithText("Заменить").performClick()
        compose.onNodeWithText("Заменить ключ").assertIsDisplayed()
        compose.onNodeWithText("Ввести на ТВ").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText("Из файла").assertIsFocused()
        compose.onNodeWithText("Authorization key").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, stopped) }
        compose.onNodeWithText("К QR-коду").performClick()
        compose.onNodeWithText("012 345").assertIsDisplayed()
        compose.onNodeWithText("Назад").performClick()
        compose.onNodeWithText("Проверить").assertIsFocused()
        compose.runOnIdle { assertEquals(2, stopped); assertEquals("existing", saved) }
    }

    @Test fun failedTransferCanRestartAndDoesNotSurviveBackgrounding() {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        var attempts = 0
        var stopped = 0
        val receiver = AiKeyTransfer { _, show ->
            if (++attempts == 1) throw AiReviewError("Срок действия ссылки истёк.")
            show(session())
            try { awaitCancellation() } finally { stopped++ }
        }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                CityLinkTheme {
                    AiKeyTransferPanel(receiver, AiModel.ULTRA, "Добавить ключ", null, {}, {}, { fail() })
                }
            }
        }
        compose.onNodeWithText("Срок действия ссылки истёк.").assertIsDisplayed()
        compose.onNodeWithText("Обновить код").assertIsFocused().performClick()
        compose.onNodeWithText("012 345").assertIsDisplayed()
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        compose.onNodeWithText("012 345").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, stopped)
            owner.lifecycle.currentState = Lifecycle.State.STARTED
        }
        compose.onNodeWithText("012 345").assertIsDisplayed()
        compose.runOnIdle { assertEquals(3, attempts) }
    }

    @Test fun phoneKeepsLocalInputEvenWhenTransferAvailable() {
        transfer = AiKeyTransfer { _, _ -> fail("Phone opened a remote session") }
        compose.setContent {
            CompositionLocalProvider(LocalPhone provides true) {
                CityLinkTheme { AiKeySetup(repo, AiModel.ULTRA, replacing = false) {} }
            }
        }
        compose.onNodeWithText("Ввести на ТВ").assertDoesNotExist()
        compose.onNodeWithText("К QR-коду").assertDoesNotExist()
        compose.onNodeWithText("Authorization key").assertIsDisplayed()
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
