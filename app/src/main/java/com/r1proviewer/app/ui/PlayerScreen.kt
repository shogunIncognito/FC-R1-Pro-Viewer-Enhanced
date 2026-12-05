package com.r1proviewer.app.ui

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.media3.exoplayer.SeekParameters
import com.r1proviewer.app.download.DlStatus
import com.r1proviewer.app.download.Downloads
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.ClipState
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.friendlyError
import com.r1proviewer.app.saveToGallery
import com.r1proviewer.app.shareFile
import kotlinx.coroutines.launch
import java.io.File
import java.time.format.DateTimeFormatter

private val MOMENT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
private val TITLE_FMT = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm:ss", java.util.Locale.forLanguageTag("es"))
private const val MAX_CLIP_MS = 3 * 60_000L

/** Nombre según el momento real de la grabación: R1_2026-12-04_18-21-08 */
private fun momentName(f: VideoFile, posMs: Long): String =
    f.start?.plusNanos(posMs * 1_000_000)?.format(MOMENT_FMT)?.let { "R1_$it" }
        ?: "R1_${f.name.substringBefore('.')}_${posMs / 1000}s"

private fun fmtPos(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * [files] en orden cronológico (antiguo → reciente): ⏮/⏭ van al trozo anterior/siguiente
 * y al terminar un trozo sigue con el siguiente automáticamente.
 */
private val SmallPad = PaddingValues(horizontal = 12.dp, vertical = 6.dp)

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    files: List<VideoFile>,
    startIndex: Int,
    vm: AppViewModel,
    startDownload: (List<VideoFile>) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    val playlist = remember { files.toMutableStateList() }
    var index by remember { mutableIntStateOf(startIndex) }
    var error by remember { mutableStateOf<String?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    var clipMode by remember { mutableStateOf(false) }
    var clipStart by remember { mutableLongStateOf(0L) }
    var clipEnd by remember { mutableLongStateOf(0L) }
    var frameFile by remember { mutableStateOf<File?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val clipState by vm.clip.collectAsStateWithLifecycle()
    val dlStatus by Downloads.status.collectAsStateWithLifecycle()
    val downloaded by Downloads.downloaded.collectAsStateWithLifecycle()
    val current = playlist.getOrNull(index)
    var position by remember { mutableLongStateOf(0L) }
    var lastScrub by remember { mutableLongStateOf(0L) }
    var seekHint by remember { mutableStateOf<Pair<Boolean, Int>?>(null) } // (adelante?, segundos acumulados)
    var seekHintNonce by remember { mutableIntStateOf(0) }

    val player = remember {
        // Streaming progresivo por el cliente HTTP vinculado al Wi-Fi del intercomunicador.
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(vm.conn.client)))
            .build().apply {
                setMediaItems(
                    playlist.map { MediaItem.Builder().setUri(it.url).setMediaId(it.fpath).build() },
                    startIndex, 0L,
                )
                prepare()
                playWhenReady = true
            }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                val cause = e.cause?.let { friendlyError(it) } ?: ""
                error = "No se pudo reproducir (${e.errorCodeName}).\n$cause"
                com.r1proviewer.app.AppLog.error("Reproductor ${playlist.getOrNull(index)?.name}: ${e.errorCodeName}", e)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                index = player.currentMediaItemIndex
                error = null
                clipMode = false
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    // Pantalla completa: en horizontal se esconden barra de estado, navegación y título.
    LaunchedEffect(landscape) {
        val window = activity?.window ?: return@LaunchedEffect
        val ctl = WindowCompat.getInsetsController(window, window.decorView)
        if (landscape) {
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            ctl.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let {
                WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Posición del cabezal (para la línea de tiempo) y bucle del tramo en modo clip.
    LaunchedEffect(clipMode) {
        while (true) {
            position = player.currentPosition
            if (clipMode && player.isPlaying && player.currentPosition >= clipEnd) {
                player.pause()
                player.seekTo(clipStart)
            }
            delay(100)
        }
    }
    LaunchedEffect(seekHintNonce) {
        if (seekHint != null) {
            delay(700)
            seekHint = null
        }
    }

    BackHandler {
        when {
            clipMode -> clipMode = false
            landscape -> activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> onBack()
        }
    }

    // ---------------------------------------------------------------- acciones

    /** Foto del fotograma actual a resolución real del video (PixelCopy de la superficie). */
    fun captureFrame() {
        val f = current ?: return
        val pos = player.currentPosition
        val sv = playerView?.videoSurfaceView as? SurfaceView
        val vs = player.videoSize
        if (sv == null || vs.width <= 0 || vs.height <= 0) {
            vm.toast("Espera a que el video se vea para tomar la foto")
            return
        }
        val bmp = Bitmap.createBitmap(vs.width, vs.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(sv, bmp, { result ->
            if (result == PixelCopy.SUCCESS) {
                scope.launch { frameFile = vm.saveFrame(bmp, momentName(f, pos) + ".jpg") }
            } else {
                vm.toast("No se pudo capturar el fotograma (código $result)")
            }
        }, Handler(Looper.getMainLooper()))
    }

    fun startClipMode() {
        val pos = player.currentPosition
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        clipStart = pos
        clipEnd = minOf(pos + 30_000, dur)
        clipMode = true
    }

    fun createClip() {
        val f = current ?: return
        if (clipEnd <= clipStart) return vm.toast("El fin debe ser después del inicio")
        if (clipEnd - clipStart > MAX_CLIP_MS) return vm.toast("Máximo 3 minutos por clip")
        player.pause() // no saturar al intercomunicador con dos descargas a la vez
        val secs = (clipEnd - clipStart) / 1000
        vm.exportClip(f, clipStart, clipEnd, momentName(f, clipStart) + "_${secs}s.mp4")
        clipMode = false
    }

    /** Doble toque: izquierda −10 s, derecha +10 s (se acumula si se repite). */
    fun seekBy(forward: Boolean) {
        val dur = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        val target = (player.currentPosition + if (forward) 10_000 else -10_000).coerceIn(0, dur)
        player.setSeekParameters(SeekParameters.EXACT)
        player.seekTo(target)
        val prev = seekHint
        seekHint = forward to (if (prev != null && prev.first == forward) prev.second + 10 else 10)
        seekHintNonce++
    }

    fun deleteCurrent() {
        val f = current ?: return
        val i = index
        player.stop() // suelta la conexión al archivo antes de borrarlo
        vm.deleteFiles(listOf(f)) { deleted ->
            if (f.fpath in deleted) {
                playlist.removeAt(i)
                player.removeMediaItem(i)
                if (playlist.isEmpty()) return@deleteFiles onBack()
                index = player.currentMediaItemIndex
            }
            player.prepare()
            player.play()
        }
    }

    // ---------------------------------------------------------------- interfaz

    @Composable
    fun ActionButtons() {
        val f = current
        val dl = f?.let { dlStatus[it.fpath] }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(onClick = ::captureFrame, contentPadding = SmallPad) { Text("📷 Foto") }
            FilledTonalButton(onClick = ::startClipMode, contentPadding = SmallPad) { Text("✂️ Clip") }
            FilledTonalButton(
                onClick = { f?.let { startDownload(listOf(it)) } },
                enabled = f != null && dl == null && f.name !in downloaded,
                contentPadding = SmallPad,
            ) {
                Text(
                    when {
                        f != null && f.name in downloaded -> "✔ Bajado"
                        dl is DlStatus.Running -> "⬇ ${(dl.progress * 100).toInt()} %"
                        dl != null -> "⬇ En cola"
                        else -> "⬇ Bajar"
                    },
                )
            }
            FilledTonalButton(onClick = { confirmDelete = true }, contentPadding = SmallPad) { Text("🗑️") }
        }
    }

    @Composable
    fun ClipPanel() {
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (current?.durationSec ?: 600) * 1000
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(fmtPos(clipStart), color = Color(0xFFFFC107), modifier = Modifier.weight(1f))
                Text("✂️ ${fmtPos((clipEnd - clipStart).coerceAtLeast(0))}", color = Color.White, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                Text(fmtPos(clipEnd), color = Color(0xFFFFC107), modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            }
            ClipTimeline(
                durationMs = dur,
                startMs = clipStart,
                endMs = clipEnd,
                positionMs = position,
                maxLengthMs = MAX_CLIP_MS,
                onChange = { s, e, h ->
                    clipStart = s; clipEnd = e
                    // Previsualización mientras se arrastra (búsqueda rápida a fotograma clave)
                    val now = System.currentTimeMillis()
                    if (now - lastScrub > 150) {
                        lastScrub = now
                        player.pause()
                        player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                        player.seekTo(if (h == ClipHandle.END) e else s)
                    }
                },
                onDragEnd = { h ->
                    player.setSeekParameters(SeekParameters.EXACT)
                    player.seekTo(if (h == ClipHandle.END) clipEnd else clipStart)
                },
                onSeek = { player.seekTo(it) },
            )
            Text(
                "Arrastra las manijas amarillas o el tramo completo · máx. 3 min",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFBDBDBD),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    player.setSeekParameters(SeekParameters.EXACT)
                    player.seekTo(clipStart)
                    player.play()
                }) { Text("▶ Ver tramo") }
                TextButton(onClick = { clipMode = false }) { Text("Cancelar") }
                Button(onClick = ::createClip) { Text("Crear clip") }
            }
        }
    }

    val subtitle = current?.let { f ->
        "${f.start?.format(TITLE_FMT) ?: f.name} · ${index + 1} de ${playlist.size}"
    } ?: ""

    Column(
        Modifier.fillMaxSize().background(Color.Black)
            .then(if (landscape) Modifier else Modifier.systemBarsPadding()),
    ) {
        if (!landscape) {
            TopAppBar(
                title = {
                    Column {
                        Text(current?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                windowInsets = WindowInsets(0),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = {
                    PlayerView(it).apply {
                        this.player = player
                        keepScreenOn = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                        setShowPreviousButton(true)
                        setShowNextButton(true)
                        setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                            controlsVisible = v == View.VISIBLE
                        })
                        // Toque: mostrar/ocultar controles (o play/pausa en modo clip).
                        // Doble toque: izquierda −10 s / derecha +10 s.
                        val pv = this
                        val detector = GestureDetector(it, object : GestureDetector.SimpleOnGestureListener() {
                            override fun onDown(e: MotionEvent) = true
                            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                                when {
                                    !pv.useController -> if (player.isPlaying) player.pause() else player.play()
                                    pv.isControllerFullyVisible -> pv.hideController()
                                    else -> pv.showController()
                                }
                                return true
                            }
                            override fun onDoubleTap(e: MotionEvent): Boolean {
                                seekBy(forward = e.x > pv.width / 2f)
                                return true
                            }
                        })
                        setOnTouchListener { v, ev ->
                            detector.onTouchEvent(ev)
                            if (ev.action == MotionEvent.ACTION_UP) v.performClick()
                            true
                        }
                        // Botón ⛶: alterna horizontal (pantalla completa) / vertical.
                        setFullscreenButtonClickListener { full ->
                            activity?.requestedOrientation =
                                if (full) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        }
                        playerView = this
                    }
                },
                update = {
                    it.setFullscreenButtonState(landscape)
                    // En modo clip se ocultan los controles normales: manda la línea de tiempo.
                    if (it.useController == clipMode) {
                        it.useController = !clipMode
                        if (clipMode) it.hideController()
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            seekHint?.let { (fwd, secs) ->
                Box(
                    Modifier.fillMaxSize().padding(horizontal = 48.dp),
                    contentAlignment = if (fwd) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Surface(color = Color.Black.copy(alpha = 0.5f), shape = RoundedCornerShape(50)) {
                        Text(
                            if (fwd) "$secs s ⏩" else "⏪ $secs s",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
            }
            // En horizontal: el editor de clip flota abajo; las acciones, arriba con los controles.
            if (landscape && clipMode) {
                Surface(color = Color.Black.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    ClipPanel()
                }
            }
            if (landscape && controlsVisible && !clipMode) {
                Surface(color = Color.Black.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(subtitle, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
                        ActionButtons()
                    }
                }
            }
            error?.let { msg ->
                MessageCard(msg, isError = true) {
                    Button(onClick = {
                        error = null
                        player.prepare()
                        player.play()
                    }) { Text("Reintentar") }
                }
            }
        }
        if (!landscape) {
            Surface(color = Color(0xFF1C1C1C)) {
                if (clipMode) ClipPanel() else Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                    ActionButtons()
                }
            }
        }
    }

    // ---------------------------------------------------------------- diálogos

    if (confirmDelete && current != null) {
        val f = current
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("¿Borrar este video?") },
            text = {
                Text(
                    "${f.name} (${formatSize(f.size)}) se borrará de la memoria del intercomunicador. No se puede deshacer." +
                        if (f.readOnly) "\n\nEstá marcado como PROTEGIDO; puede que el intercomunicador no permita borrarlo." else "",
                )
            },
            confirmButton = {
                Button(onClick = { confirmDelete = false; deleteCurrent() }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }

    frameFile?.let { file ->
        val bmp = remember(file) { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }
        AlertDialog(
            onDismissRequest = { frameFile = null },
            title = { Text("Foto del video") },
            text = {
                Column {
                    bmp?.let { Image(it, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth()) }
                    Text(file.name, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = { shareFile(context, file, "image/jpeg") }) { Text("Compartir") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        scope.launch {
                            vm.toast(if (saveToGallery(context, file, "image/jpeg")) "Guardada en Galería › Pictures/R1ProViewer" else "No se pudo guardar")
                        }
                    }) { Text("Guardar") }
                    TextButton(onClick = { frameFile = null }) { Text("Cerrar") }
                }
            },
        )
    }

    when (val s = clipState) {
        ClipState.Idle -> Unit
        is ClipState.Exporting -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Creando clip…") },
            text = {
                Column {
                    Text("Se baja solo el tramo elegido y se convierte a 1080p. Mantén la app abierta.")
                    LinearProgressIndicator(
                        progress = { s.progress / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                    Text("${s.progress} %")
                }
            },
            confirmButton = { TextButton(onClick = vm::cancelClip) { Text("Cancelar") } },
        )
        is ClipState.Done -> AlertDialog(
            onDismissRequest = vm::dismissClip,
            title = { Text("Clip listo") },
            text = { Text("${s.file.name}\n${formatSize(s.file.length())}") },
            confirmButton = {
                Button(onClick = { shareFile(context, s.file, "video/mp4") }) { Text("Compartir") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        scope.launch {
                            vm.toast(if (saveToGallery(context, s.file, "video/mp4")) "Guardado en Galería › Movies/R1ProViewer" else "No se pudo guardar")
                        }
                    }) { Text("Guardar") }
                    TextButton(onClick = vm::dismissClip) { Text("Cerrar") }
                }
            },
        )
        is ClipState.Failed -> AlertDialog(
            onDismissRequest = vm::dismissClip,
            title = { Text("No se pudo crear el clip") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = vm::dismissClip) { Text("OK") } },
        )
    }
}
