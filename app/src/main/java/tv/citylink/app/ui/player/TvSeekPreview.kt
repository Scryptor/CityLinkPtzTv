package tv.citylink.app.ui.player

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import tv.citylink.app.player.preview.PreviewFrames
import tv.citylink.app.player.preview.PreviewSession

/** Прозрачный для событий пульта слой между основным видео и шкалой перемотки. */
@Composable
internal fun TvSeekPreview(
    client: OkHttpClient,
    url: String?,
    targetMs: Long?,
    positionMs: Long,
    ready: Boolean = false,
) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (url == null || !lifecycle.isAtLeast(Lifecycle.State.STARTED)) return
    val frames = remember(client, url) { PreviewFrames(url, client) }
    // После буферизации готовим индекс даже на паузе. Кадры запрашиваем только со стрелки.
    val scope = rememberCoroutineScope()
    if (ready) {
        LifecycleStartEffect(frames) {
            val job = scope.launch {
                delay(1_000)
                frames.prepare()
            }
            onStopOrDispose { job.cancel() }
        }
    }
    if (targetMs == null) return

    key(frames) {
        val session = remember { PreviewSession(targetMs, positionMs, SystemClock::elapsedRealtime) }
        SideEffect { session.moveTo(targetMs) }
        var image by remember { mutableStateOf<Pair<Long, Bitmap>?>(null) }
        LifecycleStartEffect(session) {
            val job = scope.launch { frames.display(session) { time, bitmap -> image = time to bitmap } }
            onStopOrDispose {
                job.cancel()
                image = null
            }
        }

        // Не мигаем при каждом повторе стрелки. Затемняем, если новая картинка запоздала.
        val still = image?.second
        var waiting by remember(image) { mutableStateOf(still == null) }
        LaunchedEffect(image) {
            delay(320)
            waiting = true
        }
        if (still != null) {
            Image(
                bitmap = remember(still) { still.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().background(Color.Black),
            )
        }
        if (waiting && image?.first != targetMs) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .28f)))
    }
}
