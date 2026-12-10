package com.r1proviewer.app.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.R
import com.r1proviewer.app.download.Downloads
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.shareFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PHOTO_TIME = DateTimeFormatter.ofPattern("HH:mm:ss")
private val PHOTO_TITLE = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm:ss", Locale.forLanguageTag("es"))

/** Cuadrícula de fotos del intercomunicador, agrupadas por día (más recientes primero). */
@Composable
fun PhotoGrid(photos: List<VideoFile>, vm: AppViewModel, online: Boolean, onOpen: (VideoFile) -> Unit) {
    val saved by Downloads.downloaded.collectAsStateWithLifecycle()
    val groups = remember(photos) { photos.sortedByDescending { it.sortTime }.groupBy { it.day } }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(108.dp),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        groups.forEach { (day, items) ->
            item(key = "h-$day", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "${dayLabel(day)} · ${items.size} foto(s)",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 6.dp),
                )
            }
            items(items, key = { it.fpath }) { p ->
                Box(Modifier.padding(3.dp).aspectRatio(1f).clip(MaterialTheme.shapes.small).clickable { onOpen(p) }) {
                    PhotoThumb(p, vm, online)
                    Box(Modifier.align(Alignment.BottomStart).padding(4.dp)) {
                        Badge(p.start?.format(PHOTO_TIME) ?: p.name.take(8))
                    }
                    if (p.name in saved) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                        AppIcon(R.drawable.ic_download_done, "Guardada en el teléfono", Modifier.size(18.dp), tint = OkGreen)
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoThumb(p: VideoFile, vm: AppViewModel, online: Boolean) {
    var bmp by remember(p.name) { mutableStateOf(vm.thumbs.cached(p)) }
    var loading by remember(p.name) { mutableStateOf(bmp == null) }
    LaunchedEffect(p.name, online) {
        if (bmp == null) {
            loading = true
            bmp = vm.thumbs.loadPhoto(p) { vm.photoFile(it) }
        }
        loading = false
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Crossfade(targetState = bmp, animationSpec = tween(300), label = "fotoMini") { b ->
            when {
                b != null -> Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                loading -> Box(Modifier.fillMaxSize().shimmer())
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AppIcon(R.drawable.ic_photo_camera, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

/** Visor de una foto: pellizcar para zoom, doble toque para ampliar/restaurar; guardar, compartir y borrar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoScreen(photo: VideoFile, vm: AppViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(photo.fpath) {
        try {
            val f = vm.photoFile(photo)
            img = withContext(Dispatchers.Default) {
                // Se limita a ~2.500 px para no agotar memoria con fotos de 12 MP.
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, o)
                var sample = 1
                while (o.outWidth / (sample * 2) >= 2500) sample *= 2
                BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }
            if (img == null) error = "No se pudo abrir la foto"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = com.r1proviewer.app.net.friendlyError(e)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val b = img
        when {
            b != null -> Image(
                b, null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 6f)
                            offset = if (scale == 1f) Offset.Zero else offset + pan
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                        })
                    }
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
            )
            error != null -> Text(error!!, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(24.dp))
            else -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Text("Bajando la foto…", color = Color.White, modifier = Modifier.padding(top = 12.dp))
            }
        }
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black.copy(alpha = 0.45f), titleContentColor = Color.White),
            navigationIcon = { IconButton(onClick = onBack) { AppIcon(R.drawable.ic_close, "Cerrar", tint = Color.White) } },
            title = {
                Column {
                    Text("Foto", style = MaterialTheme.typography.titleMedium)
                    Text(photo.start?.format(PHOTO_TITLE) ?: photo.name, style = MaterialTheme.typography.bodySmall)
                }
            },
            modifier = Modifier.systemBarsPadding(),
        )
        Surface(
            color = Color.Black.copy(alpha = 0.55f),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().systemBarsPadding(),
        ) {
            Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly) {
                ActionTile(R.drawable.ic_save_alt, "Guardar", {
                    busy = true
                    scope.launch {
                        vm.toast(if (vm.savePhotoToGallery(photo)) "Foto guardada en Galería › Pictures/R1ProViewer" else "No se pudo guardar")
                        busy = false
                    }
                }, enabled = !busy && img != null)
                ActionTile(R.drawable.ic_share, "Compartir", {
                    scope.launch { runCatching { shareFile(context, vm.photoFile(photo), "image/jpeg") } }
                }, enabled = img != null)
                ActionTile(R.drawable.ic_delete, "Borrar", { confirmDelete = true }, enabled = !busy)
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { AppIcon(R.drawable.ic_delete, null) },
            title = { Text("¿Borrar esta foto?") },
            text = { Text("Se borrará de la memoria del intercomunicador. No se puede deshacer.") },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false
                    busy = true
                    vm.deleteFiles(listOf(photo)) { deleted ->
                        busy = false
                        if (photo.fpath in deleted) onBack()
                    }
                }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}
