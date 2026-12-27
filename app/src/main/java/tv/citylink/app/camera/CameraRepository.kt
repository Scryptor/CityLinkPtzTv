package tv.citylink.app.camera

import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException

/** Локальный идентификатор задаёт срок жизни сессии, в API его не передаём. */
internal class CameraRepository(private val sourceFactory: () -> CameraSource) {
    private val _state = MutableStateFlow<CameraListState>(CameraListState.Idle)
    val state = _state.asStateFlow()
    private var installation: String? = null
    private var session: CameraSource? = null
    private val pending = mutableSetOf<Job>()

    @Synchronized fun installationChanged(id: String) {
        if (installation != null && id != installation && _state.value != CameraListState.Offline) {
            reset(CameraListState.Idle)
        }
        installation = id
    }

    @Synchronized fun networkChanged(online: Boolean) {
        reset(if (online) CameraListState.Idle else CameraListState.Offline)
    }

    private fun reset(next: CameraListState) {
        session = null
        _state.value = next
        val old = pending.toList()
        pending.clear()
        old.forEach { it.cancel() }
    }

    suspend fun refresh() = coroutineScope {
        val job = coroutineContext.job
        val (source, offline) = synchronized(this@CameraRepository) {
            val wasOffline = _state.value == CameraListState.Offline
            reset(CameraListState.Loading)
            pending.add(job)
            sourceFactory().also { session = it } to wasOffline
        }
        try {
            val result = try {
                val rows = source.list()
                if (rows.isEmpty()) CameraListState.Empty else CameraListState.Ready(rows)
            } catch (e: HttpException) {
                if (e.denied) CameraListState.Denied else CameraListState.Failed
            } catch (_: IOException) {
                if (offline) CameraListState.Offline else CameraListState.Failed
            } catch (_: SerializationException) {
                CameraListState.Failed
            }
            ensureActive()
            synchronized(this@CameraRepository) {
                if (source === session) {
                    if (result !is CameraListState.Ready) session = null
                    _state.value = result
                }
            }
        } finally {
            synchronized(this@CameraRepository) {
                pending.remove(job)
                if (session === source && _state.value == CameraListState.Loading) reset(CameraListState.Idle)
            }
        }
    }

    /** Каждый запуск получает новую ссылку. Запрашиваем только камеры из последней выдачи. */
    suspend fun liveUrl(id: String): String? = coroutineScope {
        val job = coroutineContext.job
        val source = synchronized(this@CameraRepository) {
            val ready = _state.value as? CameraListState.Ready ?: return@coroutineScope null
            if (ready.items.none { it.id == id }) return@coroutineScope null
            checkNotNull(session).also { pending.add(job) }
        }
        try {
            val url = source.playlist(id)
            ensureActive()
            synchronized(this@CameraRepository) { url.takeIf { session === source } }
        } catch (e: HttpException) {
            if (e.denied) synchronized(this@CameraRepository) {
                // Отменённый выбор мог получить ответ уже после перехода к другой камере.
                job.ensureActive()
                pending.remove(job)
                if (session === source) reset(CameraListState.Denied)
            }
            null
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        } finally {
            synchronized(this@CameraRepository) { pending.remove(job) }
        }
    }

    private val HttpException.denied get() = code() == 401 || code() == 403
}
