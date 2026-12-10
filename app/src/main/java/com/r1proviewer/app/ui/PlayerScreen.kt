package com.r1proviewer.app.ui

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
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
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.r1proviewer.app.AppLog
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.ClipQuality
import com.r1proviewer.app.net.ClipSegment
import com.r1proviewer.app.net.segments
import com.r1proviewer.app.net.recordingBytesPerSecond
import com.r1proviewer.app.ClipState
import com.r1proviewer.app.R
import com.r1proviewer.app.download.DlStatus
import com.r1proviewer.app.download.Downloads
import com.r1proviewer.app.net.Trip
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.friendlyError
import com.r1proviewer.app.net.groupTrips
import com.r1proviewer.app.saveToGallery
import com.r1proviewer.app.shareFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MOMENT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
private val TITLE_FMT = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm:ss", Locale.forLanguageTag("es"))
private const val MAX_CLIP_MS = 3 * 60_000L
/** Margen de la ventana del editor a cada lado del tramo (ventana máx. ≈ 6 min → precisión). */
private const val CLIP_MARGIN_MS = 90_000L
private const val CLIP_THUMBS = 8
private val SPEEDS = listOf(0.25f, 0.5f, 1f, 2f)
private val SmallPad = PaddingValues(horizontal = 10.dp, vertical = 6.dp)

/** Nombre según el momento real de la grabación: R1_2026-12-04_18-21-08 */
private fun momentName(f: VideoFile, posMs: Long): String =
    f.start?.plusNanos(posMs * 1_000_000)?.format(MOMENT_FMT)?.let { "R1_$it" }
        ?: "R1_${f.name.substringBefore('.')}_${posMs / 1000}s"

private fun speedLabel(s: Float) = if (s < 1f) "${s}×".replace(".0×", "×") else "${s.toInt()}×"

/**
 * [files] en orden cronológico (antiguo → reciente): ⏮/⏭ van al trozo anterior/siguiente
 * y al terminar un trozo sigue con el siguiente automáticamente.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    files: List<VideoFile>,
    startIndex: Int,
    vm: AppViewModel,
    startDownload: (List<VideoFile>) -> Unit,
    startPosMs: Long = 0L,
    clipAroundStart: Boolean = false,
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
    var frameFile by remember { mutableStateOf<File?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val clipState by vm.clip.collectAsStateWithLifecycle()
    val dlStatus by Downloads.status.collectAsStateWithLifecycle()
    val downloaded by Downloads.downloaded.collectAsStateWithLifecycle()
    var position by remember { mutableLongStateOf(0L) }
    var seekHint by remember { mutableStateOf<Pair<Boolean, Int>?>(null) } // (adelante?, segundos)
    var seekHintNonce by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1f) }

    // Zoom / desplazamiento del video
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    // Clip: tiempos GLOBALES del viaje (pueden cruzar varios trozos)
    var clipMode by remember { mutableStateOf(false) }
    var clipTripId by remember { mutableStateOf<String?>(null) }
    var clipStart by remember { mutableLongStateOf(0L) }
    var clipEnd by remember { mutableLongStateOf(0L) }
    var windowStart by remember { mutableLongStateOf(0L) }
    var windowEnd by remember { mutableLongStateOf(0L) }
    var lastScrub by remember { mutableLongStateOf(0L) }
    var chooseQuality by remember { mutableStateOf(false) }
    val clipThumbs = remember { mutableStateListOf<ImageBitmap?>() }

    val current = playlist.getOrNull(index)
    val trips = remember(playlist.size) { groupTrips(playlist.toList()) }
    val tripsLatest = rememberUpdatedState(trips)
    val trip: Trip? = remember(trips, current) { trips.firstOrNull { t -> t.files.any { it.fpath == current?.fpath } } }
    val chunkInTrip = trip?.files?.indexOfFirst { it.fpath == current?.fpath }?.coerceAtLeast(0) ?: 0
    val globalPos = trip?.globalMs(chunkInTrip, position) ?: position
    val tripDurationMs = (trip?.durationSec ?: current?.durationSec ?: 600L) * 1000

    val player = remember {
        // Streaming progresivo por el cliente HTTP vinculado al Wi-Fi del intercomunicador.
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(vm.conn.client)))
            // Empieza (y se reanuda tras adelantar) con ~1–2 s cargados en vez de 2,5–5 s.
            .setLoadControl(
                androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 50_000, 1_000, 2_000)
                    .build(),
            )
            .build().apply {
                setMediaItems(
                    playlist.map { MediaItem.Builder().setUri(it.url).setMediaId(it.fpath).build() },
                    startIndex, startPosMs,
                )
                prepare()
                playWhenReady = true
            }
    }

    var favDialog by remember { mutableStateOf(false) }
    /** Archivo y posición congelados al tocar la estrella. */
    var favAt by remember { mutableStateOf<Pair<VideoFile, Long>?>(null) }
    val favorites by vm.favorites.collectAsStateWithLifecycle()

    /** Salta a un tiempo global del viaje actual (cambia de trozo si hace falta). */

    fun seekGlobal(ms: Long) {
        val t = trip ?: return player.seekTo(ms)
        val (ci, pos) = t.locate(ms)
        val idx = playlist.indexOfFirst { it.fpath == t.files[ci].fpath }
        if (idx >= 0) player.seekTo(idx, pos)
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                val cause = e.cause?.let { friendlyError(it) } ?: ""
                error = "No se pudo reproducir (${e.errorCodeName}).\n$cause"
                AppLog.error("Reproductor ${playlist.getOrNull(index)?.name}: ${e.errorCodeName}", e)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                index = player.currentMediaItemIndex
                error = null
                // El clip sigue activo si el nuevo trozo es del mismo viaje.
                val f = playlist.getOrNull(index)
                val sameTrip = tripsLatest.value.firstOrNull { it.id == clipTripId }?.files?.any { it.fpath == f?.fpath } == true
                if (clipMode && !sameTrip) clipMode = false
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    PauseOnBackground(player)

    // Pantalla completa: en horizontal se esconden barra de estado, navegación y título.
    LaunchedEffect(landscape) {
        zoom = 1f; panX = 0f; panY = 0f
        playerView?.videoSurfaceView?.apply { scaleX = 1f; scaleY = 1f; translationX = 0f; translationY = 0f }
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

    // Posición (para la tira/línea de tiempo) y bucle del tramo en modo clip.
    // rememberUpdatedState: el bucle y los gestos de la vista siempre usan el viaje/trozo ACTUAL.
    val clipLoopTick = rememberUpdatedState {
        if (clipMode && player.isPlaying) {
            // Se calcula con el trozo y la posición que el reproductor tiene AHORA (no con el estado
            // de la pantalla, que al pasar de un trozo al siguiente todavía tiene la posición anterior).
            val t = trip
            val nowFile = playlist.getOrNull(player.currentMediaItemIndex)
            val ci = t?.files?.indexOfFirst { it.fpath == nowFile?.fpath } ?: -1
            val g = if (t != null && ci >= 0) t.globalMs(ci, player.currentPosition) else player.currentPosition
            if (g >= clipEnd) {
                player.pause()
                seekGlobal(clipStart)
            }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            position = player.currentPosition
            clipLoopTick.value()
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

    // ---------------------------------------------------------------- zoom

    fun applyZoom() {
        val tv = playerView?.videoSurfaceView ?: return
        val maxX = tv.width * (zoom - 1) / 2
        val maxY = tv.height * (zoom - 1) / 2
        panX = panX.coerceIn(-maxX, maxX)
        panY = panY.coerceIn(-maxY, maxY)
        tv.scaleX = zoom; tv.scaleY = zoom
        tv.translationX = panX; tv.translationY = panY
    }

    fun resetZoom() {
        zoom = 1f; panX = 0f; panY = 0f
        applyZoom()
    }

    // ---------------------------------------------------------------- acciones

    /** Foto del fotograma actual a resolución real; si hay zoom, guarda solo lo que se ve. */
    fun captureFrame() {
        val f = current ?: return
        val pos = player.currentPosition
        val tv = playerView?.videoSurfaceView as? TextureView
        val vs = player.videoSize
        if (tv == null || !tv.isAvailable || vs.width <= 0 || vs.height <= 0) {
            vm.toast("Espera a que el video se vea para tomar la foto")
            return
        }
        val full = tv.getBitmap(vs.width, vs.height) ?: return vm.toast("No se pudo capturar el fotograma")
        val bmp = if (zoom > 1.01f && tv.width > 0) {
            val w = tv.width.toFloat()
            val h = tv.height.toFloat()
            val left = ((-w / 2 - panX) / zoom + w / 2) / w
            val top = ((-h / 2 - panY) / zoom + h / 2) / h
            val cw = (vs.width / zoom).toInt().coerceAtLeast(1)
            val ch = (vs.height / zoom).toInt().coerceAtLeast(1)
            val x = (left * vs.width).toInt().coerceIn(0, vs.width - cw)
            val y = (top * vs.height).toInt().coerceIn(0, vs.height - ch)
            Bitmap.createBitmap(full, x, y, cw, ch)
        } else full
        scope.launch {
            frameFile = vm.saveFrame(bmp, momentName(f, pos) + (if (zoom > 1.01f) "_zoom" else "") + ".jpg")
        }
    }

    /** Doble toque: izquierda −10 s, derecha +10 s (se acumula si se repite). */
    fun seekBy(forward: Boolean) {
        val target = (globalPos + if (forward) 10_000 else -10_000).coerceIn(0, tripDurationMs)
        player.setSeekParameters(SeekParameters.EXACT)
        seekGlobal(target)
        val prev = seekHint
        seekHint = forward to (if (prev != null && prev.first == forward) prev.second + 10 else 10)
        seekHintNonce++
    }

    fun cycleSpeed() {
        speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
        player.setPlaybackSpeed(speed)
    }

    fun recenterWindow() {
        windowStart = (clipStart - CLIP_MARGIN_MS).coerceAtLeast(0)
        windowEnd = (clipEnd + CLIP_MARGIN_MS).coerceAtMost(tripDurationMs)
    }

    /** Arma el editor de clip con ±1 min alrededor del momento global [g]. */
    fun clipAround(g: Long) {
        clipStart = (g - 60_000).coerceAtLeast(0)
        clipEnd = (g + 60_000).coerceAtMost(tripDurationMs)
        recenterWindow()
        clipTripId = trip?.id
        resetZoom()
        clipMode = true
    }

    /** Guarda el momento actual como favorito (con miniatura) y, si se pidió, una copia en el teléfono. */
    fun saveFavorite(note: String, copy: Int) {
        val (f, pos) = favAt ?: return
        val tv = playerView?.videoSurfaceView as? TextureView
        val vs = player.videoSize
        val thumb = if (tv != null && tv.isAvailable && vs.width > 0) tv.getBitmap(320, 320 * vs.height / vs.width) else null
        scope.launch {
            vm.addFavorite(f, pos, note, thumb)
            when (copy) {
                1 -> {
                    val g = trip?.let { t -> t.files.indexOfFirst { it.fpath == f.fpath }.takeIf { it >= 0 }?.let { t.globalMs(it, pos) } } ?: pos
                    clipAround(g)
                    vm.toast("Favorito guardado. Ajusta el tramo y toca Crear clip para guardar la copia.")
                }
                2 -> { startDownload(listOf(f)); vm.toast("Favorito guardado. Descargando el trozo completo al teléfono.") }
                else -> vm.toast("Favorito guardado")
            }
        }
    }

    // Abierto desde un favorito con "Guardar clip": se arma el tramo ±1 min al cargar.
    LaunchedEffect(Unit) {
        if (!clipAroundStart) return@LaunchedEffect
        var waited = 0
        while (player.playbackState != Player.STATE_READY && waited < 10_000) { delay(100); waited += 100 }
        clipAround(trip?.globalMs(chunkInTrip, startPosMs) ?: startPosMs)
    }

    fun startClipMode() {
        clipStart = globalPos
        clipEnd = minOf(globalPos + 30_000, tripDurationMs)
        if (clipEnd - clipStart < 1_000) clipStart = (clipEnd - 30_000).coerceAtLeast(0)
        recenterWindow()
        clipTripId = trip?.id
        resetZoom()
        clipMode = true
    }

    /** Divide el tramo global en pedazos por trozo (si cruza de un archivo a otro). */
    fun clipSegments(): List<ClipSegment> {
        val t = trip ?: return listOfNotNull(current?.let { ClipSegment(it, clipStart, clipEnd) })
        return t.segments(clipStart, clipEnd)
    }

    fun createClip(quality: ClipQuality) {
        val segs = clipSegments()
        if (segs.isEmpty()) return vm.toast("Tramo vacío")
        player.pause() // no saturar al intercomunicador con dos descargas a la vez
        val first = segs.first()
        val secs = (clipEnd - clipStart) / 1000
        vm.exportClip(segs, quality, momentName(first.file, first.startMs) + "_${secs}s.mp4")
        clipMode = false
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

    // Miniaturas de la ventana del editor de clip
    LaunchedEffect(clipMode, windowStart, windowEnd) {
        clipThumbs.clear()
        val t = trip
        if (!clipMode || windowEnd <= windowStart) return@LaunchedEffect
        repeat(CLIP_THUMBS) { clipThumbs.add(null) }
        val span = windowEnd - windowStart
        for (i in 0 until CLIP_THUMBS) {
            val g = windowStart + span * (2 * i + 1) / (2 * CLIP_THUMBS)
            val (file, ms) = if (t != null) t.locate(g).let { (ci, p) -> t.files[ci] to p } else (current ?: return@LaunchedEffect) to g
            val img = vm.thumbs.cachedFrame(file, ms) ?: vm.thumbs.frameAt(file, ms)
            if (i < clipThumbs.size) clipThumbs[i] = img
        }
    }

    val seekByLatest = rememberUpdatedState<(Boolean) -> Unit> { fwd -> seekBy(fwd) }

    // ---------------------------------------------------------------- interfaz

    @Composable
    fun ActionButtons() {
        val f = current
        val dl = f?.let { dlStatus[it.fpath] }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ActionTile(R.drawable.ic_star_border, "Favorito", {
                // El momento queda fijo al tocar: se pausa para que no siga avanzando mientras escribes.
                player.pause()
                favAt = current?.let { it to player.currentPosition }
                favDialog = true
            }, tint = Amber)
            ActionTile(R.drawable.ic_photo_camera, "Foto", ::captureFrame)
            ActionTile(R.drawable.ic_content_cut, "Clip", ::startClipMode)
            val isDown = f != null && f.name in downloaded
            ActionTile(
                if (isDown) R.drawable.ic_download_done else R.drawable.ic_download,
                when {
                    isDown -> "En el tel."
                    dl is DlStatus.Running -> "${(dl.progress * 100).toInt()} %"
                    dl != null -> "En cola"
                    else -> "Descargar"
                },
                onClick = { f?.let { startDownload(listOf(it)) } },
                enabled = f != null && dl == null && !isDown,
                tint = if (isDown) OkGreen else Color.White,
            )
            ActionTile(R.drawable.ic_delete, "Borrar", { confirmDelete = true })
            ActionTile(R.drawable.ic_speed, speedLabel(speed), ::cycleSpeed, tint = if (speed != 1f) Amber else Color.White)
            if (zoom > 1.01f) ActionTile(R.drawable.ic_zoom_out, "Sin zoom", ::resetZoom, tint = Amber)
        }
    }

    @Composable
    fun ClipPanel() {
        val wLen = (windowEnd - windowStart).coerceAtLeast(1)
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text(fmtClock(clipStart), color = Color(0xFFFFC107), modifier = Modifier.weight(1f))
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(R.drawable.ic_content_cut, null, Modifier.size(16.dp), tint = Color.White)
                    Text(" ${fmtClock((clipEnd - clipStart).coerceAtLeast(0))}", color = Color.White)
                }
                Text(fmtClock(clipEnd), color = Color(0xFFFFC107), modifier = Modifier.weight(1f), textAlign = TextAlign.End)
            }
            ClipTimeline(
                durationMs = wLen,
                startMs = clipStart - windowStart,
                endMs = clipEnd - windowStart,
                positionMs = globalPos - windowStart,
                maxLengthMs = MAX_CLIP_MS,
                thumbs = clipThumbs.toList(),
                onChange = { s, e, h ->
                    clipStart = s + windowStart; clipEnd = e + windowStart
                    // Previsualización mientras se arrastra (búsqueda rápida a fotograma clave)
                    val now = System.currentTimeMillis()
                    if (now - lastScrub > 150) {
                        lastScrub = now
                        player.pause()
                        player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                        seekGlobal(if (h == ClipHandle.END) clipEnd else clipStart)
                    }
                },
                onDragEnd = { h ->
                    player.setSeekParameters(SeekParameters.EXACT)
                    seekGlobal(if (h == ClipHandle.END) clipEnd else clipStart)
                    recenterWindow() // la ventana se re-centra para poder seguir moviendo el tramo
                },
                onSeek = { seekGlobal(it + windowStart) },
            )
            Text(
                "Arrastra las manijas o el tramo · la vista se re-centra al soltar · máx. 3 min",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFBDBDBD),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    player.setSeekParameters(SeekParameters.EXACT)
                    seekGlobal(clipStart)
                    player.play()
                }) { Text("▶ Ver tramo") }
                TextButton(onClick = { clipMode = false }) { Text("Cancelar") }
                Button(onClick = { chooseQuality = true }) { Text("Crear clip") }
            }
        }
    }

    val subtitle = current?.let { f ->
        val moment = f.start?.plusNanos(position * 1_000_000)?.format(TITLE_FMT) ?: f.name
        "$moment · trozo ${index + 1} de ${playlist.size}"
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
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.player_view, null) as PlayerView).apply {
                        this.player = player
                        keepScreenOn = true
                        // Los controles solo aparecen al tocar (no solos al cargar/adelantar).
                        controllerAutoShow = false
                        setShowPreviousButton(true)
                        setShowNextButton(true)
                        setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                            controlsVisible = v == View.VISIBLE
                        })
                        setFullscreenButtonClickListener { full ->
                            activity?.requestedOrientation =
                                if (full) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        }
                        val pv = this
                        // Pellizcar = zoom (1× a 6×); con zoom, arrastrar = mover la imagen.
                        val scaleDetector = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            override fun onScale(d: ScaleGestureDetector): Boolean {
                                zoom = (zoom * d.scaleFactor).coerceIn(1f, 6f)
                                applyZoom()
                                return true
                            }
                        })
                        // Toque: controles. Doble toque: −10 s izquierda / +10 s derecha.
                        val detector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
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
                                seekByLatest.value(e.x > pv.width / 2f)
                                return true
                            }
                            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                                if (zoom <= 1.01f) return false
                                panX -= dx; panY -= dy
                                applyZoom()
                                return true
                            }
                        })
                        setOnTouchListener { v, ev ->
                            scaleDetector.onTouchEvent(ev)
                            if (!scaleDetector.isInProgress) detector.onTouchEvent(ev)
                            // Sin performClick(): en PlayerView alterna los controles por su cuenta y
                            // provocaba que se ocultaran y volvieran a salir (y que salieran al adelantar).
                            if (ev.action == MotionEvent.ACTION_UP) v.cancelLongPress()
                            true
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
            // Efecto de doble toque: ícono ±10 s que aparece y se desvanece en el lado tocado.
            var lastHint by remember { mutableStateOf(true to 10) }
            seekHint?.let { lastHint = it }
            androidx.compose.animation.AnimatedVisibility(
                visible = seekHint != null,
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.scaleIn(initialScale = 0.7f),
                exit = androidx.compose.animation.fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                val (fwd, secs) = lastHint
                Box(
                    Modifier.fillMaxSize().padding(horizontal = 40.dp),
                    contentAlignment = if (fwd) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Column(
                        Modifier.size(96.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        AppIcon(if (fwd) R.drawable.ic_forward_10 else R.drawable.ic_replay_10, null, Modifier.size(40.dp), tint = Color.White)
                        Text("${if (fwd) "+" else "−"}$secs s", color = Color.White, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (zoom > 1.01f) {
                Surface(
                    color = Color.Black.copy(alpha = 0.5f), shape = RoundedCornerShape(50),
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).clickable { resetZoom() },
                ) {
                    Text("Zoom ${"%.1f".format(zoom)}× · tocar para quitar", color = Color.White, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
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
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                if (clipMode) ClipPanel() else Column(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ActionButtons()
                    trip?.takeIf { it.durationSec > 90 }?.let { t ->
                        val favMinutes = favorites.mapNotNull { fav ->
                            val i = t.files.indexOfFirst { it.name == fav.fileName }
                            if (i >= 0) (t.globalMs(i, fav.posMs) / 60_000).toInt() else null
                        }.toSet()
                        TripStrip(t, globalPos, vm.thumbs, marks = favMinutes, onSeek = { ms ->
                            player.setSeekParameters(SeekParameters.EXACT)
                            seekGlobal(ms)
                        })
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- diálogos

    if (favDialog) {
        var note by remember { mutableStateOf("") }
        var copy by remember { mutableIntStateOf(0) }
        AlertDialog(
            onDismissRequest = { favDialog = false },
            icon = { AppIcon(R.drawable.ic_star, null, tint = Amber) },
            title = { Text("Marcar este momento") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        favAt?.let { (f, p) -> f.start?.plusNanos(p * 1_000_000)?.format(TITLE_FMT) } ?: "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    androidx.compose.material3.OutlinedTextField(
                        note, { note = it }, label = { Text("Nota (opcional)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                    Text("Proteger con una copia en el teléfono", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "El intercomunicador borra lo más viejo cuando se llena. Una copia en el teléfono no se pierde.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    listOf("Sin copia", "Clip de ±1 min (liviano)", "Trozo completo (~760 MB)").forEachIndexed { i, label ->
                        Row(
                            Modifier.fillMaxWidth().selectable(selected = copy == i, onClick = { copy = i }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = copy == i, onClick = { copy = i })
                            Text(label)
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { favDialog = false; saveFavorite(note, copy) }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { favDialog = false }) { Text("Cancelar") } },
        )
    }

    if (chooseQuality) {
        val secs = (clipEnd - clipStart) / 1000
        // Opciones según el video: si ya es 1080p o menos, "1080p" sobra.
        val options = ClipQuality.entries.filter { it != ClipQuality.P1080 || player.videoSize.height > 1080 }
        var q by remember { mutableStateOf(vm.prefs.clipQuality.value.takeIf { it in options } ?: ClipQuality.P720) }
        AlertDialog(
            onDismissRequest = { chooseQuality = false },
            title = { Text("Calidad del clip (${fmtClock(secs * 1000)})") },
            text = {
                Column {
                    options.forEach { o ->
                        val estMb = when (o) {
                            ClipQuality.P720 -> secs * 0.4
                            else -> secs * ((current?.let { recordingBytesPerSecond(listOf(it)) } ?: 1_270_000) / 1e6)
                        }
                        Row(
                            Modifier.fillMaxWidth().selectable(selected = q == o, onClick = { q = o }).padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = q == o, onClick = { q = o })
                            Column {
                                Text("${o.label} · ≈ ${"%.0f".format(estMb)} MB")
                                Text(o.help, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { chooseQuality = false; createClip(q) }) { Text("Crear") } },
            dismissButton = { TextButton(onClick = { chooseQuality = false }) { Text("Cancelar") } },
        )
    }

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
                Column(Modifier.verticalScroll(rememberScrollState())) {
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
                    Text("Se baja solo el tramo elegido. Mantén la app abierta.")
                    LinearProgressIndicator(
                        progress = { s.progress / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                    Text("${s.progress} %")
                }
            },
            confirmButton = { TextButton(onClick = vm::cancelClip) { Text("Cancelar") } },
        )
        is ClipState.Done -> {
            // Sin pregunta: el clip ya quedó guardado en la galería. Aviso discreto que se va solo.
            LaunchedEffect(s.file) { delay(10_000); vm.dismissClip() }
            Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.BottomCenter) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 6.dp,
                ) {
                    Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(R.drawable.ic_check_circle, null, Modifier.size(20.dp), tint = OkGreen)
                        Column(Modifier.padding(horizontal = 10.dp).weight(1f, fill = false)) {
                            Text(
                                if (s.savedToGallery) "Clip guardado en la galería" else "Clip listo (no se pudo guardar en la galería)",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text("${formatSize(s.file.length())} · Movies/R1ProViewer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { shareFile(context, s.file, "video/mp4") }) { Text("Compartir") }
                        IconButton(onClick = vm::dismissClip) { AppIcon(R.drawable.ic_close, "Cerrar", Modifier.size(18.dp)) }
                    }
                }
            }
        }
        is ClipState.Failed -> AlertDialog(
            onDismissRequest = vm::dismissClip,
            title = { Text("No se pudo crear el clip") },
            text = { Text(s.message) },
            confirmButton = { TextButton(onClick = vm::dismissClip) { Text("OK") } },
        )
    }
}
