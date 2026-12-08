package tv.citylink.app.player

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.PlayerView
import okhttp3.OkHttpClient
import tv.citylink.app.R

internal interface TvPlayback {
    var onFirstFrame: (() -> Unit)?
    fun attach(listener: EngineListener)
    fun loadLive(url: String)
    fun pause()
    fun release()
    fun createView(context: Context): View
    fun attachView(view: View)
    fun detachView(view: View)
}

@OptIn(UnstableApi::class)
internal class ExoTvPlayback(context: Context, client: OkHttpClient, private val preview: Boolean) : TvPlayback {
    private val engine = if (preview) null else ExoEngine(context, client, mono = false, liveTv = true)
    private val player = engine?.player?.value ?: ExoPlayer.Builder(
        context, DefaultRenderersFactory(context).configureTvVideoDecoder(),
    )
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(OkHttpDataSource.Factory(client))
                .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0)),
        )
        .setLoadControl(
            DefaultLoadControl.Builder().setBufferDurationsMs(1500, 7000, 500, 1000).build(),
        )
        .build()
        .apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                .setMaxVideoSizeSd()
                .build()
        }
    private var listener: EngineListener? = null
    private var boundView: PlayerView? = null
    private var released = false
    override var onFirstFrame: (() -> Unit)? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                onFirstFrame?.invoke()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (preview) listener?.onError(ExoEngine.classify(error))
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (preview && state == Player.STATE_ENDED) listener?.onEnded()
            }
        })
    }

    override fun attach(listener: EngineListener) {
        this.listener = listener
        engine?.attach(listener)
    }

    override fun loadLive(url: String) {
        if (engine != null) {
            engine.loadLive(url)
        } else {
            player.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build())
            player.prepare()
            player.playWhenReady = true
        }
    }

    override fun pause() = player.pause()

    override fun createView(context: Context): View =
        (if (preview) LayoutInflater.from(context).inflate(R.layout.tv_preview_player, null) as PlayerView
        else PlayerView(context)).apply {
            useController = false
            keepScreenOn = !preview
            isFocusable = false
            setKeepContentOnPlayerReset(false)
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        }

    override fun attachView(view: View) {
        if (released || boundView === view) return
        boundView?.player = null
        boundView = (view as PlayerView).also { it.player = player }
    }

    override fun detachView(view: View) {
        if (boundView !== view) return
        boundView?.player = null
        boundView = null
    }

    override fun release() {
        released = true
        boundView?.let(::detachView)
        onFirstFrame = null
        listener = null
        if (engine != null) engine.release() else player.release()
    }
}
