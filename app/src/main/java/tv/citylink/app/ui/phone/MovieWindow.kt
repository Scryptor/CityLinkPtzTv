package tv.citylink.app.ui.phone

import android.content.pm.ActivityInfo
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/** Ручной поворот действует только в открытом плеере. Системную блокировку не меняем. */
internal enum class MovieOrientation(val request: Int) {
    AUTO(ActivityInfo.SCREEN_ORIENTATION_USER),
    FULL(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
    INLINE(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);

    fun fullscreen(landscape: Boolean) = this == FULL || this == AUTO && landscape

    fun matchesSensor(degrees: Int): Boolean = when (this) {
        FULL -> degrees in 70..110 || degrees in 250..290
        INLINE -> degrees in 0..20 || degrees in 340..359
        AUTO -> false
    }
}

internal class MovieWindow(val fullscreen: Boolean, val toggle: () -> Unit)
internal val LocalMovieWindow = compositionLocalOf { MovieWindow(false) {} }

/** После ручного поворота отдаём управление системе, когда телефон повернули следом.
 * Иначе запрос AUTO немедленно отменит нажатие, пока телефон ещё в исходном положении. */
@Composable
internal fun FollowMovieRotation(mode: MovieOrientation, follow: () -> Unit) {
    val context = LocalContext.current
    val resume by rememberUpdatedState(follow)
    DisposableEffect(context, mode) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (mode.matchesSensor(orientation) &&
                    Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
                ) resume()
            }
        }
        if (listener.canDetectOrientation()) listener.enable()
        onDispose { listener.disable() }
    }
}
