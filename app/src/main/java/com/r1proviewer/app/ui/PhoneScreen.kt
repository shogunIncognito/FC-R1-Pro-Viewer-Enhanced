package com.r1proviewer.app.ui

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.r1proviewer.app.R
import com.r1proviewer.app.shareFileUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Un archivo guardado por la app en la galería (Movies/R1ProViewer o Pictures/R1ProViewer). */
data class LocalMedia(
    val uri: Uri,
    val name: String,
    val isVideo: Boolean,
    val size: Long,
    val addedEpochSec: Long,
    val durationMs: Long,
) {
    val kind: String get() = when {
        !isVideo -> "Fotos"
        name.startsWith("R1_") -> "Clips"
        else -> "Videos descargados"
    }
}

private val DATE_FMT = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", Locale.forLanguageTag("es"))

suspend fun queryLocalMedia(context: Context): List<LocalMedia> = withContext(Dispatchers.IO) {
    val out = mutableListOf<LocalMedia>()
    for ((collection, isVideo) in listOf(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI to true,
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI to false,
    )) {
        val proj = buildList {
            add(MediaStore.MediaColumns._ID); add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.SIZE); add(MediaStore.MediaColumns.DATE_ADDED)
            if (isVideo) add(MediaStore.Video.Media.DURATION)
        }.toTypedArray()
        val (sel, args) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?" to arrayOf("%R1ProViewer%")
        else "${MediaStore.MediaColumns.DATA} LIKE ?" to arrayOf("%R1ProViewer%")
        runCatching {
            context.contentResolver.query(collection, proj, sel, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    out += LocalMedia(
                        uri = ContentUris.withAppendedId(collection, id),
                        name = c.getString(1) ?: "?",
                        isVideo = isVideo,
                        size = c.getLong(2),
                        addedEpochSec = c.getLong(3),
                        durationMs = if (isVideo) c.getLong(4) else 0,
                    )
                }
            }
        }
    }
    out.sortedByDescending { it.addedEpochSec }
}

/** Busca en la galería un video descargado por su nombre (p. ej. 20261204182045_000412.MP4). */
suspend fun findLocalVideo(context: Context, name: String): LocalMedia? =
    queryLocalMedia(context).firstOrNull { it.isVideo && it.name.equals(name, ignoreCase = true) }

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PhoneScreen(onPlay: (LocalMedia) -> Unit, bottomBar: @Composable () -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<LocalMedia>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var toDelete by remember { mutableStateOf<LocalMedia?>(null) }

    // Permiso para ver también lo guardado por instalaciones anteriores de la app.
    val perms = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { reload++ }
    LaunchedEffect(Unit) { permLauncher.launch(perms) }
    LaunchedEffect(reload) { items = queryLocalMedia(context) }

    // Borrar archivos que Android considera "de otra app" requiere confirmación del sistema.
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { reload++ }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("En el teléfono") },
                actions = { IconButton(onClick = { reload++ }) { Icon(Icons.Default.Refresh, "Recargar") } },
            )
        },
        bottomBar = bottomBar,
    ) { pad ->
        val list = items
        when {
            list == null -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { Text("Cargando…") }
            list.isEmpty() -> Box(Modifier.padding(pad).fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Aún no hay nada guardado. Los videos descargados, clips y fotos que guardes aparecerán aquí, y se pueden ver sin el intercomunicador.")
            }
            else -> LazyColumn(Modifier.padding(pad).fillMaxSize()) {
                list.groupBy { it.kind }.toSortedMap(compareBy { listOf("Videos descargados", "Clips", "Fotos").indexOf(it) })
                    .forEach { (kind, group) ->
                        item(key = "h-$kind") {
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "$kind · ${group.size} · ${formatSize(group.sumOf { it.size })}",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                        items(group, key = { it.uri.toString() }) { m ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            if (m.isVideo) onPlay(m) else context.startActivity(
                                                Intent(Intent.ACTION_VIEW).setDataAndType(m.uri, "image/*")
                                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                            )
                                        },
                                        onLongClick = { toDelete = m },
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                LocalThumb(m, Modifier.size(width = 128.dp, height = 72.dp).clip(RoundedCornerShape(6.dp)))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(m.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                                    val date = Instant.ofEpochSecond(m.addedEpochSec).atZone(ZoneId.systemDefault()).format(DATE_FMT)
                                    Text(
                                        listOfNotNull(
                                            date,
                                            m.durationMs.takeIf { it > 0 }?.let { formatDuration(it / 1000) },
                                            formatSize(m.size),
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                TextButton(onClick = { shareFileUri(context, m.uri, if (m.isVideo) "video/mp4" else "image/jpeg") }) { Text("Compartir") }
                            }
                            HorizontalDivider()
                        }
                    }
            }
        }
    }

    toDelete?.let { m ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("¿Borrar del teléfono?") },
            text = { Text("${m.name} (${formatSize(m.size)}) se borrará de la galería del teléfono.") },
            confirmButton = {
                Button(onClick = {
                    toDelete = null
                    try {
                        context.contentResolver.delete(m.uri, null, null)
                        reload++
                    } catch (e: SecurityException) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            val pi = MediaStore.createDeleteRequest(context.contentResolver, listOf(m.uri))
                            deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                        }
                    }
                }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun LocalThumb(m: LocalMedia, modifier: Modifier) {
    val context = LocalContext.current
    var bmp by remember(m.uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(m.uri) {
        bmp = withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    context.contentResolver.loadThumbnail(m.uri, Size(320, 180), null).asImageBitmap()
                else null
            }.getOrNull()
        }
    }
    Box(modifier.background(Color(0xFF263238)), contentAlignment = Alignment.Center) {
        bmp?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

/** Reproductor sencillo para archivos del teléfono (no necesita el intercomunicador). */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocalPlayerScreen(media: LocalMedia, startMs: Long = 0L, onBack: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    val player = remember(media.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(media.uri), startMs)
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    PauseOnBackground(player)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(media.name, maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") } },
                actions = { TextButton(onClick = { shareFileUri(context, media.uri, "video/mp4") }) { Text("Compartir") } },
            )
        },
    ) { pad ->
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.player_view, null) as PlayerView).apply {
                    this.player = player
                    keepScreenOn = true
                }
            },
            modifier = Modifier.padding(pad).fillMaxSize().background(Color.Black),
        )
    }
}
