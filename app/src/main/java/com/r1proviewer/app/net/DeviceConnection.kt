package com.r1proviewer.app.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

const val DEVICE_HOST = "192.168.1.254"
const val BASE_URL = "http://$DEVICE_HOST"

sealed interface ConnState {
    /** Todavía no hay ninguna red Wi-Fi disponible para la app. */
    data object Searching : ConnState
    /** Hay Wi-Fi; comprobando que responde 192.168.1.254. */
    data object Checking : ConnState
    data object Ready : ConnState
    data class NotReachable(val reason: String) : ConnState
}

/**
 * Pide a Android la red Wi-Fi SIN exigir internet y vincula todo el proceso a ella.
 * Así MIUI/HyperOS no manda el tráfico por datos móviles ni suelta la red "sin internet"
 * mientras la app esté abierta.
 */
class DeviceConnection(context: Context, private val scope: CoroutineScope) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)

    private val _state = MutableStateFlow<ConnState>(ConnState.Searching)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    @Volatile var network: Network? = null
        private set

    /** Cliente HTTP cuyos sockets salen siempre por el Wi-Fi del intercomunicador. */
    @Volatile var client: OkHttpClient = buildClient(null)
        private set

    private var callback: ConnectivityManager.NetworkCallback? = null
    private var probeJob: Job? = null

    fun start() {
        if (callback != null) return
        _state.value = ConnState.Searching
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) = attach(n)
            override fun onLost(n: Network) {
                if (n == network) detach()
            }
        }
        callback = cb
        cm.requestNetwork(request, cb)
    }

    fun stop() {
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
        detach()
    }

    /** Botón "Reconectar": si no hay red, vuelve a pedirla; si la hay, vuelve a comprobar. */
    fun reconnect() {
        if (network == null) {
            stop(); start()
        } else {
            probe()
        }
    }

    private fun attach(n: Network) {
        network = n
        cm.bindProcessToNetwork(n)
        client = buildClient(n)
        probe()
    }

    private fun detach() {
        if (network != null) com.r1proviewer.app.AppLog.info("Wi-Fi del intercomunicador perdido")
        probeJob?.cancel()
        network = null
        cm.bindProcessToNetwork(null)
        client = buildClient(null)
        _state.value = ConnState.Searching
    }

    private fun probe() {
        probeJob?.cancel()
        probeJob = scope.launch(Dispatchers.IO) {
            _state.value = ConnState.Checking
            val c = client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
            val error: String? = try {
                // 3016 = heartbeat Novatek: lo que RoadCam manda constantemente; inofensivo.
                c.newCall(Request.Builder().url("$BASE_URL/?custom=1&cmd=3016").build())
                    .execute().use { null }
            } catch (e: IOException) {
                friendlyError(e) + gatewayHint()
            }
            _state.value = if (error == null) ConnState.Ready else ConnState.NotReachable(error)
            com.r1proviewer.app.AppLog.info(if (error == null) "Conexión OK (${describe()})" else "Conexión falló: $error")
        }
    }

    private fun linkProps(): LinkProperties? = network?.let { cm.getLinkProperties(it) }

    private fun gateways(): List<String> =
        linkProps()?.routes?.filter { it.hasGateway() }?.mapNotNull { it.gateway?.hostAddress } ?: emptyList()

    private fun gatewayHint(): String {
        val gws = gateways()
        return if (gws.isNotEmpty() && DEVICE_HOST !in gws)
            "\n\nOjo: el Wi-Fi al que está conectado el teléfono usa el router ${gws.joinToString()}; " +
                "el del intercomunicador es $DEVICE_HOST. Probablemente estás en otra red Wi-Fi."
        else ""
    }

    fun describe(): String {
        val n = network ?: return "sin red Wi-Fi asignada a la app"
        val lp = cm.getLinkProperties(n)
        val caps = cm.getNetworkCapabilities(n)
        return buildString {
            append("iface=").append(lp?.interfaceName)
            append(", IP=").append(lp?.linkAddresses?.joinToString())
            append(", gateway=").append(gateways())
            append(", internet=").append(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            append(", validada=").append(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        }
    }

    private fun buildClient(n: Network?): OkHttpClient = OkHttpClient.Builder().apply {
        if (n != null) socketFactory(n.socketFactory)
        connectTimeout(6, TimeUnit.SECONDS)
        readTimeout(25, TimeUnit.SECONDS)
        retryOnConnectionFailure(true)
        // Pocas conexiones simultáneas: el servidor embebido de Novatek es frágil.
        connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
    }.build()
}
