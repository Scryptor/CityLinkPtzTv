package tv.citylink.app.player

enum class EngineError {
    /** Сеть/HTTP источника — имеет смысл переключиться на прокси. */
    SOURCE,
    /** Декодер/рендерер — повторить prepare(). */
    DECODER,
    OTHER,
}

interface EngineListener {
    fun onBuffering(buffering: Boolean)
    fun onPlayingChanged(playing: Boolean)
    fun onEnded()
    fun onError(error: EngineError)
    /** Next/Prev с пульта, голосом или из Home Assistant (через MediaSession). */
    fun onMediaNext()
    fun onMediaPrev()
}

/** Абстракция над ExoPlayer — ViewModel плеера тестируется без Android. */
interface PlaybackEngine {
    val positionMs: Long
    val durationMs: Long
    val isPlaying: Boolean
    fun attach(l: EngineListener)
    fun load(url: String, startMs: Long)
    fun play()
    fun pause()
    fun seekTo(ms: Long)
    fun retry()
    fun setSpeed(speed: Float)
    /** Пересоздаёт аудио-тракт с даунмиксом в моно, позиция сохраняется. */
    fun setMono(on: Boolean)
    fun release()
}
