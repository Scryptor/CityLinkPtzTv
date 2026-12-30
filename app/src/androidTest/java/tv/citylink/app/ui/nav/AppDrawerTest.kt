package tv.citylink.app.ui.nav

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
class AppDrawerTest {
    @get:Rule val ui = createComposeRule()
    private val selections = mutableListOf<Any>()
    private var posterTaps = 0

    private fun show(scale: Float = 1f, withTv: Boolean = true, touch: Boolean = false, fontScale: Float = 1f) {
        val items = topItems(withTv)
        ui.setContent {
            val first = remember { FocusRequester() }
            val density = LocalDensity.current
            val inputMode = LocalInputModeManager.current
            CompositionLocalProvider(LocalDensity provides Density(density.density * scale, fontScale)) {
                CityLinkTheme {
                    AppDrawer(items, Catalog, { selections.add(it) }) {
                        Box(
                            Modifier.fillMaxSize().testTag("posters").focusRequester(first)
                                .onTouchClick({ posterTaps++ }).focusable(),
                        )
                    }
                }
            }
            LaunchedEffect(Unit) {
                if (!touch) inputMode.requestInputMode(InputMode.Keyboard)
                first.requestFocusWhenReady()
            }
        }
        ui.onNodeWithTag("posters").assertIsFocused()
    }

    private fun key(key: Key) {
        ui.onRoot().performKeyInput { pressKey(key) }
        ui.waitForIdle()
    }

    @Test fun openingOverCatalogKeepsTheGridStationaryAndSelectionSeparateFromFocus() {
        show()
        val grid = ui.onNodeWithTag("posters")
        val bounds = grid.fetchSemanticsNode().boundsInRoot
        key(Key.DirectionLeft)
        ui.onNodeWithContentDescription("Каталог").assertIsFocused().assertIsSelected()
        key(Key.DirectionCenter)
        key(Key.DirectionUp)
        ui.onNodeWithContentDescription("Поиск").assertIsFocused().assertIsNotSelected()
        ui.onNodeWithContentDescription("Каталог").assertIsNotFocused().assertIsSelected()
        assertEquals(bounds, grid.fetchSemanticsNode().boundsInRoot)
        ui.onNodeWithText("CityLinkTV").assertIsDisplayed()
        key(Key.DirectionRight)
        grid.assertIsFocused()
        assertEquals(bounds, grid.fetchSemanticsNode().boundsInRoot)
        ui.onNodeWithText("CityLinkTV").assertDoesNotExist()
        key(Key.DirectionLeft)
        ui.onNodeWithContentDescription("Каталог").assertIsFocused()
        key(Key.DirectionUp)
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf(Search), selections) }
    }

    @Test fun settingsStayVisibleBelowTheMainGroupAtMaximumScale() {
        show(scale = 1.2f)
        key(Key.DirectionLeft)
        for (name in listOf("ТВ", "Камеры", "Моё", "Настройки")) {
            key(Key.DirectionDown)
            ui.onNodeWithContentDescription(name).assertIsFocused().assertIsDisplayed()
        }
        fun centerY(name: String) = ui.onNodeWithContentDescription(name).fetchSemanticsNode().boundsInRoot.center.y
        assertTrue(centerY("Настройки") - centerY("Моё") > centerY("Моё") - centerY("Камеры"))
        key(Key.DirectionCenter)
        ui.runOnIdle { assertEquals(listOf(Settings), selections) }
    }

    @Test fun shorterMenuSkipsUnavailableSections() {
        show(scale = 0.5f, withTv = false)
        key(Key.DirectionLeft)
        key(Key.DirectionDown)
        ui.onNodeWithContentDescription("Моё").assertIsFocused()
        key(Key.DirectionDown)
        ui.onNodeWithContentDescription("Настройки").assertIsFocused()
        key(Key.DirectionRight)
        ui.onNodeWithTag("posters").assertIsFocused()
    }

    @Test fun largeSystemTextLeavesTheFullWordmarkAndSettingsReadable() {
        show(scale = 1.2f, fontScale = 2f)
        key(Key.DirectionLeft)
        repeat(4) { key(Key.DirectionDown) }
        for (label in listOf("Настройки", "CityLinkTV")) {
            val layouts = mutableListOf<TextLayoutResult>()
            ui.onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertTrue(
                "$label: ${layout.size}, overflow width=${layout.didOverflowWidth}, height=${layout.didOverflowHeight}",
                !layout.hasVisualOverflow && !layout.isLineEllipsized(0),
            )
        }
    }

    @Test fun touchOpensLabelsAndTappingTheLabelSelectsTheSection() {
        show(touch = true)
        ui.onNodeWithContentDescription("Каталог").performTouchInput { click() }
        ui.onNodeWithText("CityLinkTV").assertIsDisplayed()
        val search = ui.onNodeWithContentDescription("Поиск").fetchSemanticsNode().boundsInRoot
        ui.onRoot().performTouchInput { click(Offset(search.right + search.width / 2, search.center.y)) }
        ui.runOnIdle { assertEquals(listOf(Search), selections) }
    }

    @Test fun logoOpensTouchMenuAndDismissingItDoesNotActivateThePoster() {
        show(touch = true)
        val logo = ui.onNodeWithContentDescription("Раскрыть меню")
        val grid = ui.onNodeWithTag("posters")
        logo.performTouchInput { click() }
        ui.onNodeWithText("CityLinkTV").assertIsDisplayed()
        grid.performTouchInput { click() }
        ui.onNodeWithText("CityLinkTV").assertDoesNotExist()
        ui.runOnIdle { assertEquals(0, posterTaps) }
        logo.performTouchInput { click() }
        ui.onNodeWithText("CityLinkTV").assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(Key.Back.nativeKeyCode)
        ui.onNodeWithText("CityLinkTV").assertDoesNotExist()
        grid.performTouchInput { click() }
        ui.runOnIdle {
            assertEquals(1, posterTaps)
            assertTrue(selections.isEmpty())
        }
    }
}
