package tv.citylink.app.lists.api

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import java.io.IOException
import java.net.Inet4Address
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import tv.citylink.app.data.ListApiControl
import tv.citylink.app.data.ListApiStatus
import tv.citylink.app.player.isUgoosX4q
import tv.citylink.app.ui.components.isTelevisionDevice

/** Слушаем только домашнюю сеть, пока приложение видно. При смене сети сначала закрываем старые сокеты. */
internal class ListLanController(
    context: Context,
    scope: CoroutineScope,
    factory: (changed: () -> Unit) -> ListApi,
) : ListApiControl, DefaultLifecycleObserver {
    private val prefs = context.getSharedPreferences("list_api", Context.MODE_PRIVATE)
    // Некоторые приставки определяют себя как обычное устройство Android без Leanback.
    private val enabled = MutableStateFlow(prefs.getBoolean("enabled", context.isTelevisionDevice() || isUgoosX4q()))
    private val visible = MutableStateFlow(false)
    private val state = MutableStateFlow(ListApiStatus(enabled.value))
    private val revision = MutableStateFlow(0L)
    override val status = state.asStateFlow()
    override val changes = revision.asStateFlow()

    init {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val api by lazy { factory { revision.update { it + 1 } } }
        scope.launch(Dispatchers.IO) {
            combine(visible, enabled) { open, on -> open && on }.distinctUntilChanged().collectLatest { active ->
                state.value = ListApiStatus(enabled.value)
                if (!active) return@collectLatest
                if (manager == null) {
                    state.value = ListApiStatus(true, problem = "Нет подключения к сети")
                    return@collectLatest
                }
                manager.localNetwork().distinctUntilChanged().collectLatest { network ->
                    if (network == null) {
                        state.value = ListApiStatus(true, problem = "Подключите телевизор к домашней сети")
                    } else {
                        listen(network, api)
                    }
                }
            }
        }
    }

    private suspend fun listen(network: ListNetwork, api: ListApi) {
        while (currentCoroutineContext().isActive) {
            try {
                ListHttpServer(network, handle = api::handle).use { server ->
                    state.value = ListApiStatus(true, server.url)
                    server.serve()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (e is IOException) "Порт ${ListHttpServer.PORT} недоступен"
                    else "Не удалось запустить API"
                state.value = ListApiStatus(true, problem = message)
            }
            delay(10_000)
        }
    }

    override fun onStart(owner: LifecycleOwner) { visible.value = true }
    override fun onStop(owner: LifecycleOwner) { visible.value = false }

    override fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("enabled", enabled).apply()
        this.enabled.value = enabled
    }
}

internal fun ConnectivityManager.localNetwork(): Flow<ListNetwork?> = callbackFlow {
    val callback = object : ConnectivityManager.NetworkCallback() {
        private var active: Network? = null
        private var allowed = false
        private var binding: ListNetwork? = null

        override fun onAvailable(network: Network) {
            active = network
            allowed = false
            binding = null
            trySend(null)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (active != network) return
            allowed = with(caps) {
                (hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
                    !hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    !hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            }
            trySend(binding.takeIf { allowed })
        }

        override fun onLinkPropertiesChanged(network: Network, props: LinkProperties) {
            if (active != network) return
            binding = props.linkAddresses.firstNotNullOfOrNull {
                val ip = it.address as? Inet4Address ?: return@firstNotNullOfOrNull null
                if (ip.isSiteLocalAddress && it.prefixLength in 1..32) ListNetwork(ip, it.prefixLength) else null
            }
            trySend(binding.takeIf { allowed })
        }

        override fun onLost(network: Network) {
            if (network == active) {
                active = null
                trySend(null)
            }
        }
    }
    registerDefaultNetworkCallback(callback)
    awaitClose { unregisterNetworkCallback(callback) }
}.retryWhen { cause, _ ->
    if (cause is CancellationException) return@retryWhen false
    emit(null)
    delay(10_000)
    true
}
