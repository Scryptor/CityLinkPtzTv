package tv.citylink.app.player

import android.content.Context
import okhttp3.OkHttpClient

internal fun createTvPlayback(context: Context, client: OkHttpClient, preview: Boolean = false): TvPlayback =
    ExoTvPlayback(context, client, preview)
