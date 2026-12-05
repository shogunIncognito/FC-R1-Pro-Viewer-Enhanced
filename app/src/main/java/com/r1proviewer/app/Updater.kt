package com.r1proviewer.app

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class UpdateInfo(val versionCode: Int, val name: String, val notes: String, val apkUrl: String)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class Ready(val info: UpdateInfo, val apk: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Busca versiones nuevas en GitHub Releases (repo configurado en gradle.properties → r1.updateRepo).
 * ÚNICA conexión de la app fuera del intercomunicador. Como la app está "amarrada" al Wi-Fi del
 * R1 Pro (sin internet), aquí se usa explícitamente la red con internet (datos móviles u otro Wi-Fi).
 */
class Updater(private val context: Context) {
    val repo: String = BuildConfig.UPDATE_REPO
    val enabled: Boolean get() = repo.isNotBlank()

    private fun internetNetwork(): Network? {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        fun ok(n: Network?) = n != null && cm.getNetworkCapabilities(n)?.let {
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } == true
        cm.activeNetwork?.let { if (ok(it)) return it }
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { ok(it) }
    }

    private fun client(): OkHttpClient {
        val net = internetNetwork()
            ?: throw IOException("No hay internet (datos móviles u otro Wi-Fi) para buscar actualizaciones.")
        return OkHttpClient.Builder()
            .socketFactory(net.socketFactory)
            .dns(object : Dns {
                override fun lookup(hostname: String) = net.getAllByName(hostname).toList()
            })
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "R1ProViewer")
            .build()
        client().newCall(req).execute().use { r ->
            if (r.code == 404) return@withContext null // aún no hay releases
            if (!r.isSuccessful) throw IOException("GitHub respondió HTTP ${r.code}")
            val json = JSONObject(r.body!!.string())
            val code = json.optString("tag_name").removePrefix("b").toIntOrNull() ?: return@withContext null
            val assets = json.optJSONArray("assets")
            val apkUrl = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }
                ?.optString("browser_download_url") ?: return@withContext null
            UpdateInfo(code, json.optString("name"), json.optString("body"), apkUrl)
                .takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        }
    }

    suspend fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "R1ProViewer-${info.versionCode}.apk")
        val req = Request.Builder().url(info.apkUrl).header("User-Agent", "R1ProViewer").build()
        client().newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Descarga falló (HTTP ${r.code})")
            val body = r.body!!
            val total = body.contentLength()
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        }
        out
    }

    /** Abre el instalador de Android. La 1ª vez pide permiso de "instalar apps desconocidas". */
    fun install(apk: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }
}
