package tv.citylink.app.ui.detail

import android.os.SystemClock
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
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
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AiReviewsUiTest {
    @get:Rule val compose = createComposeRule()

    private val content = ContentDto(id = 1, title = "Тёмная материя", year = 2024, contentType = "series")
    private val summary = AiSummary(
        listOf(
            "Физик из Чикаго оказывается в другой версии своей жизни и ищет дорогу домой.",
            "Один актёр играет несколько версий героя. По его жестам пытаешься угадать, кто перед тобой.",
            "Для просмотра фоном сериал не годится. Стоит отвлечься, и уже легко перепутать миры.",
        ),
        7, listOf("MyShows", "Metacritic"),
    )
    private val models = mutableListOf<AiModel>()
    private val requests = mutableListOf<Boolean>()
    private var reply: suspend () -> AiSummary = { summary }

    private fun open(pending: AiStage = AiStage.WRITING, transfer: AiKeyTransfer? = null) {
        val repo = object : AiReviews {
            override val keyTransfer = transfer
            override suspend fun hasKey(provider: AiProvider) = true
            override suspend fun checkKey(model: AiModel) {}
            override suspend fun configure(key: String, model: AiModel) {}
            override suspend fun models(provider: AiProvider) = AiModel.entries.filter { it.provider == provider }.map { AiModelInfo(it) }
            override suspend fun summary(content: ContentDto, refresh: Boolean, model: AiModel, stage: (AiStage) -> Unit): AiSummary {
                models.add(model)
                requests.add(refresh)
                stage(pending)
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

    @Test fun switchesOnceAndUsesCacheWhenReturning() {
        open()
        compose.onNodeWithText("3 Ultra ▾").performClick()
        compose.onNodeWithText("Cloud.ru").performClick()
        compose.onNodeWithText("4 708B").performClick()
        compose.onNodeWithText("4 708B ▾").performClick()
        compose.onNodeWithText("Сбер").performClick()
        compose.onNodeWithText("3 Ultra").performClick()
        compose.runOnIdle {
            assertEquals(listOf(AiModel.ULTRA, AiModel.FOUR, AiModel.ULTRA), models)
            assertEquals(listOf(false, false, false), requests)
        }
        compose.onNodeWithContentDescription("Закрыть AI").performClick()
    }

    @Test fun longPressDoesNotStartDefaultRequest() {
        var clicks = 0
        var picks = 0
        val focus = FocusRequester()
        compose.setContent { CityLinkTheme { AiButton({ clicks++ }, Modifier.focusRequester(focus), onChoose = { picks++ }) } }
        val button = compose.onNodeWithText("AI")
        button.performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(0, clicks); assertEquals(1, picks) }
        compose.runOnIdle { focus.requestFocus() }
        button.assertIsFocused().performKeyInput { keyDown(Key.DirectionCenter); advanceEventTime(950); keyUp(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(0, clicks); assertEquals(2, picks) }
    }

    @Test fun readsOverviewRefreshesAndCloses() {
        open()
        compose.onNodeWithText("Тёмная материя · 2024").assertIsDisplayed()
        compose.onNodeWithText("Стоит ли смотреть?").assertIsDisplayed()
        summary.paragraphs.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("MyShows, Metacritic", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть AI").assertIsFocused()
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionLeft); pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(listOf(false, true), requests) }
        compose.onNodeWithContentDescription("Закрыть AI").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test fun scrollsThroughFourParagraphsWithRemoteAndResetsOnRefresh() {
        // Длинные строки нарочно занимают несколько экранов даже на большом эмуляторе.
        val long = (1..4).map { n -> "Абзац $n. " + summary.paragraphs[n % 3].repeat(7) }
        reply = { summary.copy(paragraphs = long) }
        open()
        compose.onNodeWithText(long.first()).assertIsDisplayed()
        compose.onNodeWithText("↓ Дальше").assertIsDisplayed()
        compose.onNodeWithText(long.last()).assertIsNotDisplayed()
        fun press(key: Key) {
            compose.onNode(isDialog()).performKeyInput { pressKey(key) }
            compose.waitForIdle()
        }
        repeat(16) {
            if (compose.onAllNodesWithText("↓ Дальше").fetchSemanticsNodes().isNotEmpty()) press(Key.DirectionDown)
        }
        compose.onNodeWithText(long.last()).assertIsDisplayed()
        compose.onNodeWithText("↑ Выше").assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть AI").assertIsFocused()
        press(Key.DirectionUp)
        compose.onNodeWithText("↓ Дальше").assertIsDisplayed()
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        compose.onNodeWithText(long.first()).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(false, true), requests) }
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

    @Test fun closeDuringAutomaticRetryCancelsThePendingReview() {
        var cancelled = false
        reply = { try { awaitCancellation() } finally { cancelled = true } }
        open(AiStage.RETRYING)
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNode(isDialog()).assertDoesNotExist()
        compose.runOnIdle { assertTrue(cancelled) }
    }

    @Test fun anotherSampleShowsProgressAndLeavesManualRetryAvailableAfterRefusal() {
        val pending = CompletableDeferred<AiSummary>()
        reply = { pending.await() }
        open(AiStage.RETRYING)
        compose.onNodeWithText("Готовим обзор по другим отзывам…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Повторить").assertDoesNotExist()
        compose.onNodeWithContentDescription("Закрыть AI").assertIsFocused()

        val message = "Фильтр GigaChat отклонил обе подборки отзывов. Обзор пока недоступен."
        pending.completeExceptionally(AiReviewError(message))
        compose.waitForIdle()
        compose.onNodeWithText(message).assertIsDisplayed()
        compose.onNodeWithContentDescription("Повторить").assertIsFocused()
        reply = { summary }
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText(summary.paragraphs.first()).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(false, true), requests) }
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

    @Test fun tvModelPickerStopsOldSessionAndNewKeyRetriesTheRightReview() {
        assumeTrue(InstrumentationRegistry.getInstrumentation().targetContext.isTelevisionDevice() || isUgoosX4q())
        val started = mutableListOf<AiModel>()
        var stopped = 0
        val finish = CompletableDeferred<Unit>()
        reply = { throw AiReviewError("Нужен ключ", true) }
        open(transfer = AiKeyTransfer { model, show ->
            started += model
            show(AiKeyTransferState("http://192.168.1.10:12345", Array(33) { BooleanArray(33) },
                "123456", SystemClock.elapsedRealtime() + 300_000))
            try { finish.await() } finally { stopped++ }
        })
        compose.onNodeWithText("123 456").assertIsDisplayed()
        compose.onNodeWithText("Не закрывайте это окно до завершения настройки.").assertIsDisplayed()
        compose.onNodeWithText("3 Ultra ▾").performClick()
        compose.runOnIdle { assertEquals(1, stopped) }
        compose.onNodeWithText("Cloud.ru").performClick()
        compose.onNodeWithText("4 708B").performClick()
        compose.onNodeWithText("123 456").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(AiModel.ULTRA, AiModel.FOUR), started)
            reply = { summary }
            finish.complete(Unit)
        }
        compose.onNodeWithText(summary.paragraphs.first()).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(AiModel.ULTRA, AiModel.FOUR, AiModel.FOUR), models) }
    }
}
