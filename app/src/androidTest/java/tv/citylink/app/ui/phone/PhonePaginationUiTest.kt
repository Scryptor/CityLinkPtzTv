package tv.citylink.app.ui.phone

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.App
import tv.citylink.app.data.*
import tv.citylink.app.data.api.CityLinkApi
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.api.dto.GenreDto
import tv.citylink.app.data.api.dto.LibraryResponse
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.library.LibraryViewModel
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.nav.Library
import tv.citylink.app.ui.search.SearchViewModel
import tv.citylink.app.ui.theme.CityLinkTheme

class PhonePaginationUiTest {
    @get:Rule val ui = createComposeRule()
    private val app get() = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container

    private fun phone(content: @Composable () -> Unit) {
        ui.setContent {
            CompositionLocalProvider(LocalPhone provides true, LocalAppContainer provides app) {
                CityLinkTheme { Column(Modifier.width(360.dp)) { content() } }
            }
        }
    }

    @Test fun returningFromPageThreePreservesTheGridAndRefreshesTheLibrary() {
        var changed = false
        val api = object : CityLinkApi by app.api {
            override suspend fun library(status: String?, newEpisodes: Int?, page: Int): LibraryResponse {
                val rows = (1..20).map {
                    val id = (page - 1) * 20 + it
                    ContentDto(id = id, title = if (changed && id == 45) "Обновлённый фильм" else "Фильм $id")
                }
                return LibraryResponse(rows, page, 3)
            }
        }
        lateinit var model: LibraryViewModel
        phone {
            val nav = rememberNavController()
            NavHost(nav, startDestination = Library) {
                composable<Library> {
                    model = viewModel { LibraryViewModel(LibraryRepository(api)) }
                    PhoneLibrary(nav)
                }
                composable<Detail> {
                    PhoneButton("Вернуться") { changed = true; nav.popBackStack() }
                }
            }
        }
        val grid = ui.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Фильм ", substring = true)))
        for (index in listOf(18, 38, 44)) {
            ui.waitForIdle()
            grid.performScrollToIndex(index)
        }
        ui.onNodeWithText("Фильм 45").assertIsDisplayed().performTouchInput { click() }
        ui.onNodeWithText("Вернуться").performTouchInput { click() }
        ui.runOnIdle { assertEquals(60, model.state.value.items.size) }
        ui.onNodeWithText("Обновлённый фильм").assertIsDisplayed()
    }

    @Test fun partialSearchOffersTheMissingSectionWithoutScrolling() {
        val calls = mutableListOf<Map<String, Int>?>()
        val api = object : CityLinkApi by app.api, DiscoverySource {
            override suspend fun catalogGenres(type: String) = emptyList<GenreDto>()
            override suspend fun searchPage(query: String, type: String?, pages: Map<String, Int>?): SearchPage {
                calls.add(pages)
                return if (pages == null) SearchPage(listOf(ContentDto(id = 1, title = "Первый фильм")), mapOf("serial" to 1))
                    else SearchPage(listOf(ContentDto(id = 2, title = "Второй сериал")))
            }
        }
        phone {
            viewModel { SearchViewModel(SearchRepository(api)).apply { setQuery("запрос") } }
            PhoneSearch(rememberNavController())
        }
        ui.waitUntil(5000) { ui.onAllNodesWithText("Первый фильм").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Показать ещё").assertIsDisplayed().performTouchInput { click() }
        ui.onNodeWithText("Первый фильм").assertIsDisplayed()
        ui.onNodeWithText("Второй сериал").assertIsDisplayed()
        ui.onNodeWithText("Показать ещё").assertDoesNotExist()
        ui.runOnIdle { assertEquals(listOf(null, mapOf("serial" to 1)), calls) }
    }
}
