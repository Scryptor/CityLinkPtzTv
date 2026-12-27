package tv.citylink.app.ui.cameras

import android.view.KeyEvent.KEYCODE_CHANNEL_DOWN
import android.view.KeyEvent.KEYCODE_CHANNEL_UP
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.citylink.app.player.CameraAudio
import tv.citylink.app.player.ExoCameraPlayback
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.nav.CameraWatch
import tv.citylink.app.ui.nav.Cameras
import tv.citylink.app.ui.theme.Palette

@Composable
@OptIn(UnstableApi::class)
internal fun CameraWatchScreen(nav: NavHostController, entry: NavBackStackEntry) {
    val route = entry.toRoute<CameraWatch>()
    val grid = cameraGridViewModel(remember(entry) { nav.getBackStackEntry<Cameras>() })
    val app = LocalAppContainer.current
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    val vm = viewModel(viewModelStoreOwner = entry) {
        CameraWatchViewModel(
            grid, route.cameraId, route.favouritesOnly,
            ExoCameraPlayback(context, app.okHttp), entry.savedStateHandle,
        )
    }

    CameraViewer(vm, settings.controlsTimeoutMs, onExit = {
        if (nav.currentBackStackEntry == entry) nav.popBackStack()
    }) { keepOn ->
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    isFocusable = false
                    setKeepContentOnPlayerReset(false)
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = vm.engine.player
                }
            },
            update = { it.keepScreenOn = keepOn },
            onRelease = { it.player = null },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun CameraViewer(
    vm: CameraWatchViewModel,
    controlsTimeoutMs: Int,
    onExit: () -> Unit,
    video: @Composable (keepScreenOn: Boolean) -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val strip = state.stripId != null
    val focus = remember { FocusRequester() }
    val audio = state.audio == CameraAudio.Available
    var soundFocused by remember(strip, audio) { mutableStateOf(false) }
    var hud by remember { mutableStateOf(true) }
    var lastAction by remember { mutableIntStateOf(0) }
    var errorIndex by remember(state.phase, state.playingId) { mutableIntStateOf(0) }
    val actions = if (state.grid.visible.isEmpty()) listOf(WatchAction.Retry, WatchAction.Exit)
        else WatchAction.entries
    LifecycleStartEffect(vm) {
        vm.start()
        onStopOrDispose { vm.stop() }
    }
    LaunchedEffect(Unit) { focus.requestFocusWhenReady() }
    LaunchedEffect(state.playingId, state.phase, strip, controlsTimeoutMs, lastAction) {
        hud = true
        if (!strip && state.phase == CameraPhase.Live && controlsTimeoutMs > 0) {
            delay(controlsTimeoutMs.toLong())
            hud = false
        }
    }

    fun exit() {
        vm.stop()
        onExit()
    }
    fun back() {
        if (strip) vm.closeStrip() else exit()
    }
    fun action(which: WatchAction) {
        when (which) {
            WatchAction.Retry -> vm.retry()
            WatchAction.List -> vm.openStrip()
            WatchAction.Exit -> exit()
        }
    }
    fun confirm() {
        when {
            soundFocused -> vm.toggleSound()
            strip -> vm.confirmStrip()
            state.failed -> action(actions[errorIndex.coerceIn(actions.indices)])
            else -> vm.openStrip()
        }
    }
    fun arrow(delta: Int, horizontal: Boolean, channel: Boolean) {
        lastAction++
        when {
            strip && (horizontal || channel) -> { soundFocused = false; vm.moveStrip(delta) }
            strip -> soundFocused = delta < 0 && audio
            state.failed && horizontal -> errorIndex = (errorIndex + delta).coerceIn(actions.indices)
            else -> vm.step(delta)
        }
    }

    BackHandler { back() }
    val starId = state.stripId ?: state.playing?.id
    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).cameraKeys(
            onOk = ::confirm,
            onHold = if (starId != null && !soundFocused && (!state.failed || strip)) ({
                lastAction++
                vm.toggleFavorite(starId)
            }) else null,
        ) { e ->
            val channel = when (e.nativeKeyEvent.keyCode) {
                KEYCODE_CHANNEL_UP -> 1
                KEYCODE_CHANNEL_DOWN -> -1
                else -> 0
            }
            val key = e.key
            val delta = when {
                channel != 0 -> channel
                key == Key.DirectionRight || key == Key.DirectionDown || key == Key.MediaNext -> 1
                key == Key.DirectionLeft || key == Key.DirectionUp || key == Key.MediaPrevious -> -1
                else -> return@cameraKeys false
            }
            if (strip || e.nativeKeyEvent.repeatCount == 0) {
                arrow(delta, key == Key.DirectionLeft || key == Key.DirectionRight, channel != 0)
            }
            true
        }.focusable(),
    ) {
        video(state.keepScreenOn)
        if (!state.frame) Box(Modifier.fillMaxSize().background(Color.Black))
        if (state.phase == CameraPhase.Connecting && !state.frame && !strip) {
            Text("Подключаемся…", Modifier.align(Alignment.Center), color = Palette.Text)
        }
        Box(
            Modifier.fillMaxSize().onTouchClick(
                onClick = {
                    when {
                        strip -> vm.closeStrip()
                        !hud -> lastAction++
                        !state.failed -> vm.openStrip()
                    }
                },
                onLongClick = if (starId == null) null else ({ vm.toggleFavorite(starId) }),
            ),
        )
        if (hud || state.failed || strip) {
            CameraHeader(state, onBack = ::back, onSound = { lastAction++; vm.toggleSound() },
                onStar = { vm.toggleFavorite(it); lastAction++ })
        }
        when {
            strip -> CameraStrip(
                state, soundFocused, vm::toggleSound, vm::confirmStrip, vm::toggleFavorite,
                Modifier.align(Alignment.BottomCenter),
            )
            state.failed -> CameraError(state.phase, actions, errorIndex, ::action)
            hud -> CameraFooter(state, vm::step, vm::openStrip, Modifier.align(Alignment.BottomCenter))
        }
    }
}
