package tv.citylink.app.ui.phone

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.theme.CityLinkTheme

class PhoneBrowseUiTest {
    @get:Rule val ui = createComposeRule()

    @OptIn(ExperimentalTestApi::class)
    @Test fun keyboardEnterFinishesInputWithoutActivatingTheFirstHeaderButton() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
        var opened = 0
        ui.setContent {
            CompositionLocalProvider(LocalPhone provides true, LocalAppContainer provides app.container) {
                CityLinkTheme {
                    Column {
                        PhoneButton("Камеры") { opened++ }
                        PhoneSearch(rememberNavController())
                    }
                }
            }
        }
        val field = ui.onNode(hasSetTextAction())
        field.performTouchInput { click() }
        field.performTextInput("М")
        field.assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        ui.runOnIdle { assertEquals(0, opened) }
    }

    @Test fun compactCatalogShowsFiltersAndOpensByTouch() {
        val card = ContentDto(id = 42, title = "История о чрезвычайно длинном названии сериала", year = 2017)
        var opened = 0
        var filters = 0
        ui.setContent {
            CityLinkTheme {
                Column(Modifier.width(360.dp)) {
                    CatalogToolbar("Лучшее за неделю", 2) { filters++ }
                    PhonePoster(card, null, Modifier.width(150.dp)) { opened = card.id }
                }
            }
        }
        ui.onNodeWithText("Фильтры", substring = true).assertIsDisplayed().performTouchInput { click() }
        ui.onNodeWithText(card.title).performTouchInput { click() }
        ui.runOnIdle {
            assertEquals(1, filters)
            assertEquals(42, opened)
        }
    }
}
