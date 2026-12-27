package tv.citylink.app.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import okhttp3.OkHttpClient

internal enum class CameraAudio { Checking, None, Available, Unsupported }

internal sealed interface CameraEvent {
    data class Playlist(val sequence: Long, val count: Int, val targetMs: Long, val ended: Boolean) : CameraEvent
    data class Tracks(val audio: CameraAudio) : CameraEvent
    data class Buffering(val active: Boolean) : CameraEvent
    data object Frame : CameraEvent
    data object Noisy : CameraEvent
    data class Failure(val denied: Boolean = false) : CameraEvent
}

internal interface CameraPlayback {
    val player: Player? get() = null
    fun load(url: String, onEvent: (CameraEvent) -> Unit)
    fun setSound(enabled: Boolean)
    fun stop()
    fun release()
}

/** Один плеер на экран, без MediaSession фильмов, сохранения позиции и кеша эфира. */
@OptIn(UnstableApi::class)
internal class ExoCameraPlayback(context: Context, client: OkHttpClient) : CameraPlayback {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var audioFocus: AudioFocusRequest? = null
    private var listener: Player.Listener? = null
    private var released = false
    override val player = ExoPlayer.Builder(context)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(OkHttpDataSource.Factory(client))
                .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(0)),
        )
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(1500, 9000, 500, 1000).build())
        .build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_OFF
            setHandleAudioBecomingNoisy(true)
        }

    override fun load(url: String, onEvent: (CameraEvent) -> Unit) {
        if (released) return
        val callbacks = object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                val list = (player.currentManifest as? HlsManifest)?.mediaPlaylist ?: return
                onEvent(CameraEvent.Playlist(list.mediaSequence, list.segments.size, list.targetDurationUs / 1000, list.hasEndTag))
            }

            override fun onRenderedFirstFrame() = onEvent(CameraEvent.Frame)

            override fun onTracksChanged(tracks: Tracks) {
                if (tracks.isEmpty) return
                val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                val status = when {
                    audio.isEmpty() -> CameraAudio.None
                    audio.any { it.isSelected && it.isSupported } -> CameraAudio.Available
                    else -> CameraAudio.Unsupported
                }
                onEvent(CameraEvent.Tracks(status))
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> onEvent(CameraEvent.Buffering(true))
                    Player.STATE_READY -> onEvent(CameraEvent.Buffering(false))
                    Player.STATE_ENDED -> onEvent(CameraEvent.Failure())
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                    onEvent(CameraEvent.Noisy)
                    if (listener === this) player.play()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val code = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
                onEvent(CameraEvent.Failure(denied = code == 401 || code == 403))
            }
        }
        listener = callbacks
        player.addListener(callbacks)
        player.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build())
        player.prepare()
        player.play()
    }

    /** Не запрашиваем аудиофокус для камер без звука. При его потере видео продолжает идти. */
    override fun setSound(enabled: Boolean) {
        if (released) return
        if (!enabled) {
            player.volume = 0f
            val previous = audioFocus
            audioFocus = null
            previous?.let { audioManager?.abandonAudioFocusRequest(it) }
            return
        }
        if (audioFocus != null) return
        lateinit var request: AudioFocusRequest
        request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build(),
            )
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change ->
                if (audioFocus === request && !released) {
                    player.volume = if (change == AudioManager.AUDIOFOCUS_GAIN) 1f else 0f
                }
            }
            .build()
        if (audioManager?.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            audioFocus = request
            player.volume = 1f
        }
    }

    override fun stop() {
        if (released) return
        listener?.let(player::removeListener)
        listener = null
        setSound(false)
        player.stop()
        player.clearMediaItems()
    }

    override fun release() {
        if (released) return
        stop()
        released = true
        player.release()
    }
}
