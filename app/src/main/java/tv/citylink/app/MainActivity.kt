package tv.citylink.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
        if (BuildConfig.FLAVOR == "standalone" && !isTelevisionDevice()) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        val container = (application as App).container
        setContent { CityLinkApp(container, screens) }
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
}
