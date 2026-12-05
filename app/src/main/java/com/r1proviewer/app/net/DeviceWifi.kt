package com.r1proviewer.app.net

import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier

/**
 * Cómo pide la app la red del intercomunicador.
 *  - Manual: usa el Wi-Fi al que el usuario conectó el teléfono (sin exigir internet).
 *  - Automática: la app se conecta sola a la red del R1 Pro (WifiNetworkSpecifier). Android
 *    pregunta la primera vez; la conexión es solo para esta app y se suelta al cerrarla.
 */
object DeviceWifi {
    data class Config(val auto: Boolean = false, val ssid: String = "", val pass: String = "") {
        val usable: Boolean get() = auto && ssid.isNotBlank() && pass.length >= 8
    }

    private fun prefs(c: Context) = c.getSharedPreferences("wifi", Context.MODE_PRIVATE)

    fun load(c: Context): Config = prefs(c).let {
        Config(it.getBoolean("auto", false), it.getString("ssid", "").orEmpty(), it.getString("pass", "").orEmpty())
    }

    fun save(c: Context, cfg: Config) = prefs(c).edit()
        .putBoolean("auto", cfg.auto).putString("ssid", cfg.ssid).putString("pass", cfg.pass).apply()

    fun request(c: Context): NetworkRequest {
        val cfg = load(c)
        val b = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        if (cfg.usable) {
            b.setNetworkSpecifier(
                WifiNetworkSpecifier.Builder().setSsid(cfg.ssid).setWpa2Passphrase(cfg.pass).build(),
            )
        }
        return b.build()
    }

    /** Respuesta de cmd 3029 → (SSID, clave). Busca las etiquetas por nombre porque el formato varía. */
    fun parseCredentials(xml: String): Pair<String?, String?> {
        val leaves = xmlLeaves(xml)
        val ssid = leaves.firstOrNull { it.first.contains("SSID", ignoreCase = true) }?.second
        val pass = leaves.firstOrNull { Regex("PASS|PWD|KEY", RegexOption.IGNORE_CASE).containsMatchIn(it.first) }?.second
        return ssid to pass
    }
}
