package com.r1proviewer.app.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.r1proviewer.app.MainActivity
import com.r1proviewer.app.net.HttpStatusException
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.friendlyError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/**
 * Descarga videos completos a Galería › Movies/R1ProViewer en segundo plano (servicio en primer plano
 * con notificación), aunque se apague la pantalla. Reanuda con "Range" si se corta.
 * Usa su propia petición de red Wi-Fi (no depende de que la app esté abierta).
 */
class DownloadService : Service() {
    companion object {
        const val ACTION_CANCEL = "com.r1proviewer.app.CANCEL_DOWNLOADS"
        private const val CHANNEL = "downloads"
        private const val NOTIF_ID = 42
        private const val MAX_ATTEMPTS = 8
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private lateinit var cm: ConnectivityManager
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var network: Network? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        cm = getSystemService(ConnectivityManager::class.java)
        com.r1proviewer.app.AppLog.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Descargas", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat(notification("Preparando descarga…", null))
        if (intent?.action == ACTION_CANCEL) {
            job?.cancel()
            finish()
            return START_NOT_STICKY
        }
        if (job?.isActive != true) job = scope.launch { runQueue() }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun notification(text: String, progress: Float?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("R1 Pro Viewer · descargando")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Cancelar", cancel)
            .apply {
                if (progress == null) setProgress(0, 0, true) else setProgress(1000, (progress * 1000).toInt(), false)
            }
            .build()
    }

    private fun notify(text: String, progress: Float?) =
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(text, progress))

    // ------------------------------------------------------------------ red

    private fun requestWifi() {
        if (netCallback != null) return
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { network = n }
            override fun onLost(n: Network) { if (n == network) network = null }
        }
        netCallback = cb
        cm.requestNetwork(req, cb)
    }

    private suspend fun awaitNetwork(): Network? = withTimeoutOrNull(30_000) {
        while (network == null) delay(250)
        network
    }

    private fun client(n: Network) = OkHttpClient.Builder()
        .socketFactory(n.socketFactory)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // ------------------------------------------------------------------ cola

    private suspend fun runQueue() {
        requestWifi()
        acquireLocks()
        try {
            while (true) {
                val f = Downloads.next() ?: break
                downloadWithRetries(f)
            }
        } finally {
            releaseLocks()
            finish()
        }
    }

    private suspend fun downloadWithRetries(f: VideoFile) {
        var attempt = 0
        var lastDone = -1L
        while (true) {
            try {
                val n = awaitNetwork() ?: throw IOException("No hay conexión con el Wi-Fi del intercomunicador")
                downloadOne(f, client(n))
                Downloads.finished(this, f)
                com.r1proviewer.app.AppLog.info("Descarga completa: ${f.name}")
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val done = currentDone
                if (done > lastDone) attempt = 0 // avanzó algo: no cuenta como intento fallido
                lastDone = done
                attempt++
                val reason = friendlyError(e)
                com.r1proviewer.app.AppLog.error("Descarga ${f.name} (intento ${attempt + 1}): $reason")
                if (attempt >= MAX_ATTEMPTS) {
                    Downloads.update(f, DlStatus.Failed(reason))
                    return
                }
                Downloads.update(f, DlStatus.Retrying(done, f.size, attempt, reason))
                notify("${f.name}: reintentando (${attempt}/$MAX_ATTEMPTS)…", null)
                delay(5_000L * attempt.coerceAtMost(4))
            }
        }
    }

    @Volatile private var currentDone = 0L

    private suspend fun downloadOne(f: VideoFile, client: OkHttpClient) {
        val uri = obtainTarget(f)
        contentResolver.openFileDescriptor(uri, "rw")!!.use { pfd ->
            FileOutputStream(pfd.fileDescriptor).use { fos ->
                val ch = fos.channel
                var have = ch.size()
                if (have > f.size) { ch.truncate(0); have = 0 }
                if (have < f.size) {
                    val req = Request.Builder().url(f.url)
                        .apply { if (have > 0) header("Range", "bytes=$have-") }
                        .build()
                    client.newCall(req).execute().use { r ->
                        when {
                            r.code == 206 -> Unit
                            r.code == 200 -> if (have > 0) { ch.truncate(0); have = 0 } // el servidor no reanuda
                            else -> throw HttpStatusException(r.code)
                        }
                        ch.position(have)
                        val input = r.body!!.byteStream()
                        val buf = ByteArray(256 * 1024)
                        var lastUi = 0L
                        var speedMark = System.nanoTime() to have
                        var bps = 0.0
                        while (true) {
                            scope.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            val bb = ByteBuffer.wrap(buf, 0, n)
                            while (bb.hasRemaining()) ch.write(bb)
                            have += n
                            currentDone = have
                            val now = System.nanoTime()
                            if (now - lastUi > 700_000_000L) {
                                val (t0, b0) = speedMark
                                if (now - t0 > 2_000_000_000L) {
                                    bps = (have - b0) / ((now - t0) / 1e9)
                                    speedMark = now to have
                                }
                                lastUi = now
                                Downloads.update(f, DlStatus.Running(have, f.size, bps))
                                val left = Downloads.pendingCount()
                                notify(
                                    "${f.name} · ${have * 100 / f.size} %" + if (left > 0) " · $left en cola" else "",
                                    have.toFloat() / f.size,
                                )
                            }
                        }
                    }
                }
                if (ch.size() < f.size) throw IOException("Descarga incompleta (${ch.size()} de ${f.size} bytes)")
            }
        }
        // Completo: se publica en la galería.
        contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        Downloads.setPendingUri(this, f, null)
    }

    /** Archivo de destino en MediaStore (pendiente hasta terminar). Reutiliza el parcial si existe. */
    private fun obtainTarget(f: VideoFile): Uri {
        Downloads.pendingUri(this, f)?.let { s ->
            val u = Uri.parse(s)
            val exists = runCatching { contentResolver.openFileDescriptor(u, "r")?.close(); true }.getOrDefault(false)
            if (exists) return u
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/R1ProViewer")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("No se pudo crear el archivo en la galería")
        Downloads.setPendingUri(this, f, uri.toString())
        return uri
    }

    // ------------------------------------------------------------------ ciclo de vida

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        val wm = applicationContext.getSystemService(WifiManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifiLock = wm.createWifiLock(mode, "r1:download").apply { setReferenceCounted(false); acquire() }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "r1:download").apply { setReferenceCounted(false); acquire(6 * 3600_000L) }
    }

    private fun releaseLocks() {
        runCatching { wifiLock?.release() }
        runCatching { wakeLock?.release() }
        wifiLock = null; wakeLock = null
    }

    private fun finish() {
        netCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        netCallback = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+: límite diario de servicios "dataSync". Se detiene limpio; lo bajado se reanuda luego.
        job?.cancel()
        finish()
    }

    override fun onDestroy() {
        scope.cancel()
        releaseLocks()
        super.onDestroy()
    }
}
