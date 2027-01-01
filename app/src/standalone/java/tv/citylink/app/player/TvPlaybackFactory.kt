package tv.citylink.app.player

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import okhttp3.OkHttpClient
import tv.citylink.app.ui.components.isTelevisionDevice

// Некоторые приставки с обычным Android не объявляют Leanback. X4Q распознаём
// и на прошивках, которые сообщают о наличии сенсорного экрана.
internal fun preferVlcForTv(abi: String?, television: Boolean, x4q: Boolean, touchscreen: Boolean): Boolean =
    (abi == "arm64-v8a" || abi == "armeabi-v7a") && (television || x4q || !touchscreen)

internal fun createTvPlayback(context: Context, client: OkHttpClient, preview: Boolean = false): TvPlayback {
    val preferVlc = preferVlcForTv(
        abi = Build.SUPPORTED_ABIS.firstOrNull(),
        television = context.isTelevisionDevice(),
        x4q = isUgoosX4q(),
        touchscreen = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
            context.resources.configuration.touchscreen != Configuration.TOUCHSCREEN_NOTOUCH,
    )
    if (preferVlc) VlcTvPlayback.create(context, preview)?.let { return it }
    return ExoTvPlayback(context, client, preview)
}
