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
import kotlinx.coroutines.launch

/**
 * Direcciones RTSP típicas de Novatek (la del R1 Pro aún no está confirmada):
 * se prueban en orden y se recuerda en el registro la que funcione.
 */
private val RTSP_CANDIDATES = listOf(
    "rtsp://$DEVICE_HOST/hello.mov", // la que aparece en el APK de RoadCam
    "rtsp://$DEVICE_HOST/xxx.mov",
    "rtsp://$DEVICE_HOST/xxxx.mov",
    "rtsp://$DEVICE_HOST/live",
    "rtsp://$DEVICE_HOST:554/",
)

/**
 * Vista en vivo de la cámara. SOLO se abre al tocar el botón (nunca al iniciar la app) y se
 * apaga al salir. Si ninguna dirección responde, prueba una vez activando la vista previa con
 * cmd 2015 (y la desactiva al salir).
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }   // índice en (candidatos × 2 rondas)
    var status by remember { mutableStateOf("Conectando con la cámara…") }
    var failed by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var sentLiveStart by remember { mutableStateOf(false) }
    // Direcciones a probar: primero la que informe el propio equipo (cmd 2019), luego las típicas.
    val urls = remember { RTSP_CANDIDATES.toMutableStateList() }
    BackHandler(onBack = onBack)

    val player = remember {
        ExoPlayer.Builder(context)
            // Búfer mínimo: menos retraso respecto a la realidad.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(500, 2_000, 250, 500).build())
            .build()
    }

    fun tryUrl(i: Int) {
        val url = urls[i % urls.size]
        // 1ª ronda por UDP (lo que usa RoadCam); 2ª ronda forzando TCP.
        val tcp = i >= urls.size
        status = "Probando $url${if (tcp) " (TCP)" else ""}…"
        val source = RtspMediaSource.Factory()
            .setTimeoutMs(8_000)
            .setForceUseRtpTcp(tcp)
            .apply { vm.conn.network?.let { setSocketFactory(it.socketFactory) } }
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
                    AppLog.info("Vista en vivo OK: ${urls[attempt % urls.size]} (2015=${sentLiveStart})")
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Se anota la causa real (p. ej. "404 Not Found", "Connection refused").
                var cause: Throwable? = error.cause
                val causes = buildList { while (cause != null && size < 3) { add("${cause!!.javaClass.simpleName}: ${cause!!.message}"); cause = cause!!.cause } }
                AppLog.error(
                    "En vivo ${urls[attempt % urls.size]}${if (attempt >= urls.size) " TCP" else ""}: " +
                        "${error.errorCodeName} · ${causes.joinToString(" ← ")}",
                )
                val next = attempt + 1
                when {
                    next < urls.size -> { attempt = next; tryUrl(next) }
                    next == urls.size && !sentLiveStart -> scope.launch {
                        // 2ª ronda: modo video (3001=1, lo usa RoadCam) y arrancar la vista previa (2015=1).
                        status = "Activando la vista previa del equipo…"
                        runCatching { AppLog.info("3001 par=1 → " + vm.api.cmd(3001, par = 1).status) }
                        runCatching { AppLog.info("2015 par=1 → " + vm.api.cmd(2015, par = 1).status) }
                        sentLiveStart = true
                        attempt = next
                        tryUrl(next)
                    }
                    next < urls.size * 2 -> { attempt = next; tryUrl(next) }
                    else -> {
                        failed = true
                        status = "No se encontró la transmisión en vivo. Ejecuta el Diagnóstico y pásame el registro."
                    }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            // Apaga la vista previa si la encendimos nosotros.
            if (sentLiveStart) vm.sendInBackground(2015, 0)
        }
    }
    PauseOnBackground(player)

    LaunchedEffect(Unit) {
        // cmd 2019 (Novatek GET_LIVEVIEW_FMT) devuelve el enlace exacto de la vista en vivo.
        status = "Preguntando al equipo su dirección de vista en vivo…"
        val raw = runCatching { vm.api.cmd(2019).raw }.getOrNull().orEmpty()
        val links = Regex("rtsp://[^<\\s\"]+").findAll(raw).map { it.value }.toList()
        AppLog.info("2019 → " + raw.replace(Regex("\\s+"), " ").take(300))
        links.reversed().forEach { l -> urls.remove(l); urls.add(0, l) }
        tryUrl(0)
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
                                failed = false; attempt = 0; tryUrl(0)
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
