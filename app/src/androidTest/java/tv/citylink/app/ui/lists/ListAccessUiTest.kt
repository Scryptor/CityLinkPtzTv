package tv.citylink.app.ui.lists

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.data.*
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
class ListAccessUiTest {
    @get:Rule val compose = createComposeRule()

    private val real get() =
        (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container.backend.watchLists

    private val control = object : ListApiControl {
        override val status = MutableStateFlow(ListApiStatus(true, "http://10.0.2.16:18787/api/v1"))
        override val changes = MutableStateFlow(0L)
        override fun setEnabled(enabled: Boolean) {
            status.value = if (enabled) ListApiStatus(true,"http://10.0.2.16:18787/api/v1") else ListApiStatus(false)
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) {
        compose.waitUntil(5000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun remoteMovePreservesFocusAndRemoteRemovalPicksTheNeighbor() {
        val lists = real ?: return
        val names = (1..4).map { ListTitle("video",900100+it,"Тестовый фильм $it",2010) }
        val listId = runBlocking { lists.create("Фокус",names) }
        val rows = runBlocking { lists.lists().single { it.id == listId }.entries }
        try {
            compose.setContent {
                CityLinkTheme {
                    WatchListPane(lists, null, listId, control, onEpisode = { fail() }) { fail() }
                }
            }
            waitFor(hasText(names[0].title) and isFocused())
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            waitFor(hasText(names[1].title) and isFocused())
            runBlocking {
                lists.move(rows[1].id, 2)
                lists.note(rows[1].id, "Изменено с компьютера")
            }
            control.changes.value++
            waitFor(hasText("Изменено с компьютера") and isFocused())
            runBlocking { lists.remove(rows[1].id) }
            control.changes.value++
            waitFor(hasText(names[3].title) and isFocused())
            runBlocking { lists.remove(rows[3].id) }
            control.changes.value++
            waitFor(hasText(names[2].title) and isFocused())
            compose.onNodeWithText("Просмотрено 0 из 2").assertExists()
        } finally {
            runBlocking { lists.delete(listId) }
        }
    }

    @Test fun addressStaysOpenWhenAnotherDeviceCreatesAndRemovesAList() {
        val lists = real ?: return
        compose.setContent {
            CityLinkTheme { WatchListPane(lists, null, access = control, onEpisode = { fail() }) { fail() } }
        }
        waitFor(hasText("API списков"))
        compose.onNodeWithText("API списков").performClick()
        waitFor(hasText("Выключить API") and isFocused())
        val name = "Добавлено по сети"
        val id = runBlocking { lists.create(name) }
        try {
            control.changes.value++
            waitFor(hasText(name))
            compose.onNodeWithText("Выключить API").assertIsFocused()
        } finally {
            runBlocking { lists.delete(id) }
            control.changes.value++
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText(name).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Выключить API").assertIsFocused()
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionCenter) }
        waitFor(hasText("Включить API") and isFocused())
        assertFalse(control.status.value.enabled)
    }

    @Test fun addressAndToggleAreAccessibleByRemote() {
        val lists = real ?: return
        compose.setContent {
            CityLinkTheme { WatchListPane(lists, null, access = control, onEpisode = { fail() }) { fail() } }
        }
        waitFor(hasText("API списков"))
        compose.onNodeWithText("API списков").performClick()
        waitFor(hasText("Выключить API") and isFocused())
        compose.onNodeWithText("http://10.0.2.16:18787/api/v1").assertIsDisplayed()
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionCenter) }
        waitFor(hasText("Включить API") and isFocused())
        assertFalse(control.status.value.enabled)
        compose.onNode(isDialog()).performKeyInput { pressKey(Key.DirectionCenter) }
        waitFor(hasText("Выключить API") and isFocused())
        assertTrue(control.status.value.enabled)
    }
}
