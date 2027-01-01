package tv.citylink.app.ai

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.produceIn
import tv.citylink.app.data.AiKeyPhase
import tv.citylink.app.data.AiKeyTransfer
import tv.citylink.app.data.AiKeyTransferState
import tv.citylink.app.data.AiModel
import tv.citylink.app.data.AiReviewError
import tv.citylink.app.lists.api.KeyHttpServer
import tv.citylink.app.lists.api.localNetwork

internal class LocalKeyTransfer(
    private val context: Context,
    private val configure: suspend (String, AiModel) -> Unit,
) : AiKeyTransfer {
    override suspend fun receive(model: AiModel, show: (AiKeyTransferState) -> Unit) {
        try {
            withContext(Dispatchers.IO) { receiveOnLan(model, show) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiReviewError) {
            throw e
        } catch (_: Exception) {
            throw AiReviewError("Не удалось открыть страницу. Проверьте подключение к домашней сети.")
        }
    }

    private suspend fun receiveOnLan(model: AiModel, show: (AiKeyTransferState) -> Unit) = coroutineScope {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: throw AiReviewError(OFFLINE)
        val networks = manager.localNetwork().distinctUntilChanged().produceIn(this)
        try {
            val network = withTimeoutOrNull(4_000) {
                var current = networks.receive()
                while (current == null) current = networks.receive()
                current
            } ?: throw AiReviewError(OFFLINE)
            val monitor = launch {
                networks.receive()
                throw AiReviewError("Подключение изменилось. Обновите код.")
            }
            try {
                val progress = MutableStateFlow(Progress(AiKeyPhase.WAITING, null))
                val session = KeySetupSession(model, configure) { phase, problem ->
                    progress.value = Progress(phase, problem)
                }
                val asset: (String) -> ByteArray = { name ->
                    context.assets.open("key-setup/$name").use { it.readBytes() }
                }
                KeyHttpServer(network, asset, session::submit).use { server ->
                    val bits = Encoder.encode(server.url + "/#" + session.secret, ErrorCorrectionLevel.M).matrix
                    val qr = Array(bits.height) { y -> BooleanArray(bits.width) { x -> bits[x, y].toInt() == 1 } }
                    val initial = AiKeyTransferState(server.url, qr, session.code, SystemClock.elapsedRealtime() + LIFETIME)
                    withTimeoutOrNull(LIFETIME) {
                        val updates = launch(Dispatchers.Main) {
                            progress.collectLatest {
                                show(initial.copy(phase = it.phase, problem = it.problem))
                                if (it.phase == AiKeyPhase.CONNECTED) {
                                    delay(18_000)
                                    show(initial.copy(phase = AiKeyPhase.DISCONNECTED))
                                }
                            }
                        }
                        try { server.serve() } finally { updates.cancel() }
                    } ?: throw AiReviewError("Время ожидания истекло. Обновите код.")
                    if (!session.saved) throw AiReviewError(KeySetupSession.LOCKED)
                }
            } finally {
                monitor.cancel()
            }
        } finally {
            networks.cancel()
        }
    }

    // Each heartbeat resets the disconnect timer even when the visible message stays the same.
    private class Progress(val phase: AiKeyPhase, val problem: String?)

    private companion object {
        const val LIFETIME = 300_000L
        const val OFFLINE = "Подключите телевизор к домашней сети по Wi-Fi или кабелю."
    }
}
