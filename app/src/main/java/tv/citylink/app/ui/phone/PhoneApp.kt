package tv.citylink.app.ui.phone

import androidx.activity.ComponentActivity
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import tv.citylink.app.AppContainer
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.cameras.CameraScreen
import tv.citylink.app.ui.cameras.CameraWatchScreen
import tv.citylink.app.ui.cameras.cameraGridViewModel
import tv.citylink.app.ui.nav.*
import tv.citylink.app.ui.theme.CityLinkTheme
import tv.citylink.app.ui.theme.Palette
import tv.citylink.app.ui.tv.PhoneTv
import tv.citylink.app.ui.tv.TvWatchScreen
import tv.citylink.app.update.ReleaseHost

private val phoneTabs = listOf(
    TopItem(Home, "Главная", Icons.Rounded.Home),
    TopItem(Catalog, "Каталог", Icons.Rounded.GridView),
    TopItem(Search, "Поиск", Icons.Rounded.Search),
    TopItem(Tv, "ТВ", Icons.Rounded.Tv),
    TopItem(Library, "Моё", Icons.Rounded.Bookmarks),
)

internal val LocalPhonePip = staticCompositionLocalOf { false }

@Composable
internal fun PhoneApp(container: AppContainer, screens: AppScreens) {
    val activity = LocalContext.current as ComponentActivity
    var pip by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { pip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }
    CompositionLocalProvider(LocalAppContainer provides container, LocalPhone provides true, LocalPhonePip provides pip) {
        CityLinkTheme {
            val nav = rememberNavController()
            val entry by nav.currentBackStackEntryAsState()
            val dest = entry?.destination
            val current = phoneTabs.firstOrNull { dest?.hasRoute(it.route::class) == true }
            val settings = dest?.hasRoute<Settings>() == true
            val cameras = dest?.hasRoute<Cameras>() == true
            val movie = dest?.hasRoute<Player>() == true
            val live = dest?.hasRoute<TvWatch>() == true || dest?.hasRoute<CameraWatch>() == true
            val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
            var mode by rememberSaveable(entry?.id) { mutableStateOf(MovieOrientation.AUTO) }
            val fullscreen = movie && mode.fullscreen(landscape)
            val immersive = live || fullscreen
            val windowMode = remember(entry, fullscreen) {
                MovieWindow(fullscreen) {
                    mode = if (fullscreen) MovieOrientation.INLINE else MovieOrientation.FULL
                }
            }
            val multiWindow = activity.isInMultiWindowMode
            if (movie && !pip && !multiWindow && mode != MovieOrientation.AUTO) {
                FollowMovieRotation(mode) { mode = MovieOrientation.AUTO }
            }
            val keyboard = LocalSoftwareKeyboardController.current
            val detailScale = rememberUpdatedState(100)
            LaunchedEffect(dest, pip, mode, immersive, multiWindow) {
                if (dest == null || pip) return@LaunchedEffect
                val orientation = when {
                    live -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    movie -> mode.request
                    else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
                if (!multiWindow && activity.requestedOrientation != orientation) activity.requestedOrientation = orientation
                val window = activity.window
                val bars = WindowCompat.getInsetsController(window, window.decorView)
                if (immersive) {
                    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    bars.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                    bars.show(WindowInsetsCompat.Type.systemBars())
                }
            }
            BackHandler(current != null && current.route != Home) { nav.navigateTop(Home) }
            val contentInsets = if (immersive || pip) WindowInsets.displayCutout else WindowInsets.safeDrawing
            Column(Modifier.fillMaxSize().background(Palette.Bg).windowInsetsPadding(contentInsets)) {
                if (settings || cameras) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                        PhoneIcon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") {
                            dispatcher?.onBackPressed() ?: nav.popBackStack()
                        }
                        PhoneTitle(if (settings) "Настройки" else "Камеры")
                    }
                } else if (current != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 5.dp).heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (current.route == Home) {
                            Icon(Icons.Rounded.PlayCircle, null, Modifier.size(27.dp), PhoneGreen)
                            Spacer(Modifier.width(7.dp))
                        }
                        PhoneTitle(if (current.route == Home) "CityLinkTV" else current.label, Modifier.weight(1f))
                        PhoneIcon(Icons.Rounded.Videocam, "Камеры") { nav.navigate(Cameras) { launchSingleTop = true } }
                        PhoneIcon(Icons.Rounded.Settings, "Настройки") { nav.navigate(Settings) { launchSingleTop = true } }
                    }
                }
                CompositionLocalProvider(LocalMovieWindow provides windowMode) {
                    NavHost(nav, startDestination = Home, modifier = Modifier.fillMaxWidth().weight(1f)) {
                        composable<Home> { PhoneHome(nav) }
                        composable<Catalog> { PhoneCatalog(nav) }
                        composable<Search> { PhoneSearch(nav) }
                        composable<Library> { PhoneLibrary(nav) }
                        composable<Settings> { screens.settings(nav) }
                        composable<Tv> { PhoneTv(nav, it) }
                        composable<TvWatch> { TvWatchScreen(nav, it) }
                        composable<Cameras> { parent ->
                            CameraScreen(cameraGridViewModel(parent)) { id, onlyFavorites ->
                                if (nav.currentBackStackEntry == parent) nav.navigate(CameraWatch(id, onlyFavorites))
                            }
                        }
                        composable<CameraWatch> { CameraWatchScreen(nav, it) }
                        mediaDestinations(nav, screens, detailScale)
                    }
                }
                if (current != null && WindowInsets.ime.getBottom(LocalDensity.current) == 0) {
                    PhoneNavigation(current) {
                        keyboard?.hide()
                        nav.navigateTop(it)
                    }
                }
            }
            if (container.githubUpdates != null) ReleaseHost(allowPrompt = current?.route == Home || settings)
        }
    }
}

@Composable
private fun PhoneTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier, color = Palette.Text, fontSize = 23.sp, fontWeight = FontWeight.Bold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun PhoneNavigation(current: TopItem, select: (Any) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Palette.Surface)) {
        for (item in phoneTabs) {
            val selected = item == current
            val ink = if (selected) PhoneGreen else Palette.TextDim
            Column(
                Modifier.weight(1f).selectable(selected, role = Role.Tab) { if (!selected) select(item.route) }
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(54.dp, 30.dp)
                        .background(if (selected) PhoneGreen.copy(alpha = .14f) else Color.Transparent, RoundedCornerShape(50)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(item.icon, null, Modifier.size(23.dp), tint = ink)
                }
                Text(item.label, color = ink, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}
