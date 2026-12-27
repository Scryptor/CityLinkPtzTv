package tv.citylink.app.ui.nav

import tv.citylink.app.ui.components.requestFocusWhenReady
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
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
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.NavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.NavigationDrawerItemDefaults
import androidx.tv.material3.NavigationDrawerScope
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState
import tv.citylink.app.AppContainer
import tv.citylink.app.BuildConfig
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.cameras.CameraScreen
import tv.citylink.app.ui.cameras.CameraWatchScreen
import tv.citylink.app.ui.cameras.cameraGridViewModel
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.isTelevision
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.theme.CityLinkTheme
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.tv.TvScreen
import tv.citylink.app.ui.tv.TvWatchScreen
import tv.citylink.app.update.ReleaseHost
import tv.citylink.app.update.UpdateBanner
import tv.citylink.app.update.rememberUpdateViewModel

private data class TopItem(val route: Any, val label: String, val icon: ImageVector)

private fun topItems(hasTv: Boolean) = buildList {
    add(TopItem(Home, "Главная", Icons.Filled.Home))
    add(TopItem(Search, "Поиск", Icons.Filled.Search))
    add(TopItem(Catalog, "Каталог", Icons.Filled.GridView))
    if (hasTv) {
        add(TopItem(Tv, "ТВ", Icons.Filled.Tv))
        add(TopItem(Cameras, "Камеры", Icons.Filled.Videocam))
    }
    add(TopItem(Library, "Моё", Icons.Filled.Bookmarks))
    add(TopItem(Settings, "Настройки", Icons.Filled.Settings))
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
            var exitDialog by remember { mutableStateOf(false) }
            val window = (LocalContext.current as? Activity)?.window
            val tablet = BuildConfig.FLAVOR == "standalone" && !isTelevision()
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
                NavigationDrawer(
                    drawerContent = { value ->
                        if (dest.isTopLevel(topItems)) {
                            Drawer(value == DrawerValue.Open, dest, topItems) { nav.navigateTop(it) }
                        }
                    },
                    drawerState = rememberDrawerState(DrawerValue.Closed),
                ) {
                    NavHost(
                        navController = nav,
                        startDestination = Home,
                        enterTransition = { fadeIn(tween(200)) },
                        exitTransition = { fadeOut(tween(150)) },
                        popEnterTransition = { fadeIn(tween(200)) },
                        popExitTransition = { fadeOut(tween(150)) },
                    ) {
                        composable<Home> { screens.home(nav) }
                        composable<Search> { screens.search(nav) }
                        composable<Catalog> { screens.catalog(nav) }
                        if (hasTv) {
                            composable<Tv> { TvScreen(nav, it) }
                            composable<TvWatch> { TvWatchScreen(nav, it) }
                            composable<Cameras> { entry ->
                                CameraScreen(cameraGridViewModel(entry)) { id, onlyFavorites ->
                                    if (nav.currentBackStackEntry == entry) nav.navigate(CameraWatch(id, onlyFavorites))
                                }
                            }
                            composable<CameraWatch> { CameraWatchScreen(nav, it) }
                        }
                        composable<Library> { screens.library(nav) }
                        composable<Settings> { screens.settings(nav) }
                        composable<Detail> {
                            val d = LocalDensity.current
                            val dd = remember(d, settings.detailScale) {
                                Density(d.density * settings.detailScale / 100f, d.fontScale)
                            }
                            CompositionLocalProvider(LocalDensity provides dd) { screens.detail(nav, it) }
                        }
                        composable<Player> { screens.player(nav, it) }
                    }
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
private fun NavigationDrawerScope.Drawer(
    open: Boolean,
    dest: NavDestination?,
    topItems: List<TopItem>,
    onSelect: (Any) -> Unit,
) {
    val selectedIdx = topItems.indexOfFirst { dest.isRoute(it.route) }.coerceAtLeast(0)
    val selectedRequester = remember { FocusRequester() }
    Column(
        Modifier
            .fillMaxHeight()
            .background(
                if (open) Brush.horizontalGradient(listOf(Palette.Surface, Palette.Surface.copy(alpha = 0.92f)))
                else Brush.horizontalGradient(listOf(Palette.Bg, Palette.Bg)),
            )
            .padding(horizontal = 12.dp, vertical = 27.dp)
            // Вход в меню (← с края контента) — всегда на текущий раздел, а не на ближайший по высоте пункт
            .focusProperties { enter = { selectedRequester } }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        topItems.forEachIndexed { i, item ->
            val click = { if (i != selectedIdx) onSelect(item.route) }
            val focusModifier = if (i == selectedIdx) Modifier.focusRequester(selectedRequester) else Modifier
            NavigationDrawerItem(
                selected = i == selectedIdx,
                onClick = click,
                leadingContent = { Icon(item.icon, contentDescription = if (!open) item.label else null) },
                modifier = focusModifier.onTouchClick(click),
                colors = NavigationDrawerItemDefaults.colors(
                    selectedContainerColor = Palette.AccentDim,
                    selectedContentColor = Color.White,
                    focusedContainerColor = Color.White,
                    focusedContentColor = Color.Black,
                    contentColor = Palette.TextDim,
                ),
            ) { Text(item.label) }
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
