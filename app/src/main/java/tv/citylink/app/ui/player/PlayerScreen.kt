package tv.citylink.app.ui.player

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import tv.citylink.app.BuildConfig
import tv.citylink.app.data.api.dto.ContentDto
import tv.citylink.app.data.continuation
import tv.citylink.app.player.ExoEngine
import tv.citylink.app.ui.films.NextFilmDialog
import tv.citylink.app.ui.lists.NextListDialog
import tv.citylink.app.ui.nav.Detail
import tv.citylink.app.ui.nav.openDetail
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.isTelevision
import tv.citylink.app.ui.components.onTouchClick
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.nav.Player
import tv.citylink.app.ui.phone.LocalMovieWindow
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.phone.LocalPhonePip

private fun KeyEvent.toPlayerKey(): PlayerKey? = when (key) {
    Key.DirectionLeft -> PlayerKey.LEFT
    Key.DirectionRight -> PlayerKey.RIGHT
    Key.DirectionUp -> PlayerKey.UP
    Key.DirectionDown -> PlayerKey.DOWN
    Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> PlayerKey.ENTER
    Key.Back, Key.Escape -> PlayerKey.BACK
    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.Spacebar -> PlayerKey.PLAY_PAUSE
    Key.MediaNext -> PlayerKey.NEXT
    Key.MediaPrevious -> PlayerKey.PREV
    else -> null
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(nav: NavHostController, entry: NavBackStackEntry) {
    val container = LocalAppContainer.current
    val appContext = LocalContext.current.applicationContext
    val route = entry.toRoute<Player>()
    val phone = LocalPhone.current
    val pip = LocalPhonePip.current
    // Движок создаётся в фабрике ViewModel и живёт столько же: пересоздание Activity
    // не плодит второй ExoPlayer/MediaSession (Media3 требует уникальный ID сессии)
    val vm = viewModel {
        val engine = ExoEngine(appContext, container.okHttp, mono = false, phoneAudioFocus = phone)
        PlayerViewModel(
            route.contentId, route.episodeId, container.content, container.watch, container.skip, container.settings.settings,
            absolute = container::absolute, engine = engine,
            loadMono = { container.settings.monoFor(route.contentId).first() },
            saveMono = { container.settings.setMono(route.contentId, it) },
            flushScope = container.appScope,
            listEntryId = route.listEntryId, lists = container.backend.watchLists,
            nextFilm = { film -> container.backend.filmOrders?.find(film)?.continuation(film) },
            localFilms = BuildConfig.FLAVOR == "standalone",
            resolveFilm = { part -> container.backend.filmOrders?.resolve(part) },
            poster = { film -> container.imageUrl(film.sourceSite, film.imageHash) },
        )
    }
    val engine = vm.engine as ExoEngine
    val state by vm.state.collectAsStateWithLifecycle()
    val player by engine.player.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val touchLayout = !isTelevision()

    LaunchedEffect(Unit) {
        focus.requestFocusWhenReady()
        while (true) {
            delay(500)
            vm.tick()
        }
    }
    if (phone) LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.phoneVisibility(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (phone) vm.phoneVisibility(false) else vm.onStop()
    }
    // Разделы приложения нельзя показывать внутри маленького видеоокна.
    LaunchedEffect(state.exit, pip) { if (state.exit && !pip) nav.popBackStack() }
    val window = LocalMovieWindow.current
    var locked by rememberSaveable { mutableStateOf(false) }
    BackHandler {
        if (phone && window.fullscreen && !state.modalVisible && !locked) window.toggle()
        else vm.onKey(PlayerKey.BACK, repeat = false)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { e ->
                val k = e.toPlayerKey() ?: return@onPreviewKeyEvent false
                // На телефоне и жест, и кнопка «Назад» должны сначала снять блокировку.
                if (phone && k == PlayerKey.BACK) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) vm.onKey(k, repeat = e.nativeKeyEvent.repeatCount > 0)
                true // KeyUp тоже съедаем — иначе Back уйдёт в системный dispatcher
            },
    ) {
        if (!phone) {
            VideoSurface(player)
            if (!touchLayout && !state.exit && !state.modalVisible) {
                TvSeekPreview(
                    container.okHttp, player.currentMediaItem?.localConfiguration?.uri?.toString(),
                    state.seekTarget, state.positionMs, ready = !state.buffering,
                )
            }
            Box(Modifier.fillMaxSize().onTouchClick(onClick = vm::onVideoTap))
            PlayerOverlay(state, vm, touchLayout)
        } else {
            val inline = !pip && !window.fullscreen
            val details = rememberSaveableStateHolder()
            Column(Modifier.fillMaxSize()) {
                // При повороте и в PiP меняем размер на месте. PlayerView остаётся
                // подключён к тому же плееру и той же видеоповерхности.
                Box(if (inline) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.fillMaxSize()) {
                    VideoSurface(player)
                    if (!pip) PhonePlayer(state, vm, player, window, locked) { locked = it }
                }
                if (inline && !state.modalVisible) state.currentVideo?.let { video ->
                    Box(if (locked) Modifier.clearAndSetSemantics {} else Modifier) {
                        details.SaveableStateProvider("movie-details") {
                            PhoneVideoDetails(video, state.subtitle, vm::onInlineEpisode)
                        }
                        if (locked) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .6f))
                            .pointerInput(Unit) { detectTapGestures {} })
                    }
                }
            }
            if (!pip && state.modalVisible) PlayerOverlay(state, vm, touchLayout = true)
        }
    }

    fun openListItem(nextId: Int, play: Boolean) {
        if (nav.currentBackStackEntry != entry) return
        // При запуске серии прямо из списка под плеером нет карточки.
        val fromDetail = nav.previousBackStackEntry?.destination?.hasRoute<Detail>() == true
        nav.navigate(Detail(listEntryId = nextId, playListItem = play)) {
            if (fromDetail) popUpTo<Detail> { inclusive = true }
            else popUpTo<Player> { inclusive = true }
        }
    }

    fun openFilm(card: ContentDto, kp: Int) {
        if (nav.currentBackStackEntry == entry && nav.popBackStack()) {
            nav.openDetail(card, container, playFilmKp = kp)
        }
    }

    if (pip) return
    state.filmExit?.let { prompt ->
        FilmExitDialog(
            prompt,
            onMark = { vm.confirmFilmExit(markWatched = true) },
            onPlayNext = { vm.confirmFilmExit(markWatched = true, playNext = true) },
            onLater = { vm.confirmFilmExit(markWatched = false) },
            onBack = vm::cancelFilmExit,
        )
    }
    LaunchedEffect(state.playNext) {
        when (val next = state.playNext) {
            is NextPlayback.ListItem -> openListItem(next.id, true)
            is NextPlayback.Film -> openFilm(next.card, next.kp)
            null -> Unit
        }
    }
    val step = state.listOffer
    if (step != null && !state.exit) {
        NextListDialog(step, vm::requestExit, ::openListItem)
    }
    val offer = state.continuation
    if (offer != null && !state.exit) {
        NextFilmDialog(offer, onDismiss = vm::requestExit) { card, play ->
            openFilm(card, if (play) offer.next.kp else 0)
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(player: androidx.media3.common.Player) {
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                keepScreenOn = true
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                isFocusable = false
            }
        },
        update = { if (it.player !== player) it.player = player },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun PlayerOverlay(state: PlayerUiState, vm: PlayerViewModel, touchLayout: Boolean) {
    Box(Modifier.fillMaxSize()) {
        if (state.buffering && state.error == null) BufferingSpinner()
        AnimatedVisibility(
            !state.modalVisible && (state.controlsVisible || state.seekTarget != null),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            ControlsLayer(state, vm, touchLayout)
        }
        when {
            state.error != null -> ErrorLayer(state.error, vm, touchLayout)
            state.countdown != null -> NextCountdown(state.countdown, vm, touchLayout)
            state.mark != null -> SkipMarkOverlay(state.mark, state, vm, touchLayout)
            state.panel != null -> EpisodesPanel(state.panel, vm, touchLayout)
            !state.controlsVisible -> state.skipButton?.let { SkipPill(it, vm::onSkipTap, touchLayout) }
        }
    }
}
