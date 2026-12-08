package tv.citylink.app.player

import android.content.Context
import okhttp3.OkHttpClient

internal fun createTvPlayback(context: Context, client: OkHttpClient, preview: Boolean = false): TvPlayback =
    if (isUgoosX4q()) VlcTvPlayback.create(context, preview) ?: ExoTvPlayback(context, client, preview)
    else ExoTvPlayback(context, client, preview)
