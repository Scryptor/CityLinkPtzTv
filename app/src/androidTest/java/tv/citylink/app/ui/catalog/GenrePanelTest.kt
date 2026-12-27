package tv.citylink.app.ui.catalog

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.viewmodel.compose.viewModel
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.data.CatalogRepository
import tv.citylink.app.data.NetworkModule
import tv.citylink.app.data.api.CityLinkApi
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.GenreDto
import tv.citylink.app.data.api.dto.ItemsResponse
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
class GenrePanelTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun press(key: Key) {
        ui.onRoot().performKeyInput { pressKey(key) }
        ui.waitForIdle()
    }

    @Test fun okCyclesInPlaceAndAllGenresClearsBothKindsOfMarks() {
        val comedy = GenreDto(14, "Комедия")
        val drama = GenreDto(1, "Драма")
        val movies = listOf(
            ContentDto(id = 1, genres = listOf(comedy, drama)),
            ContentDto(id = 2, genres = listOf(comedy)),
            ContentDto(id = 3, genres = listOf(drama)),
        )
        val api = object : CityLinkApi by NetworkModule.api("https://example.invalid/", OkHttpClient()) {
            override suspend fun catalog(params: Map<String, String>): ItemsResponse {
                val required = params["genres"]?.split(',').orEmpty()
                val rows = movies.filter { movie -> required.all { id -> movie.genres.any { it.id.toString() == id } } }
                return ItemsResponse(items = rows, total = rows.size, isLastPage = true)
            }
        }
        lateinit var vm: CatalogViewModel
        ui.setContent {
            vm = viewModel { CatalogViewModel(CatalogRepository(api)).also { it.togglePanel() } }
            val state by vm.state.collectAsState()
            val filter by vm.filter.collectAsState()
            CityLinkTheme { CatalogPanel(vm, state, filter, Field.GENRES, {}, {}) }
        }
        fun checkRows(mark: String, vararg ids: Int) {
            ui.onNodeWithText("Драма").assertIsFocused()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, mark))
            assertEquals(ids.toList(), vm.state.value.items.map { it.id })
        }
        press(Key.DirectionCenter)
        press(Key.DirectionDown) // Боевик
        press(Key.DirectionDown) // Комедия
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        checkRows("Неважно", 1, 2)
        press(Key.DirectionCenter)
        checkRows("Включено", 1)
        press(Key.DirectionCenter)
        checkRows("Исключено", 2)
        ui.onNodeWithText("1 фильм").assertIsDisplayed()
        press(Key.DirectionCenter)
        checkRows("Неважно", 1, 2)
        press(Key.DirectionCenter)
        press(Key.DirectionCenter)
        repeat(3) { press(Key.DirectionUp) }
        ui.onNodeWithText("Все жанры").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(listOf(1, 2, 3), vm.state.value.items.map { it.id })
        assertEquals(0, vm.state.value.activeCount)
    }
}
