package tv.citylink.app.camera

internal enum class StreamHealth { Connecting, Live, Ended, Stalled }

/** Наблюдает уже загруженный плеером плейлист. Второе подключение к камере не требуется. */
internal class CameraStreamHealth(private val now: () -> Long) {
    private val started = now()
    private var lastChange = started
    private var lastSequence: Long? = null
    private var advanced = false
    private var ended = false
    private var empty = false
    private var bufferingSince: Long? = null
    private var staleAfter = 30_000L
    var hasFrame = false
        private set

    fun frame() {
        // Первый кадр возможен до STATE_READY. Даём на выход из буферизации полный интервал.
        if (!hasFrame && bufferingSince != null) bufferingSince = now()
        hasFrame = true
    }

    fun buffering(active: Boolean) {
        bufferingSince = if (active) bufferingSince ?: now() else null
    }

    fun playlist(sequence: Long, count: Int, targetMs: Long, ended: Boolean) {
        this.ended = ended
        empty = count == 0
        staleAfter = if (targetMs > 0) 3 * targetMs else 30_000L
        val edge = sequence + count
        val previous = lastSequence
        if (previous == null || edge > previous) {
            advanced = previous != null
            lastChange = now()
            lastSequence = edge
        }
    }

    fun status(): StreamHealth {
        val time = now()
        return when {
            ended -> StreamHealth.Ended
            empty || (!hasFrame && time - started >= 12_000) -> StreamHealth.Stalled
            time - lastChange >= staleAfter -> StreamHealth.Stalled
            bufferingSince?.let { time - it >= staleAfter } == true -> StreamHealth.Stalled
            hasFrame && advanced && bufferingSince == null -> StreamHealth.Live
            else -> StreamHealth.Connecting
        }
    }
}
