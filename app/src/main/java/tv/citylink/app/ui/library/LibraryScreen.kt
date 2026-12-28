package tv.citylink.app.ui.library

import tv.citylink.app.ui.components.requestFocusWhenReady
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import tv.citylink.app.data.LibraryTab
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ContentGrid
import tv.citylink.app.ui.components.EmptyState
import tv.citylink.app.ui.components.ErrorState
import tv.citylink.app.ui.components.FilterChip
import tv.citylink.app.ui.components.cardKey
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.lists.WatchListPane
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.theme.Insets

@Composable
fun LibraryScreen(nav: NavHostController) {
    val container = LocalAppContainer.current
    val vm = viewModel { LibraryViewModel(container.library) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lists = container.backend.watchLists
    var showLists by rememberSaveable { mutableStateOf(false) }
    var pendingFocus by remember { mutableStateOf(vm.lastFocusKey) }
    val tabFocus = remember { FocusRequester() }
    var firstResume by remember { mutableStateOf(true) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // При возврате из списка нужны свежие счётчики. У обычной сетки сохраняем страницы и фокус.
        if (!firstResume || showLists) vm.onResume()
        firstResume = false
    }
    LaunchedEffect(Unit) { if (!showLists && pendingFocus == null) tabFocus.requestFocusWhenReady() }

    Column(Modifier.fillMaxSize().padding(top = Insets.Vertical)) {
        LazyRow(
            Modifier.focusRestorer { tabFocus },
            contentPadding = PaddingValues(horizontal = Insets.Horizontal, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LibraryTab.entries.forEach { tab ->
                item(key = tab.name) {
                    val n = state.counts[tab]
                    val active = !showLists && tab == state.tab
                    FilterChip(
                        if (n != null) "${tab.label}  $n" else tab.label,
                        selected = active,
                        onClick = { showLists = false; vm.selectTab(tab) },
                        modifier = if (active) Modifier.focusRequester(tabFocus) else Modifier,
                    )
                }
                if (tab == LibraryTab.ALL && lists != null) item(key = "lists") {
                    FilterChip("Списки", showLists, {
                        vm.lastFocusKey = null
                        pendingFocus = null
                        showLists = true
                    }, if (showLists) Modifier.focusRequester(tabFocus) else Modifier)
                }
            }
        }
        when {
            showLists && lists != null -> WatchListPane(lists, container.backend.listDocuments, access = container.backend.listApi,
                onEpisode = { nav.navigate(it) }) {
                nav.navigate(Detail(listEntryId = it.id))
            }
            state.error != null -> ErrorState(state.error!!, onRetry = vm::retry)
            state.items.isEmpty() && !state.loading -> EmptyState(
                "Здесь пока пусто",
                "Тайтлы попадают сюда автоматически при просмотре или через статус на странице фильма",
            )
            else -> ContentGrid(
                items = state.items,
                onItemClick = { nav.openDetail(it, container) },
                onItemFocus = { vm.lastFocusKey = it.cardKey(); pendingFocus = null },
                onNearEnd = vm::loadMore,
                focusKey = pendingFocus,
            )
        }
    }
}
