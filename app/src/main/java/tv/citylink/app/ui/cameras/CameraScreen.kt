package tv.citylink.app.ui.cameras

import android.view.KeyEvent.KEYCODE_CHANNEL_DOWN
import android.view.KeyEvent.KEYCODE_CHANNEL_UP
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.citylink.app.camera.CameraListState
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.cameras.CameraNavigation.Companion.PAGE_SIZE
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.Palette
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
internal fun cameraGridViewModel(entry: NavBackStackEntry): CameraGridViewModel {
    val app = LocalAppContainer.current
    return viewModel(viewModelStoreOwner = entry) {
        CameraGridViewModel(checkNotNull(app.cameras), app.settings.cameras)
    }
}

@Composable
internal fun CameraScreen(vm: CameraGridViewModel, onOpen: (String, Boolean) -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf<Boolean?>(null) }
    val index = state.index.coerceAtLeast(0)
    val page = index / PAGE_SIZE
    val focused = state.visible.getOrNull(index)
    val ready = state.list is CameraListState.Ready

    val phone = LocalPhone.current
    if (!phone) LaunchedEffect(Unit) { focus.requestFocusWhenReady() }
    LaunchedEffect(state.list) {
        if (state.list == CameraListState.Idle) vm.load()
        if (!ready) tab = null
    }

    fun selectTab(favoritesOnly: Boolean) {
        tab = null
        vm.showFavorites(favoritesOnly)
    }
    fun open(tile: CameraTile) {
        vm.select(tile.id)
        onOpen(tile.id, state.favoritesOnly)
    }
    fun confirm() {
        val category = tab
        when {
            category != null -> selectTab(category)
            focused != null -> open(focused)
            ready -> selectTab(false)
            state.list !in listOf(CameraListState.Idle, CameraListState.Loading) -> vm.load(force = true)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Bg)) {
        @Composable
        fun CameraMessage() {
            state.message?.let { message ->
                LaunchedEffect(message) { delay(2500); vm.dismissMessage() }
                Text(message, Modifier.align(Alignment.BottomCenter).padding(20.dp)
                    .background(Palette.Surface, RoundedCornerShape(12.dp)).padding(16.dp), color = Palette.Text)
            }
        }
        if (phone) {
            PhoneCameraGrid(state, ::selectTab, ::open, vm::toggleFavorite) { vm.load(force = true) }
            CameraMessage()
            return@BoxWithConstraints
        }
        val screenWidth = maxWidth
        val narrow = screenWidth < 680.dp || maxWidth < maxHeight
        val columns = if (narrow) 2 else 3
        val compact = maxHeight < 610.dp || narrow
        val nav = CameraNavigation(state.visible.size, columns)
        fun select(i: Int) { state.visible.getOrNull(i)?.let { vm.select(it.id) } }
        fun pageBy(delta: Int) = select(nav.page(index, delta))
        val root = Modifier.fillMaxSize().focusRequester(focus).onFocusChanged { hasFocus = it.isFocused }
            .cameraKeys(
                onOk = ::confirm,
                onHold = if (tab == null && focused != null) ({ vm.toggleFavorite(focused.id) }) else null,
            ) { e ->
                val key = e.key
                val category = tab
                when {
                    key == Key.DirectionLeft && (category == false || (category == null && index % columns == 0)) ->
                        return@cameraKeys false // передать фокус боковому меню
                    !ready -> return@cameraKeys false
                    e.nativeKeyEvent.keyCode == KEYCODE_CHANNEL_UP -> pageBy(1)
                    e.nativeKeyEvent.keyCode == KEYCODE_CHANNEL_DOWN -> pageBy(-1)
                    category != null -> when (key) {
                        Key.DirectionLeft -> tab = false
                        Key.DirectionRight -> tab = true
                        Key.DirectionDown -> tab = null
                        else -> return@cameraKeys false
                    }
                    key == Key.DirectionUp && index < columns -> tab = state.favoritesOnly
                    key == Key.DirectionUp -> select(nav.vertical(index, -1))
                    key == Key.DirectionDown -> select(nav.vertical(index, 1))
                    key == Key.DirectionLeft -> select(nav.horizontal(index, -1))
                    key == Key.DirectionRight -> select(nav.horizontal(index, 1))
                    else -> return@cameraKeys false
                }
                true
            }.focusable()
        Column(
            root.padding(
                horizontal = (maxWidth * .034f).coerceIn(14.dp, 48.dp),
                vertical = if (compact) 14.dp else 27.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 23.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (narrow) 8.dp else 14.dp),
            ) {
                if (screenWidth >= 440.dp || !ready) {
                    Text("Камеры", color = Palette.Text, fontSize = if (compact) 24.sp else 32.sp, fontWeight = FontWeight.Bold)
                }
                if (ready) {
                    CameraPill("Все  ${state.all.size}", hasFocus && tab == false, { selectTab(false) }, !state.favoritesOnly, compact)
                    CameraPill("☆  Избранные  ${state.favorites.size}", hasFocus && tab == true, { selectTab(true) }, state.favoritesOnly, compact)
                }
                if (!narrow) {
                    Spacer(Modifier.weight(1f))
                    CameraClock()
                }
            }

            if (state.visible.isEmpty()) {
                CameraEmpty(state.list, hasFocus && tab == null, ::confirm)
            } else {
                val gap = if (compact) 14.dp else 22.dp
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val rows = PAGE_SIZE / columns
                    val available = (maxHeight - gap * (rows - 1)) / rows
                    val cellWidth = minOf(
                        (maxWidth - gap * (columns - 1)) / columns,
                        ((available - if (compact) 43.dp else 56.dp) * (16f / 9f)).coerceAtLeast(64.dp),
                    )
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                        repeat(rows) { row ->
                            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally)) {
                                repeat(columns) { col ->
                                    val tile = state.visible.getOrNull(page * PAGE_SIZE + row * columns + col)
                                    if (tile == null) Spacer(Modifier.width(cellWidth))
                                    else key(tile.id) {
                                        CameraCard(
                                            tile, hasFocus && tab == null && tile.id == state.focusedId,
                                            onOpen = { open(tile) }, onStar = { vm.toggleFavorite(tile.id) },
                                            modifier = Modifier.width(cellWidth), compact = compact,
                                            hasSound = tile.id in state.audioIds, offline = tile.id in state.offline,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 24.dp),
                ) {
                    if (!narrow) {
                        CameraHint("ОК", "На весь экран")
                        CameraHint("Удержать ОК", if (focused?.favorite == true) "Из избранного" else "В избранное")
                        if (!compact || screenWidth >= 800.dp) CameraHint("CH ±", "Страницы")
                    }
                    Spacer(Modifier.weight(1f))
                    val pages = (state.visible.size + PAGE_SIZE - 1) / PAGE_SIZE
                    Text("‹", Modifier.onTouchClick({ pageBy(-1) }).padding(horizontal = 8.dp),
                        fontSize = 23.sp, color = if (page == 0) Palette.CardFocused else Palette.Text)
                    Text("${page + 1} из $pages", fontSize = 15.sp, color = Palette.TextDim)
                    Text("›", Modifier.onTouchClick({ pageBy(1) }).padding(horizontal = 8.dp),
                        fontSize = 23.sp, color = if (page + 1 == pages) Palette.CardFocused else Palette.Text)
                }
            }
        }
        CameraMessage()
    }
}

@Composable
internal fun CameraEmpty(list: CameraListState, focused: Boolean, onAction: () -> Unit) {
    val (message, action) = when (list) {
        CameraListState.Loading, CameraListState.Idle -> "Загружаем камеры…" to null
        CameraListState.Empty -> "Для этого подключения нет камер" to "Обновить"
        CameraListState.Offline -> "Нет подключения к сети" to "Повторить"
        CameraListState.Failed -> "Не удалось загрузить камеры" to "Повторить"
        CameraListState.Denied -> "Нет доступа к камерам" to "Обновить"
        is CameraListState.Ready -> "В избранном пока нет камер" to "Все камеры"
    }
    Column(
        Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = Palette.Text, fontWeight = FontWeight.SemiBold, fontSize = 22.sp)
        if (list is CameraListState.Ready && !LocalPhone.current) Text("Удерживайте ОК на камере, чтобы добавить её", color = Palette.TextDim)
        if (action != null) CameraPill(action, focused, onAction)
    }
}

@Composable
private fun CameraClock() {
    val time by produceState("") {
        val format = DateTimeFormatter.ofPattern("HH:mm")
        while (true) {
            value = LocalTime.now().format(format)
            delay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    Text(time, color = Palette.TextDim, fontSize = 20.sp, fontWeight = FontWeight.Medium)
}
