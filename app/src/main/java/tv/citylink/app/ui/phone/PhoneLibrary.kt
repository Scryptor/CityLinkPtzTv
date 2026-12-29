package tv.citylink.app.ui.phone

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import tv.citylink.app.data.LibraryTab
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.library.LibraryViewModel
import tv.citylink.app.ui.lists.WatchListPane
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.nav.openDetail

@Composable
internal fun PhoneLibrary(nav: NavHostController) {
    val app = LocalAppContainer.current
    val vm = viewModel { LibraryViewModel(app.library) }
    val state by vm.state.collectAsStateWithLifecycle()
    val lists = app.backend.watchLists
    var showLists by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (opened) vm.refreshLoadedPages()
        opened = true
    }
    val options = buildList<Pair<LibraryTab?, String>> {
        for (tab in LibraryTab.entries) {
            val count = state.counts[tab]?.let { " · $it" }.orEmpty()
            add(tab to tab.label + count)
            if (tab == LibraryTab.ALL && lists != null) add(null to "Списки")
        }
    }
    Column(Modifier.fillMaxSize()) {
        PhoneTabs(options, if (showLists) null else state.tab) { tab ->
            showLists = tab == null
            if (tab != null) vm.selectTab(tab)
        }
        when {
            showLists && lists != null -> WatchListPane(lists, app.backend.listDocuments, access = app.backend.listApi,
                onEpisode = { nav.navigate(it) }) { nav.navigate(Detail(listEntryId = it.id)) }
            state.items.isNotEmpty() -> key(state.tab) {
                PhoneGrid(state.items, vm::loadMore, { nav.openDetail(it, app) }, state.error,
                    vm::refreshLoadedPages, showLoadMore = !state.loading && !state.endReached)
            }
            state.error != null -> PhoneMessage(state.error.orEmpty(), "Повторить", vm::retry)
            state.loading -> PhoneLoading()
            else -> PhoneMessage("Здесь пока пусто. Начните просмотр или добавьте фильм в библиотеку из его карточки.")
        }
    }
}
