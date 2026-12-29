package tv.citylink.app.ui.phone

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.camera.Camera
import tv.citylink.app.camera.CameraListState
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiProvider
import tv.citylink.app.data.AiReviews
import tv.citylink.app.data.WatchList
import tv.citylink.app.data.WatchLists
import tv.citylink.app.tv.TvChannel
import tv.citylink.app.tv.TvProgramme
import tv.citylink.app.tv.TvSchedule
import tv.citylink.app.ui.cameras.CameraGridState
import tv.citylink.app.ui.cameras.CameraTile
import tv.citylink.app.ui.cameras.PhoneCameraGrid
import tv.citylink.app.ui.lists.WatchListPane
import tv.citylink.app.ui.settings.AiModelPicker
import tv.citylink.app.ui.settings.Choice
import tv.citylink.app.ui.theme.CityLinkTheme
import tv.citylink.app.ui.tv.PhoneChannelRow
import tv.citylink.app.update.Release
import tv.citylink.app.update.ReleaseDialog
import tv.citylink.app.update.ReleaseState
import java.time.Instant

class PhoneExtrasUiTest {
    @get:Rule val ui = createComposeRule()

    private fun phone(body: @Composable () -> Unit) {
        ui.setContent {
            CompositionLocalProvider(LocalPhone provides true) {
                CityLinkTheme { Column(Modifier.width(360.dp)) { body() } }
            }
        }
    }

    @Test fun inspectGuideWithoutPlayingThenTapToOpen() {
        val channel = TvChannel("Канал", "Спорт", "unused")
        val schedule = TvSchedule(
            TvProgramme(10, 100, "Игра", "Трансляция"),
            TvProgramme(100, 150, "Итоги", null),
        )
        var play = 0
        phone {
            var expanded by remember { mutableStateOf(false) }
            PhoneChannelRow(channel, emptySet(), schedule, Instant.ofEpochSecond(60), false, expanded,
                onExpand = { expanded = !expanded }, onPlay = { play++ })
        }
        ui.onNodeWithContentDescription("Программа канала Канал").performTouchInput { click() }
        ui.onNodeWithText("Итоги", substring = true).assertIsDisplayed()
        ui.runOnIdle { assertEquals(0, play) }
        ui.onNodeWithText("Канал").performTouchInput { click() }
        ui.runOnIdle { assertEquals(1, play) }
    }

    @Test fun cameraGridScrollsPastFirstPageAndOffersRetryWithoutRemote() {
        val all = (1..22).map { CameraTile(Camera("$it", "Камера $it"), it, it == 3) }
        var state by mutableStateOf(CameraGridState(CameraListState.Offline))
        var opened = ""
        var saved = ""
        phone {
            PhoneCameraGrid(state, { state = state.copy(favoritesOnly = it) }, { opened = it.id },
                { saved = it }, { state = CameraGridState(CameraListState.Ready(all.map { it.camera }), all) })
        }
        ui.onNodeWithText("Повторить").performTouchInput { click() }
        ui.onNodeWithText("Камера 1").performTouchInput { longClick() }
        ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Камера 1"))).performScrollToIndex(21)
        ui.onNodeWithText("Камера 22").assertIsDisplayed().performTouchInput { click() }
        ui.runOnIdle {
            assertEquals("1", saved)
            assertEquals("22", opened)
        }
    }

    @Test fun failedListsLoadCanBeRetriedByTouch() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
        val actual = app.container.backend.watchLists ?: return
        var attempts = 0
        val lists = object : WatchLists by actual {
            override suspend fun lists(): List<WatchList> {
                if (++attempts == 1) throw java.io.IOException()
                return listOf(WatchList(1, "Доступный список", emptyList()))
            }
        }
        phone { WatchListPane(lists, null, onEpisode = {}, onOpen = {}) }
        ui.onNodeWithText("Повторить").assertIsDisplayed().assertWidthIsAtLeast(48.dp).performTouchInput { click() }
        ui.onNodeWithText("Доступный список").assertIsDisplayed()
        ui.onNodeWithText("Не удалось", substring = true).assertDoesNotExist()
        ui.runOnIdle { assertEquals(2, attempts) }
    }

    @Test fun listsShowOneLevelAtATimeAndReturnByTouch() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
        val actual = app.container.backend.watchLists ?: return
        val lists = object : WatchLists by actual {
            override suspend fun lists() = listOf(WatchList(1, "Выходные", emptyList()), WatchList(2, "В отпуск", emptyList()))
        }
        phone { WatchListPane(lists, null, onEpisode = {}, onOpen = {}) }
        ui.waitUntil(3000) { ui.onAllNodesWithText("В отпуск").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("В отпуск").performTouchInput { click() }
        ui.onNodeWithText("Выходные").assertDoesNotExist()
        ui.onNodeWithText("Переименовать").assertIsDisplayed()
        ui.onNodeWithContentDescription("Все списки").performTouchInput { click() }
        ui.onNodeWithText("Выходные").assertIsDisplayed()
    }

    @Test fun paidModelWarningCanBeDismissedWithoutSelection() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
        val actual = app.container.backend.aiReviews ?: return
        val ai = object : AiReviews by actual {
            override suspend fun hasKey(provider: AiProvider) = false
            override suspend fun models(provider: AiProvider) = error("No network in this test")
        }
        var selected: AiModel? = null
        phone { AiModelPicker(ai, AiModel.ULTRA, "Модель", {}) { selected = it } }
        ui.onNodeWithText("Cloud.ru").performTouchInput { click() }
        ui.onNodeWithText("4 37B").performScrollTo().performTouchInput { click() }
        ui.onNodeWithText("могут быть платными", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Назад").performTouchInput { click() }
        ui.runOnIdle { assertNull(selected) }
    }

    @Test fun updateRemainsOptionalWithLongNotes() {
        var later = false
        val release = Release("1.2.3", "Описание изменений ".repeat(80), 125000000, "")
        phone {
            ReleaseDialog(ReleaseState.Offer(release, ready = true), { later = true }, needsPermission = true) {
                fail("Установка без явного выбора")
            }
        }
        ui.onNodeWithText("Установить").assertIsDisplayed()
        ui.onNodeWithText("Позже").assertIsDisplayed().performTouchInput { click() }
        ui.runOnIdle { assertTrue(later) }
    }

    @Test fun lastSettingChoiceFitsOnNarrowScreen() {
        var selected = 1
        phone {
            Choice("Сохранение прогресса", "Как часто плеер сохраняет позицию",
                listOf(1, 3, 5, 10, 15).map { it to "$it с" }, selected) { selected = it }
        }
        ui.onNodeWithText("15 с").assertIsDisplayed().performTouchInput { click() }
        ui.runOnIdle { assertEquals(15, selected) }
    }
}
