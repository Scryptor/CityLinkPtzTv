package tv.citylink.app.ui.phone

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.ui.theme.CityLinkTheme

class PhoneBrowseUiTest {
    @get:Rule val ui = createComposeRule()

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
