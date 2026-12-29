package tv.citylink.app.ui.catalog

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ContentGrid
import tv.citylink.app.ui.components.EmptyState
import tv.citylink.app.ui.components.ErrorState
import tv.citylink.app.ui.components.PageRetry
import tv.citylink.app.ui.components.SkeletonBox
import tv.citylink.app.ui.components.cardKey
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.detail.detailViewModel
import tv.citylink.app.ui.nav.Catalog
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.theme.Insets

@Composable
fun CatalogScreen(nav: NavHostController) {
    val container = LocalAppContainer.current
    val vm = viewModel { CatalogViewModel(container.catalog) }
    val state by vm.state.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    var restoreFocus by remember { mutableStateOf(true) }
    val entry by nav.currentBackStackEntryAsState()
    val active = entry?.destination?.hasRoute<Catalog>() != false
    LaunchedEffect(active) {
        if (active) restoreFocus = true
    }
    var lastField by remember { mutableStateOf(Field.TYPE) }
    val emptyFocus = remember { FocusRequester() }
    val holdTimeout = LocalViewConfiguration.current.longPressTimeoutMillis

    fun openPanel() {
        if (!vm.state.value.panelOpen) vm.togglePanel()
    }

    fun closePanel() {
        restoreFocus = true
        vm.closePanel()
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = Insets.Vertical)) {
            val error = state.error
            if (error != null && state.items.isNotEmpty()) {
                PageRetry(
                    error,
                    onRetry = { restoreFocus = true; vm.retry() },
                    modifier = Modifier.padding(horizontal = Insets.Horizontal),
                )
            }
            when {
                // Новая выдача не должна наследовать закреплённый элемент старой сетки.
                state.items.isNotEmpty() -> key(filter) {
                    ContentGrid(
                        items = state.items,
                        onLongClick = ::openPanel,
                        // Обрабатываем удержание до Card: после смены фокуса ей уже не придёт KeyUp.
                        // Короткое нажатие и все стрелки по-прежнему обрабатывает сама сетка.
                        modifier = Modifier.onPreviewKeyEvent { e ->
                            if (!e.isOk()) return@onPreviewKeyEvent false
                            val event = e.nativeKeyEvent
                            val held = event.repeatCount > 0 ||
                                (e.type == KeyEventType.KeyUp && event.eventTime - event.downTime >= holdTimeout)
                            if (held) openPanel()
                            held || vm.state.value.panelOpen
                        },
                        onItemClick = { item ->
                            if (nav.currentBackStackEntry?.destination?.hasRoute<Catalog>() == true) {
                                nav.openDetail(item, container)
                                // Начинаем загрузку по OK, пока NavHost готовит первый кадр.
                                // Экран получает эту же модель из своего NavBackStackEntry.
                                nav.currentBackStackEntry?.takeIf { it.destination.hasRoute<Detail>() }
                                    ?.let { detailViewModel(it, container) }
                            }
                        },
                        onItemFocus = { vm.lastFocusKey = it.cardKey(); restoreFocus = false },
                        onNearEnd = vm::loadMore,
                        // Пока верхний слой забирает фокус, оставляем рамку на исходном постере.
                        keepHighlightKey = if (!active || restoreFocus) vm.lastFocusKey else null,
                        focusKey = if (active && restoreFocus && !state.panelOpen) {
                            vm.lastFocusKey ?: state.items.first().cardKey()
                        } else null,
                    )
                }
                error != null && !state.panelOpen -> ErrorState(error, onRetry = { restoreFocus = true; vm.retry() })
                else -> {
                    // Когда нет карточек, фильтры доступны по обычному ОК.
                    LaunchedEffect(state.panelOpen) {
                        if (!state.panelOpen) emptyFocus.requestFocusWhenReady()
                    }
                    Box(
                        Modifier.fillMaxSize().focusRequester(emptyFocus)
                            .onPreviewKeyEvent { e ->
                                if (!e.isOk()) return@onPreviewKeyEvent false
                                if (e.type == KeyEventType.KeyUp) openPanel()
                                true
                            }
                            .onTouchClick(::openPanel).focusable(),
                    ) {
                        if (state.loading) {
                            Row(
                                Modifier.padding(horizontal = Insets.Horizontal, vertical = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                            ) { repeat(6) { SkeletonBox(Modifier.width(150.dp).height(225.dp)) } }
                        } else {
                            EmptyState(error ?: "Ничего не найдено", "ОК — изменить фильтры")
                        }
                    }
                }
            }
        }
        if (state.panelOpen) CatalogScrim(::closePanel)
        AnimatedVisibility(
            visible = state.panelOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(tween(190)) { it },
            exit = slideOutHorizontally(tween(150)) { it },
        ) {
            CatalogPanel(
                vm, state, filter, lastField,
                onFocus = { lastField = it },
                onDismiss = ::closePanel,
            )
        }
    }
}

internal fun KeyEvent.isOk(): Boolean =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter
