package tv.citylink.app.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient

/**
 * ExoPlayer + MediaSession. MediaSession делает плеер видимым системе: кнопки
 * пульта, голос и Home Assistant шлют play/pause/next/prev. Фоновое воспроизведение
 * не нужно (по Home — пауза), поэтому без MediaSessionService.
 */
@OptIn(UnstableApi::class)
class ExoEngine(
    private val context: Context,
    private val okHttp: OkHttpClient,
    mono: Boolean,
    private val liveTv: Boolean = false,
    private val phoneAudioFocus: Boolean = false,
) : PlaybackEngine {
    private var listener: EngineListener? = null
    private var monoOn = mono
    private var lastUrl: String? = null

    // Объявлен ДО exo: build() в инициализаторе exo использует его (порядок инициализации Kotlin)
    private val exoListener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> listener?.onBuffering(true)
                Player.STATE_READY -> listener?.onBuffering(false)
                Player.STATE_ENDED -> { listener?.onBuffering(false); listener?.onEnded() }
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            listener?.onPlayingChanged(isPlaying)
        }

        override fun onPlayerError(error: PlaybackException) {
            listener?.onError(classify(error))
        }
    }

    private var exo: ExoPlayer = build(monoOn)
    private val _player = MutableStateFlow<Player>(exo)

    /** Текущий экземпляр плеера — к нему привязывается PlayerView (меняется при переключении моно). */
    val player: StateFlow<Player> = _player.asStateFlow()

    private var session: MediaSession = MediaSession.Builder(context, forwarding(exo)).build()

    override val positionMs: Long get() = exo.currentPosition.coerceAtLeast(0)
    override val durationMs: Long get() = exo.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
    override val isPlaying: Boolean get() = exo.isPlaying || (exo.playWhenReady && exo.playbackState == Player.STATE_BUFFERING)

    override fun attach(l: EngineListener) { listener = l }

    override fun load(url: String, startMs: Long) {
        lastUrl = url
        val item = MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build()
        exo.setMediaItem(item, startMs)
        exo.prepare()
        exo.playWhenReady = true
    }

    /** TIME_UNSET выбирает позицию эфира из манифеста HLS. */
    fun loadLive(url: String) = load(url, C.TIME_UNSET)

    override fun play() {
        if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
        exo.play()
    }

    override fun pause() = exo.pause()
    override fun seekTo(ms: Long) = exo.seekTo(ms)

    override fun retry() {
        exo.prepare()
        exo.playWhenReady = true
    }

    override fun setSpeed(speed: Float) = exo.setPlaybackSpeed(speed)

    override fun setMono(on: Boolean) {
        if (on == monoOn) return
        monoOn = on
        val pos = positionMs
        val playing = exo.playWhenReady
        val speed = exo.playbackParameters.speed
        exo.release()
        exo = build(on)
        exo.setPlaybackSpeed(speed)
        session.player = forwarding(exo)
        _player.value = exo
        lastUrl?.let { url ->
            exo.setMediaItem(MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build(), pos)
            exo.prepare()
            exo.playWhenReady = playing
        }
    }

    override fun release() {
        session.release()
        exo.release()
    }

    private fun build(mono: Boolean): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>,
            ) {
                val sink = if (mono) monoSink() else audioSink
                out.add(MediaCodecAudioRenderer(context, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, sink))
                if (liveTv) out.add(Mp2AudioRenderer(eventHandler, eventListener, sink))
            }
        }.setEnableDecoderFallback(true)
        if (liveTv) renderers.configureTvVideoDecoder()

        val dataSource = OkHttpDataSource.Factory(okHttp)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
            .build()

        return ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
            .setLoadControl(loadControl)
            .setHandleAudioBecomingNoisy(true)
            .apply {
                if (phoneAudioFocus) setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
            }
            .build()
            .also { it.addListener(exoListener) }
    }

    /** Даунмикс всех каналов в моно и дублирование в оба выхода (аналог ffmpeg -ac 1). */
    private fun monoSink(): AudioSink {
        val mixer = ChannelMixingAudioProcessor()
        for (n in 1..8) mixer.putChannelMixingMatrix(ChannelMixingMatrix(n, 2, monoCoefficients(n)))
        return DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf<AudioProcessor>(mixer))
            .build()
    }

    /** Next/Prev из MediaSession (пульт, голос, Home Assistant) → в ViewModel плеера. */
    private fun forwarding(p: ExoPlayer): Player = object : ForwardingPlayer(p) {
        override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon()
            .addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            .build()

        override fun isCommandAvailable(command: Int): Boolean = when (command) {
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> true
            else -> super.isCommandAvailable(command)
        }

        override fun hasNextMediaItem() = true
        override fun hasPreviousMediaItem() = true
        override fun seekToNext() { listener?.onMediaNext() }
        override fun seekToNextMediaItem() { listener?.onMediaNext() }
        override fun seekToPrevious() { listener?.onMediaPrev() }
        override fun seekToPreviousMediaItem() { listener?.onMediaPrev() }
    }

    companion object {
        fun classify(e: PlaybackException): EngineError = when (e.errorCode) {
            in 2000..2999, // IO: сеть, HTTP, таймауты
            in 3000..3999, // парсинг манифеста/контейнера — обычно битый ответ источника
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> EngineError.SOURCE
            in 4000..5999 -> EngineError.DECODER
            else -> EngineError.OTHER
        }

        /**
         * Коэффициенты N→2 (row-major по входным каналам): каждый выход = взвешенная
         * сумма всех входов. Для 5.1: центр (голос) весомее, LFE не подмешиваем.
         * Сумма весов = 1 — без клиппинга.
         */
        fun monoCoefficients(n: Int): FloatArray {
            val w = FloatArray(n) { i ->
                when {
                    n <= 2 -> 1f
                    i == 0 || i == 1 -> 1f // L, R
                    i == 2 -> 1.414f // C
                    i == 3 && n >= 6 -> 0f // LFE
                    else -> 0.707f // surround
                }
            }
            val sum = w.sum()
            return FloatArray(n * 2) { idx -> w[idx / 2] / sum }
        }
    }
}
