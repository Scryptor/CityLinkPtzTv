package tv.citylink.app.ui.cameras

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private class PendingPress {
    val press = CameraOkPress()
    var timer: Job? = null

    fun cancel() {
        timer?.cancel()
        press.cancel()
    }
}

@Composable
internal fun Modifier.cameraKeys(
    onOk: () -> Unit,
    onHold: (() -> Unit)?,
    onArrow: (KeyEvent) -> Boolean,
): Modifier {
    val pending = remember { PendingPress() }
    val scope = rememberCoroutineScope()
    val timeout = LocalViewConfiguration.current.longPressTimeoutMillis
    return onFocusChanged { if (!it.hasFocus) pending.cancel() }.onPreviewKeyEvent { e ->
        if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) {
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            pending.cancel()
            return@onPreviewKeyEvent onArrow(e)
        }
        val native = e.nativeKeyEvent
        val press = pending.press
        if (e.type == KeyEventType.KeyDown) {
            if (native.repeatCount == 0 && press.down() && onHold != null) {
                pending.timer = scope.launch {
                    delay(timeout)
                    if (press.hold()) onHold()
                }
            } else if (native.repeatCount > 0 && onHold != null && press.hold()) {
                onHold()
            }
        } else if (e.type == KeyEventType.KeyUp) {
            pending.timer?.cancel()
            if (native.isCanceled) pending.cancel()
            when (press.up(held = onHold != null && native.eventTime - native.downTime >= timeout)) {
                CameraOkAction.Open -> onOk()
                CameraOkAction.Toggle -> onHold?.invoke()
                CameraOkAction.None -> Unit
            }
        }
        true
    }
}
