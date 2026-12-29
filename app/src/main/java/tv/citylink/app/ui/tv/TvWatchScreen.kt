package tv.citylink.app.ui.tv

import android.view.KeyEvent.KEYCODE_CHANNEL_DOWN
import android.view.KeyEvent.KEYCODE_CHANNEL_UP
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.citylink.app.player.EngineError
import tv.citylink.app.player.EngineListener
import tv.citylink.app.player.TvPlayback
import tv.citylink.app.player.createTvPlayback
import tv.citylink.app.tv.TvChannel
import tv.citylink.app.ui.LocalAppContainer
import tv.citylink.app.ui.components.ActionButton
import tv.citylink.app.ui.components.requestFocusWhenReady
import tv.citylink.app.ui.nav.Tv
import tv.citylink.app.ui.nav.TvWatch
import tv.citylink.app.ui.phone.LocalPhone
import tv.citylink.app.ui.theme.Palette

internal class TvWatchViewModel(
    val engine: TvPlayback,
    val channels: List<TvChannel>,
    private val saved: SavedStateHandle,
    initialUrl: String,
    private val onSelected: (TvChannel) -> Unit,
    private val onPlayed: (TvChannel) -> Unit,
) : ViewModel(), EngineListener {
    private var index by mutableIntStateOf(
        channels.indexOfFirst { it.url == (saved.get<String>(CHANNEL_URL) ?: initialUrl) }.coerceAtLeast(0),
    )
    val channel: TvChannel get() = channels[index]
    var buffering by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var resumeOnStart = false

    init {
        engine.attach(this)
        play()
    }

    fun select(channel: TvChannel) {
        val next = channels.indexOf(channel)
        if (next < 0 || (index == next && error == null)) return
        index = next
        play()
    }

    fun step(delta: Int) {
        if (channels.size <= 1) return
        index = (index + delta + channels.size) % channels.size
        play()
    }

    fun play() {
        error = null
        buffering = true
        saved[CHANNEL_URL] = channel.url
        onSelected(channel)
        engine.loadLive(channel.url)
    }

    fun onStart() {
        if (resumeOnStart) {
            resumeOnStart = false
            play()
        }
    }

    fun onStop() {
        resumeOnStart = error == null
        engine.pause()
    }

    override fun onBuffering(buffering: Boolean) {
        this.buffering = buffering
    }

    override fun onPlayingChanged(playing: Boolean) {
        if (playing) onPlayed(channel)
    }

    override fun onError(error: EngineError) {
        buffering = false
        this.error = if (error == EngineError.DECODER) "Не удалось декодировать эфир" else "Канал недоступен"
    }

    override fun onEnded() = onError(EngineError.SOURCE)
    override fun onMediaNext() = step(1)
    override fun onMediaPrev() = step(-1)
    override fun onCleared() = engine.release()

    private companion object {
        const val CHANNEL_URL = "tvChannelUrl"
    }
}

@Composable
internal fun TvWatchScreen(nav: NavHostController, entry: NavBackStackEntry) {
    val route = entry.toRoute<TvWatch>()
    val catalogEntry = remember(entry) { nav.getBackStackEntry<Tv>() }
    val catalog = tvViewModel(catalogEntry)
    LaunchedEffect(catalog) { catalog.load() }
    val allChannels = catalog.channels
    val channels = remember(allChannels, route.category) { allChannels.filter { it.category == route.category } }
    if (channels.isEmpty()) {
        if (catalog.failed || allChannels.isNotEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { focus.requestFocusWhenReady() }
                val back: () -> Unit = { nav.popBackStack() }
                ActionButton("К списку каналов", back, Modifier.focusRequester(focus))
            }
        } else {
            TvLoading()
        }
        return
    }
    val container = LocalAppContainer.current
    val context = LocalContext.current.applicationContext
    val vm = viewModel(viewModelStoreOwner = entry) {
        TvWatchViewModel(
            createTvPlayback(context, container.okHttp),
            channels, entry.savedStateHandle, route.url,
            onSelected = catalog::selectChannel, onPlayed = catalog::rememberChannel,
        )
    }

    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onStart() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onStop() }
    if (LocalPhone.current) PhoneLivePlayer(vm) {
        if (nav.currentBackStackEntry == entry) nav.popBackStack()
    } else TvWatchPlayer(vm)
}

@Composable
private fun TvWatchPlayer(vm: TvWatchViewModel) {
    val focus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    var showChannels by rememberSaveable { mutableStateOf(false) }
    var showName by remember { mutableStateOf(true) }
    val channel = vm.channel
    val error = vm.error

    LaunchedEffect(channel.url) {
        showName = true
        delay(2600)
        showName = false
    }
    LaunchedEffect(showChannels, error) {
        if (!showChannels) (if (error == null) focus else retryFocus).requestFocusWhenReady()
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { event ->
            if (showChannels) return@onPreviewKeyEvent false
            val delta = when (event.nativeKeyEvent.keyCode) {
                KEYCODE_CHANNEL_UP -> 1
                KEYCODE_CHANNEL_DOWN -> -1
                else -> when (event.key) {
                    Key.DirectionDown, Key.MediaNext -> 1
                    Key.DirectionUp, Key.MediaPrevious -> -1
                    else -> return@onPreviewKeyEvent false
                }
            }
            if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) vm.step(delta)
            true
        },
    ) {
        AndroidView(
            factory = vm.engine::createView,
            update = vm.engine::attachView,
            onRelease = vm.engine::detachView,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.matchParentSize().focusRequester(focus)
                .clickable(onClickLabel = "Список каналов") { showChannels = true },
        )
        if (showName || vm.buffering) {
            Column(
                Modifier.align(Alignment.TopStart).padding(22.dp)
                    .background(Palette.Surface.copy(alpha = 0.93f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(channel.name, style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                Text(
                    if (vm.buffering) "Подключаемся к эфиру…" else "Прямой эфир",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.TextDim,
                )
            }
        }
        if (error != null) {
            Column(
                Modifier.align(Alignment.Center).background(Palette.Surface, RoundedCornerShape(14.dp)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(error, style = MaterialTheme.typography.titleLarge, color = Palette.Text)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val openChannels = { showChannels = true }
                    ActionButton("Повторить", vm::play, Modifier.focusRequester(retryFocus))
                    ActionButton("Каналы", openChannels)
                }
            }
        }
    }

    if (showChannels) {
        Dialog(onDismissRequest = { showChannels = false }) {
            Column(
                Modifier.fillMaxWidth().fillMaxHeight(0.82f)
                    .background(Palette.Surface, RoundedCornerShape(14.dp)).padding(18.dp),
            ) {
                Text(
                    channel.category,
                    style = MaterialTheme.typography.titleLarge,
                    color = Palette.Text,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                TvChannelList(vm.channels, channel.url, Modifier.weight(1f)) {
                    vm.select(it)
                    showChannels = false
                }
            }
        }
    }
}
