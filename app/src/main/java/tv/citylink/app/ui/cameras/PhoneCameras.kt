package tv.citylink.app.ui.cameras

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import tv.citylink.app.camera.CameraListState
import tv.citylink.app.ui.phone.PhoneTabs
import tv.citylink.app.ui.theme.Palette

@Composable
internal fun PhoneCameraGrid(
    state: CameraGridState, select: (Boolean) -> Unit, open: (CameraTile) -> Unit,
    star: (String) -> Unit, retry: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        val ready = state.list is CameraListState.Ready
        if (ready) {
            PhoneTabs(listOf(false to "Все · ${state.all.size}", true to "Избранные · ${state.favorites.size}"),
                state.favoritesOnly, select)
            Text("Удерживайте камеру, чтобы изменить избранное", color = Palette.TextDim, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
        if (state.visible.isEmpty()) {
            Box(Modifier.padding(16.dp)) {
                CameraEmpty(state.list, false) { if (ready) select(false) else retry() }
            }
        } else key(state.favoritesOnly) {
            val scroll = rememberLazyGridState(state.index.coerceAtLeast(0))
            var last by rememberSaveable { mutableStateOf(state.focusedId) }
            LaunchedEffect(state.focusedId) {
                if (last == state.focusedId) return@LaunchedEffect
                last = state.focusedId
                val index = state.index
                if (index >= 0 && scroll.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                    scroll.scrollToItem(index)
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(2), state = scroll,
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(state.visible, key = { it.id }) { tile ->
                    CameraCard(tile, focused = false, onOpen = { open(tile) }, onStar = { star(tile.id) },
                        compact = true, hasSound = tile.id in state.audioIds, offline = tile.id in state.offline)
                }
            }
        }
    }
}

@Composable
internal fun PhoneCameraStrip(
    state: CameraWatchState, index: Int, select: (String) -> Unit, star: (String) -> Unit, modifier: Modifier,
) {
    val scroll = rememberLazyListState(index)
    LazyRow(modifier.fillMaxWidth().background(Palette.Bg.copy(alpha = .88f)), state = scroll,
        contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(state.grid.visible, key = { it.id }) { tile ->
            CameraCard(tile, focused = tile.id == state.stripId, onOpen = { select(tile.id) }, onStar = { star(tile.id) },
                modifier = Modifier.width(152.dp), compact = true, inStrip = true,
                hasSound = tile.id in state.grid.audioIds, offline = tile.id in state.grid.offline)
        }
    }
}
