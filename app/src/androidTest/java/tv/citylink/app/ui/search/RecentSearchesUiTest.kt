package tv.citylink.app.ui.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tv.citylink.app.data.RecentSearch
import tv.citylink.app.data.api.dto.WatchProgressDto
import tv.citylink.app.ui.components.OnScreenKeyboard
import tv.citylink.app.ui.theme.CityLinkTheme

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class RecentSearchesUiTest {
    @get:Rule val compose = createComposeRule()

    private val first = RecentSearch(42, "serial", 1001, "Маршрут", "", "мар", "series")
    private val second = RecentSearch(43, "serial", 1002, "Марс", "", "марс", "")
    private val resume = WatchProgressDto(episodeId = 401, seasonNum = 4, episodeNum = 1, positionSec = 3)
    private var opened: RecentSearchRow? = null
    private var repeated: RecentSearch? = null

    private fun open(extraRows: List<RecentSearchRow> = emptyList()) {
        val keyboard = FocusRequester()
        val recent = FocusRequester()
        compose.setContent {
            var rows by remember {
                mutableStateOf(listOf(RecentSearchRow(first, resume), RecentSearchRow(second, null)) + extraRows)
            }
            CityLinkTheme {
                Column(Modifier.width(560.dp).fillMaxHeight()) {
                    OnScreenKeyboard({}, {}, {}, null, keyboard, historyFocus = recent.takeIf { rows.isNotEmpty() })
                    RecentSearches(
                        rows, recent, keyboard, restoreKey = null, thumb = { null },
                        onOpen = { opened = it }, onRepeat = { repeated = it },
                        onRemove = { item -> rows = rows.filterNot { it.entry == item } },
                        onClear = { rows = emptyList() },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        compose.runOnIdle { keyboard.requestFocus() }
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun downFromKeyboardOpensResumeOrCardAndRightRepeatsTheExactQuery() {
        open()
        repeat(4) { press(Key.DirectionDown) }
        compose.onNodeWithText("Маршрут").assertIsFocused()
        press(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(401, opened?.resume?.episodeId) }
        press(Key.DirectionDown)
        compose.onNodeWithText("Марс").assertIsFocused()
        press(Key.DirectionCenter)
        compose.runOnIdle {
            assertEquals(second, opened?.entry)
            assertNull(opened?.resume)
        }
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        compose.onNodeWithText("мар").assertIsFocused()
        press(Key.DirectionCenter)
        compose.runOnIdle { assertEquals(first, repeated) }
    }

    @Test fun menuAllowsCardWithoutAutoplayAndDeletionRestoresRemoteFocus() {
        open()
        repeat(2) { press(Key.DirectionUp) }
        compose.onNodeWithText("Маршрут").assertIsFocused()
        press(Key.Menu)
        compose.onNodeWithText("Открыть карточку").performClick()
        compose.runOnIdle {
            assertEquals(first, opened?.entry)
            assertNull(opened?.resume)
        }
        press(Key.Menu)
        compose.onNodeWithText("Убрать из истории").performClick()
        compose.onNodeWithText("Марс").assertIsFocused()
        press(Key.Menu)
        compose.onNodeWithText("Очистить историю").performClick()
        compose.onNodeWithText("Отмена").assertIsFocused()
        compose.onNodeWithText("Удалить всё").performClick()
        compose.onNodeWithText("й").assertIsFocused()
    }

    @Test fun leavingRepeatButtonDoesNotShowItsActionUnderTheKeyboard() {
        open()
        repeat(2) { press(Key.DirectionUp) }
        press(Key.DirectionRight)
        compose.onNodeWithText("мар").assertIsFocused()
        compose.onNodeWithText("ОК  Повторить поиск", substring = true).assertIsDisplayed()
        press(Key.DirectionUp)
        compose.onNodeWithText("Очистить").assertIsFocused()
        compose.onNodeWithText("ОК  Повторить поиск", substring = true).assertDoesNotExist()
    }

    @Test fun sixRowsRemainReachableAndLongQueriesCanBeRepeatedWithoutTruncation() {
        val extra = (3..6).map { i ->
            RecentSearchRow(first.copy(contentId = i, sourceId = i, title = "Фильм $i", query = "Очень длинный запрос $i"), null)
        }
        open(extra)
        repeat(2) { press(Key.DirectionUp) }
        repeat(5) { press(Key.DirectionDown) }
        compose.onNodeWithText("Фильм 6").assertIsFocused().assertIsDisplayed()
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        compose.runOnIdle { assertEquals("Очень длинный запрос 6", repeated?.query) }
    }
}
