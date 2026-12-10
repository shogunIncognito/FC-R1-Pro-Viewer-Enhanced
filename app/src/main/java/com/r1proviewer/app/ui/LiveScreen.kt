package com.r1proviewer.app.ui

import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView
import com.r1proviewer.app.AppLog
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.R
import com.r1proviewer.app.net.DEVICE_HOST
import com.r1proviewer.app.net.RtspProxy
import kotlinx.coroutines.launch

/** Intento de conexión: a través del proxy (corrige el PLAY) o directo; RTP por UDP o TCP. */
private data class LiveAttempt(val viaProxy: Boolean, val tcp: Boolean) {
    val label: String get() = (if (viaProxy) "proxy" else "directo") + if (tcp) " TCP" else " UDP"
}

private val ATTEMPTS = listOf(
    LiveAttempt(viaProxy = true, tcp = false),  // como RoadCam (UDP), con el PLAY corregido
    LiveAttempt(viaProxy = true, tcp = true),   // todo por la misma conexión
    LiveAttempt(viaProxy = false, tcp = false), // directo (sin corrección), por si acaso
)

/**
 * Vista en vivo de la cámara. SOLO se abre al tocar el botón (nunca al iniciar la app).
 * Secuencia copiada de RoadCam (captura PCAPdroid): 2015=1 (arrancar vista previa), 2019 (enlace),
 * 3001=1 (modo video) y RTSP. Al salir: 2015=0. NO se manda grabar (2001).
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Conectando con la cámara…") }
    var failed by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var remoteUrl by remember { mutableStateOf("rtsp://$DEVICE_HOST/xxx.mov") }
    BackHandler(onBack = onBack)

    val proxy = remember { RtspProxy(vm.conn.network?.socketFactory).start() }
    val player = remember {
        ExoPlayer.Builder(context)
            // Búfer mínimo: menos retraso respecto a la realidad.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(500, 2_000, 250, 500).build())
            .build()
    }

    fun tryAttempt(i: Int) {
        val a = ATTEMPTS[i]
        val url = if (a.viaProxy) proxy.localUrlFor(remoteUrl) else remoteUrl
        status = "Conectando (${i + 1}/${ATTEMPTS.size})…"
        AppLog.info("En vivo intento ${a.label}: $url")
        val source = RtspMediaSource.Factory()
            .setTimeoutMs(8_000)
            .setForceUseRtpTcp(a.tcp)
            // Al proxy (127.0.0.1) se llega directo; al equipo, por la red Wi-Fi del intercomunicador.
            .apply { if (!a.viaProxy) vm.conn.network?.let { setSocketFactory(it.socketFactory) } }
            .createMediaSource(MediaItem.fromUri(url))
        player.setMediaSource(source)
        player.prepare()
        player.playWhenReady = true
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && !playing) {
                    playing = true
                    AppLog.info("Vista en vivo OK: ${ATTEMPTS[attempt].label}")
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                var cause: Throwable? = error.cause
                val causes = buildList { while (cause != null && size < 3) { add("${cause!!.javaClass.simpleName}: ${cause!!.message}"); cause = cause!!.cause } }
                AppLog.error("En vivo ${ATTEMPTS[attempt].label}: ${error.errorCodeName} · ${causes.joinToString(" ← ")}")
                val next = attempt + 1
                if (next < ATTEMPTS.size) {
                    attempt = next
                    tryAttempt(next)
                } else {
                    failed = true
                    status = "No se pudo abrir la vista en vivo. Ejecuta el Diagnóstico y pásame el registro."
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            proxy.close()
            vm.sendInBackground(2015, 0) // apaga la vista previa, como RoadCam
        }
    }
    PauseOnBackground(player)

    LaunchedEffect(Unit) {
        status = "Preparando la cámara…"
        runCatching { AppLog.info("2015 par=1 → " + vm.api.cmd(2015, par = 1).status) }
        val raw = runCatching { vm.api.cmd(2019).raw }.getOrNull().orEmpty()
        Regex("rtsp://[^<\\s\"]+").find(raw)?.value?.let { remoteUrl = it }
        AppLog.info("2019 → $remoteUrl")
        runCatching { AppLog.info("3001 par=1 → " + vm.api.cmd(3001, par = 1).status) }
        tryAttempt(0)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vista en vivo") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().background(Color.Black)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AndroidView(
                    factory = { ctx ->
                        (LayoutInflater.from(ctx).inflate(R.layout.player_view, null) as PlayerView).apply {
                            this.player = player
                            useController = false
                            keepScreenOn = true
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (!playing) {
                    Surface(color = Color.Black.copy(alpha = 0.6f)) {
                        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(status, color = Color.White)
                            if (failed) Button(onClick = {
                                failed = false; attempt = 0; tryAttempt(0)
                            }, modifier = Modifier.padding(top = 8.dp)) { Text("Reintentar") }
                        }
                    }
                }
            }
            Text(
                "Útil para acomodar el ángulo de la cámara. La vista se apaga al salir de esta pantalla.",
                color = Color(0xFFBDBDBD),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}
