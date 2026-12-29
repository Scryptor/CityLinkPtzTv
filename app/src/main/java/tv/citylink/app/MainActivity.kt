package tv.citylink.app

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import tv.citylink.app.player.isUgoosX4q
import tv.citylink.app.ui.phone.PhoneApp
import tv.citylink.app.ui.phone.usePhoneUi
import tv.citylink.app.ui.catalog.CatalogScreen
import tv.citylink.app.ui.components.isTelevisionDevice
import tv.citylink.app.ui.detail.DetailScreen
import tv.citylink.app.ui.home.HomeScreen
import tv.citylink.app.ui.library.LibraryScreen
import tv.citylink.app.ui.nav.AppScreens
import tv.citylink.app.ui.nav.CityLinkApp
import tv.citylink.app.ui.player.PlayerScreen
import tv.citylink.app.ui.search.SearchScreen
import tv.citylink.app.ui.settings.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val standalone = BuildConfig.FLAVOR == "standalone"
        val television = isTelevisionDevice()
        val phone = usePhoneUi(
            standalone, television, isUgoosX4q(),
            packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN),
            resources.configuration.smallestScreenWidthDp,
        )
        if (phone) {
            // Запуск с прежнего ярлыка должен возвращать в открытый экран, в том числе из PiP.
            startActivity(Intent(this, PhoneActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
            finish()
            return
        }
        if (standalone && !television) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        val container = (application as App).container
        setContent { CityLinkApp(container, screens) }
    }
}

/** В манифесте только у этого окна есть доступ к режиму «картинка в картинке». */
class PhoneActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val container = (application as App).container
        setContent { PhoneApp(container, screens) }
    }
}

private val screens = AppScreens(
    home = { HomeScreen(it) },
    search = { SearchScreen(it) },
    catalog = { CatalogScreen(it) },
    library = { LibraryScreen(it) },
    settings = { SettingsScreen(it) },
    detail = { nav, entry -> DetailScreen(nav, entry) },
    player = { nav, entry -> PlayerScreen(nav, entry) },
)
