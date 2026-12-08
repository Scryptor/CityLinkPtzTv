package tv.citylink.app.ui.components

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

@Composable
internal fun isTelevision(): Boolean {
    val mode = LocalConfiguration.current.uiMode
    val context = LocalContext.current
    return remember(mode, context) { context.isTelevisionDevice() }
}

internal fun Context.isTelevisionDevice(): Boolean =
    (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION ||
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

/** Добавляет касания к TV-контролу, сохраняя его обработку фокуса, клавиш и доступности. */
internal fun Modifier.onTouchClick(onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier = composed {
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    pointerInput(onLongClick != null) {
        detectTapGestures(
            onTap = { click() },
            onLongPress = if (onLongClick == null) null else { { longClick?.invoke() } },
        )
    }
}
