package tv.citylink.app.ui.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import tv.citylink.app.player.EngineError
import tv.citylink.app.player.EngineListener
import tv.citylink.app.player.TvPlayback
import tv.citylink.app.player.createTvPlayback
import tv.citylink.app.ui.LocalAppContainer

@Composable
internal fun TvChannelPreview(url: String) = key(url) {
    val context = LocalContext.current.applicationContext
    val client = LocalAppContainer.current.okHttp
    var playback by remember { mutableStateOf<TvPlayback?>(null) }
    var rendered by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { playback?.release() }
    }
    LaunchedEffect(Unit) {
        // Быстрая прокрутка списка не открывает потоки.
        delay(1_000)
        val engine = createTvPlayback(context, client, preview = true)
        engine.onFirstFrame = { rendered = true }
        engine.attach(object : EngineListener {
            override fun onError(error: EngineError) { failed = true }
            override fun onEnded() { failed = true }
            override fun onBuffering(buffering: Boolean) = Unit
            override fun onPlayingChanged(playing: Boolean) = Unit
            override fun onMediaNext() = Unit
            override fun onMediaPrev() = Unit
        })
        playback = engine
        engine.loadLive(url)
    }

    Box(Modifier.fillMaxSize()) {
        playback?.let { player ->
            AndroidView(
                factory = player::createView,
                update = player::attachView,
                onRelease = player::detachView,
                modifier = Modifier.fillMaxSize(),
            )
        }
        when {
            failed -> TvPreviewMessage("Превью недоступно")
            !rendered -> TvPreviewMessage("Подключаем превью…")
        }
    }
}
