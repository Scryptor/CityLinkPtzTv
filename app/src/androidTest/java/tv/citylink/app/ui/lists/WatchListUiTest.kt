package tv.citylink.app.ui.lists

import androidx.compose.runtime.*
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.data.*
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
class WatchListUiTest {
    @get:Rule val compose = createComposeRule()
    private val backend get() =
        (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container.backend

    private fun key(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun remoteEditsRealOrderAndReturnsToTheChosenEntry() {
        assumeNotNull(backend.watchLists)
        val service = backend.watchLists!!
        val first = ListTitle("video",6311,"Первый тестовый",2011)
        val second = ListTitle("video",6235,"Второй тестовый",2011)
        val id = runBlocking { service.create("Тест пульта",listOf(first,second)) }
        fun list() = runBlocking { service.lists().single { it.id == id } }
        var chosen by mutableStateOf<WatchEntry?>(null)
        try {
            compose.setContent {
                CityLinkTheme {
                    if (chosen == null) WatchListPane(service,backend.listDocuments,initialListId=id) { chosen=it }
                }
            }
            compose.waitUntil(5000) { compose.onAllNodesWithText(first.title).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(first.title).assertIsFocused()
            key(Key.DirectionRight)
            key(Key.DirectionCenter)
            compose.onNodeWithText("Переместить").assertIsDisplayed().performClick()
            key(Key.DirectionDown)
            compose.onNodeWithText("Отмена").performClick()
            assertEquals(first,list().entries.first().item)
            compose.onNodeWithContentDescription("Действия · Первый тестовый").performClick()
            compose.onNodeWithText("Переместить").performClick()
            key(Key.DirectionDown)
            key(Key.DirectionCenter)
            compose.waitUntil(5000) { list().entries.first().item == second }
            compose.onNodeWithText(first.title).assertIsFocused()
            key(Key.DirectionCenter)
            compose.waitUntil(5000) { chosen != null }
            assertEquals(first,chosen?.item)
        } finally { runBlocking { service.delete(id) } }
    }
}
