package tv.citylink.app.ui.nav

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.citylink.app.AppContainer
import tv.citylink.app.BuildConfig
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.cameras.CameraScreen
import tv.citylink.app.ui.cameras.CameraWatchScreen
import tv.citylink.app.ui.cameras.cameraGridViewModel
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.isTelevision
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.theme.CityLinkTheme
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.tv.TvScreen
import tv.citylink.app.ui.tv.TvWatchScreen
import tv.citylink.app.update.ReleaseHost
import tv.citylink.app.update.UpdateBanner
import tv.citylink.app.update.rememberUpdateViewModel

internal data class TopItem(val route: Any, val label: String, val icon: ImageVector)

internal fun topItems(hasTv: Boolean) = buildList {
    add(TopItem(Home, "Главная", Icons.Outlined.Home))
    add(TopItem(Search, "Поиск", Icons.Outlined.Search))
    add(TopItem(Catalog, "Каталог", Icons.Outlined.GridView))
    if (hasTv) {
        add(TopItem(Tv, "ТВ", Icons.Outlined.Tv))
        add(TopItem(Cameras, "Камеры", Icons.Outlined.Videocam))
    }
    add(TopItem(Library, "Моё", Icons.Outlined.BookmarkBorder))
    add(TopItem(Settings, "Настройки", Icons.Outlined.Settings))
}

private fun NavDestination?.isTopLevel(topItems: List<TopItem>): Boolean =
    this != null && topItems.any { hasRoute(it.route::class) }

private fun NavDestination?.isRoute(route: Any): Boolean = this != null && hasRoute(route::class)

/** Навигация к разделу из меню: одна копия раздела, состояние разделов сохраняется. */
fun NavHostController.navigateTop(route: Any) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun CityLinkApp(container: AppContainer, screens: AppScreens) {
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val hasTv = container.tv != null
    val topItems = remember(hasTv) { topItems(hasTv) }
    val density = LocalDensity.current
    val scaled = remember(density, settings.uiScale) {
        Density(density.density * settings.uiScale / 100f, density.fontScale)
    }

    CompositionLocalProvider(LocalAppContainer provides container, LocalDensity provides scaled) {
        CityLinkTheme {
            val nav = rememberNavController()
            val entry by nav.currentBackStackEntryAsState()
            val dest = entry?.destination
            val detailScale = rememberUpdatedState(settings.detailScale)
            val tvLayout = isTelevision()
            var exitDialog by remember { mutableStateOf(false) }
            val window = (LocalContext.current as? Activity)?.window
            val tablet = BuildConfig.FLAVOR == "standalone" && !tvLayout
            val playing = dest?.hasRoute(Player::class) == true || dest?.hasRoute(TvWatch::class) == true ||
                dest?.hasRoute(CameraWatch::class) == true
            LaunchedEffect(window, tablet, playing) {
                if (tablet && window != null) {
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.systemBarsBehavior = if (playing) {
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    } else {
                        WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                    }
                    if (playing) controller.hide(WindowInsetsCompat.Type.statusBars())
                    else controller.show(WindowInsetsCompat.Type.statusBars())
                }
            }

            // Back в разделе меню: не-главная → на главную; главная → «Выйти?»
            BackHandler(enabled = dest.isTopLevel(topItems)) {
                if (dest.isRoute(Home)) exitDialog = true else nav.navigateTop(Home)
            }

            Box(Modifier.fillMaxSize().background(Palette.Bg)) {
                val select = remember(nav) { { route: Any -> nav.navigateTop(route) } }
                NavHost(
                    navController = nav,
                    startDestination = Home,
                    enterTransition = { fadeIn(tween(200)) },
                    exitTransition = { fadeOut(tween(150)) },
                    popEnterTransition = { fadeIn(tween(200)) },
                    popExitTransition = { fadeOut(tween(150)) },
                ) {
                    composable<Home> { AppDrawer(topItems, Home, select) { screens.home(nav) } }
                    composable<Search> { AppDrawer(topItems, Search, select) { screens.search(nav) } }
                    composable<Catalog> {
                        if (tvLayout) {
                            CatalogLayer(screens, detailScale) { child ->
                                AppDrawer(topItems, Catalog, select) { screens.catalog(child) }
                            }
                        } else {
                            AppDrawer(topItems, Catalog, select) { screens.catalog(nav) }
                        }
                    }
                    if (hasTv) {
                        composable<Tv> { entry -> AppDrawer(topItems, Tv, select) { TvScreen(nav, entry) } }
                        composable<TvWatch> { TvWatchScreen(nav, it) }
                        composable<Cameras> { entry ->
                            AppDrawer(topItems, Cameras, select) {
                                CameraScreen(cameraGridViewModel(entry)) { id, onlyFavorites ->
                                    if (nav.currentBackStackEntry == entry) nav.navigate(CameraWatch(id, onlyFavorites))
                                }
                            }
                        }
                        composable<CameraWatch> { CameraWatchScreen(nav, it) }
                    }
                    composable<Library> { AppDrawer(topItems, Library, select) { screens.library(nav) } }
                    composable<Settings> { AppDrawer(topItems, Settings, select) { screens.settings(nav) } }
                    mediaDestinations(nav, screens, detailScale)
                }
            }

            if (exitDialog) ExitDialog(onDismiss = { exitDialog = false })

            if (container.githubUpdates != null) {
                ReleaseHost(allowPrompt = !exitDialog && (dest.isRoute(Home) || dest.isRoute(Settings)))
            }

            if (LocalAppContainer.current.updates != null) {
                val updates = rememberUpdateViewModel()
                LaunchedEffect(Unit) { updates.checkOnStart() }
                if (!dest.isRoute(Player(0, 0))) Box(Modifier.fillMaxSize()) { UpdateBanner(updates) }
            }
        }
    }
}

@Composable
private fun ExitDialog(onDismiss: () -> Unit) {
    val activity = LocalContext.current as? Activity
    val stay = remember { FocusRequester() }
    LaunchedEffect(Unit) { stay.requestFocusWhenReady() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.background(Palette.Surface, RoundedCornerShape(16.dp)).padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Выйти из приложения?", style = MaterialTheme.typography.headlineSmall, color = Palette.Text)
            Spacer(Modifier.height(24.dp))
            // Обе кнопки нейтральные: выделяется только фокус (белая). Залитая акцентом
            // «Выйти» читалась как выбранная, хотя фокус стоит на «Остаться».
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ActionButton("Выйти", onClick = { activity?.finish() })
                ActionButton("Остаться", onClick = onDismiss, modifier = Modifier.focusRequester(stay))
            }
        }
    }
}

/** Экраны подставляются снаружи — каркас не зависит от их реализации. */
class AppScreens(
    val home: @Composable (NavHostController) -> Unit,
    val search: @Composable (NavHostController) -> Unit,
    val catalog: @Composable (NavHostController) -> Unit,
    val library: @Composable (NavHostController) -> Unit,
    val settings: @Composable (NavHostController) -> Unit,
    val detail: @Composable (NavHostController, androidx.navigation.NavBackStackEntry) -> Unit,
    val player: @Composable (NavHostController, androidx.navigation.NavBackStackEntry) -> Unit,
)

@Composable
fun PlaceholderScreen(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(name, style = MaterialTheme.typography.headlineMedium, color = Palette.TextDim)
    }
}
