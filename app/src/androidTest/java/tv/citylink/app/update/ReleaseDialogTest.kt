package tv.citylink.app.update

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import tv.citylink.app.ui.theme.CityLinkTheme

@OptIn(ExperimentalTestApi::class)
class ReleaseDialogTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val release = Release("1.2.3", "• Добавлена история поиска\n• Исправлено переключение сезонов", 99_474_526, "")

    @Test fun remoteStartsOnLaterAndRequiresDeliberateInstall() {
        var later = 0
        var installs = 0
        ui.setContent {
            CityLinkTheme {
                ReleaseDialog(ReleaseState.Offer(release, ready = true), onLater = { later++ }, needsPermission = true) {
                    installs++
                }
            }
        }
        ui.onNodeWithText("разрешите установку", substring = true).assertIsDisplayed()
        val cancel = ui.onNodeWithText("Позже")
        cancel.assertIsDisplayed().assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        ui.runOnIdle { assertEquals(1, later); assertEquals(0, installs) }
        cancel.performKeyInput { pressKey(Key.DirectionRight) }
        ui.onNodeWithText("Установить").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        ui.runOnIdle { assertEquals(1, installs) }
    }

    @Test fun switchesFromDownloadToInstallWithoutKeepingFocusOnInstall() {
        var offer by mutableStateOf(ReleaseState.Offer(release.copy(notes = "Длинное описание ".repeat(80))))
        ui.setContent {
            CityLinkTheme {
                ReleaseDialog(offer, onLater = {}, onAction = { offer = offer.copy(progress = 35) })
            }
        }
        ui.onNodeWithText("Позже").performKeyInput { pressKey(Key.DirectionRight) }
        ui.onNodeWithText("Скачать").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        ui.onNodeWithText("Загрузка 35%").assertIsDisplayed()
        ui.runOnIdle { offer = offer.copy(progress = null, ready = true) }
        ui.onNodeWithText("Позже").assertIsFocused()
        ui.onNodeWithText("Установить").assertIsDisplayed()
    }
}
