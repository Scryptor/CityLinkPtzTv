package tv.citylink.app.player

import android.content.Context
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

internal class VlcTvPlayback private constructor(
    private val library: LibVLC,
    context: Context,
    private val preview: Boolean,
) : TvPlayback {
    private val player = MediaPlayer(library)
    private val handler = Handler(Looper.getMainLooper())
    private val firstFrameCheck = Runnable(::checkFirstFrame)
    private val mediaSession = if (preview) null else MediaSession(context, "CityLinkTV").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() { resume() }
            override fun onPause() { pause() }
            override fun onSkipToNext() { listener?.onMediaNext() }
            override fun onSkipToPrevious() { listener?.onMediaPrev() }
        }, handler)
        isActive = true
    }

    private var listener: EngineListener? = null
    private var boundView: VLCVideoLayout? = null
    private var media: Media? = null
    private var awaitView = false
    private var firstFrameDeadline = 0L
    private var rendered = false
    private var playbackState = PlaybackState.STATE_NONE
    private var released = false
    override var onFirstFrame: (() -> Unit)? = null

    override fun attach(listener: EngineListener) {
        this.listener = listener
    }

    override fun loadLive(url: String) {
        stopMedia()
        val stream = Media(library, Uri.parse(url)).apply {
            // Даже при успешном запуске Amlogic выдаёт артефакты и может подвесить X4Q.
            setHWDecoderEnabled(false, false)
            if (preview) addOption(":no-audio")
        }
        media = stream
        rendered = false
        setPlaybackState(PlaybackState.STATE_BUFFERING)
        player.setEventListener { event ->
            if (media !== stream) return@setEventListener
            when (event.type) {
                MediaPlayer.Event.Playing -> if (rendered) setPlaybackState(PlaybackState.STATE_PLAYING)
                MediaPlayer.Event.Buffering -> if (rendered && event.buffering < 100) {
                    setPlaybackState(PlaybackState.STATE_BUFFERING)
                } else if (rendered && player.isPlaying) {
                    setPlaybackState(PlaybackState.STATE_PLAYING)
                }
                MediaPlayer.Event.Paused -> setPlaybackState(PlaybackState.STATE_PAUSED)
                MediaPlayer.Event.EncounteredError -> {
                    handler.removeCallbacks(firstFrameCheck)
                    setPlaybackState(PlaybackState.STATE_ERROR)
                    listener?.onError(EngineError.SOURCE)
                }
                MediaPlayer.Event.EndReached -> {
                    handler.removeCallbacks(firstFrameCheck)
                    setPlaybackState(PlaybackState.STATE_STOPPED)
                    listener?.onEnded()
                }
            }
        }
        player.media = stream
        awaitView = boundView == null
        if (!awaitView) resume()
    }

    private fun resume() {
        if (media == null || boundView == null) return
        awaitView = false
        if (!rendered) {
            firstFrameDeadline = SystemClock.elapsedRealtime() + 15_000L
            handler.removeCallbacks(firstFrameCheck)
            handler.post(firstFrameCheck)
        }
        player.play()
    }

    override fun pause() {
        awaitView = false
        handler.removeCallbacks(firstFrameCheck)
        player.pause()
    }

    private fun checkFirstFrame() {
        val current = media ?: return
        if ((current.stats?.displayedPictures ?: 0) > 0) {
            rendered = true
            setPlaybackState(PlaybackState.STATE_PLAYING)
            onFirstFrame?.invoke()
        } else if (SystemClock.elapsedRealtime() < firstFrameDeadline) {
            handler.postDelayed(firstFrameCheck, 150L)
        } else {
            stopMedia()
            setPlaybackState(PlaybackState.STATE_ERROR)
            listener?.onError(EngineError.SOURCE)
        }
    }

    private fun setPlaybackState(state: Int) {
        val previous = playbackState
        if (previous == state) return
        playbackState = state
        val playing = state == PlaybackState.STATE_PLAYING
        mediaSession?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playing) 1f else 0f)
                .build(),
        )
        val buffering = state == PlaybackState.STATE_BUFFERING
        if ((previous == PlaybackState.STATE_BUFFERING) != buffering) listener?.onBuffering(buffering)
        if ((previous == PlaybackState.STATE_PLAYING) != playing) listener?.onPlayingChanged(playing)
    }

    override fun createView(context: Context): View = VLCVideoLayout(context).apply {
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        keepScreenOn = !preview
    }

    override fun attachView(view: View) {
        if (released || boundView === view) return
        boundView?.let(::detachView)
        boundView = view as VLCVideoLayout
        // X4Q can show a black TextureView on HDMI even while screencap sees decoded frames.
        // A SurfaceView gives the preview its own SurfaceFlinger layer.
        player.attachViews(view, null, false, false)
        if (awaitView) resume()
    }

    override fun detachView(view: View) {
        if (boundView !== view) return
        player.detachViews()
        boundView = null
    }

    private fun stopMedia() {
        handler.removeCallbacks(firstFrameCheck)
        player.setEventListener(null)
        media?.let {
            media = null
            player.stop()
            player.media = null
            it.release()
        }
    }

    override fun release() {
        if (released) return
        released = true
        stopMedia()
        boundView?.let(::detachView)
        mediaSession?.release()
        player.release()
        library.release()
        listener = null
        onFirstFrame = null
    }

    companion object {
        fun create(context: Context, preview: Boolean): VlcTvPlayback? {
            var library: LibVLC? = null
            return try {
                // LibVLC 3.6.1 вызывает System.exit при ошибке загрузки JNI.
                // Загружаем библиотеки заранее, чтобы вернуть управление ExoPlayer.
                System.loadLibrary("c++_shared")
                System.loadLibrary("vlc")
                System.loadLibrary("vlcjni")
                val core = LibVLC(context, mutableListOf("--network-caching=1800", "--no-video-title-show", "--stats"))
                library = core
                VlcTvPlayback(core, context, preview)
            } catch (error: RuntimeException) {
                library?.release()
                Log.w("CityLinkTvPlayback", "LibVLC initialization failed", error)
                null
            } catch (error: LinkageError) {
                library?.release()
                Log.w("CityLinkTvPlayback", "LibVLC native library unavailable", error)
                null
            }
        }
    }
}
