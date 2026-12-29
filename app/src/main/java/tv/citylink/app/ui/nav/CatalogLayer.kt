package tv.citylink.app.ui.nav

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController

internal const val CardFadeMillis = 200

/**
 * Внутренний стек пуст на маршруте Catalog. Сетка остаётся у внешнего раздела,
 * пока поверх неё открыты карточка, другие части фильма или плеер.
 */
@Composable
internal fun CatalogLayer(
    screens: AppScreens,
    detailScale: State<Int>,
    catalog: @Composable (NavHostController) -> Unit,
) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val visibleEntries = nav.visibleEntries.collectAsStateWithLifecycle()
    val covered = entry?.destination?.hasRoute<Catalog>() == false
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    // Оставляем буфер до конца исчезновения карточки. При листании
                    // и открытии меню рисуем каталог напрямую.
                    compositingStrategy = if (visibleEntries.value.any { it.destination.hasRoute<Detail>() }) {
                        CompositingStrategy.Offscreen
                    } else CompositingStrategy.Auto
                }
                .onPreviewKeyEvent { covered && it.key != Key.Back }
                .focusProperties { if (covered) enter = { FocusRequester.Cancel } }
                .focusGroup()
                .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier),
        ) { catalog(nav) }

        NavHost(
            navController = nav,
            startDestination = Catalog,
            modifier = Modifier.fillMaxSize()
                .focusProperties { if (covered) exit = { FocusRequester.Cancel } }
                .focusGroup()
                .then(if (covered) Modifier.pointerInput(Unit) {} else Modifier),
            enterTransition = {
                // При первом входе сама карточка начнёт появление после загрузки данных.
                if (initialState.destination.hasRoute<Catalog>()) EnterTransition.None else fadeIn(tween(200))
            },
            exitTransition = {
                if (initialState.destination.hasRoute<Catalog>()) ExitTransition.None else fadeOut(tween(150))
            },
            popEnterTransition = {
                if (targetState.destination.hasRoute<Catalog>()) EnterTransition.None else fadeIn(tween(200))
            },
            popExitTransition = {
                fadeOut(tween(if (targetState.destination.hasRoute<Catalog>()) CardFadeMillis else 150))
            },
        ) {
            composable<Catalog> {}
            mediaDestinations(nav, screens, detailScale)
        }
    }
}

internal fun NavGraphBuilder.mediaDestinations(
    nav: NavHostController,
    screens: AppScreens,
    detailScale: State<Int>,
) {
    composable<Detail> { entry ->
        val d = LocalDensity.current
        val dd = remember(d, detailScale.value) {
            Density(d.density * detailScale.value / 100f, d.fontScale)
        }
        CompositionLocalProvider(LocalDensity provides dd) { screens.detail(nav, entry) }
    }
    composable<Player> { screens.player(nav, it) }
}
