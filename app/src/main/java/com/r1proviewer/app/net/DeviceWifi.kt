package com.r1proviewer.app.net

import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest

/**
 * Cómo pide la app la red del intercomunicador: usa el Wi-Fi al que el usuario conectó el
 * teléfono, SIN exigir internet (así Android no manda el tráfico por datos móviles).
 *
 * Nota: se probó una conexión automática (WifiNetworkSpecifier) y en el Xiaomi del usuario se
 * quedaba "intentando conectar" incluso estando ya conectado; se quitó a pedido del usuario.
 */
object DeviceWifi {
    fun request(@Suppress("UNUSED_PARAMETER") c: Context): NetworkRequest =
        NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
}
