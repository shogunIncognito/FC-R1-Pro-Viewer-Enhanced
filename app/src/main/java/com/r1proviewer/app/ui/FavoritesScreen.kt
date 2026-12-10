package com.r1proviewer.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.R
import com.r1proviewer.app.download.Downloads
import com.r1proviewer.app.net.ConnState
import com.r1proviewer.app.net.Favorite
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.clipOffsetFor
import com.r1proviewer.app.net.parseClipName
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MOMENT_FMT = DateTimeFormatter.ofPattern("EEE d MMM yyyy · HH:mm:ss", Locale.forLanguageTag("es"))

/**
 * Momentos marcados como favoritos (se guardan en el teléfono, funcionan sin conexión).
 * Desde aquí: ver en ese segundo, armar un clip de ±1 min o guardar el trozo completo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    vm: AppViewModel,
    onPlay: (Favorite, VideoFile, Boolean) -> Unit,
    onPlayLocal: (Favorite) -> Unit,
    onPlayLocalMedia: (LocalMedia, Long) -> Unit,
    startDownload: (List<VideoFile>) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val ui by vm.list.collectAsStateWithLifecycle()
    val conn by vm.conn.state.collectAsStateWithLifecycle()
    val downloaded by Downloads.downloaded.collectAsStateWithLifecycle()
    val wish by Downloads.wish.collectAsStateWithLifecycle()
    val online = conn is ConnState.Ready && ui.offlineSince == null
    val byName = remember(ui.files) { ui.files.orEmpty().associateBy { it.name } }
    var editing by remember { mutableStateOf<Favorite?>(null) }
    var removing by remember { mutableStateOf<Favorite?>(null) }

    // Clips guardados en la galería (su nombre trae inicio y duración): sirven para ver un
    // favorito SIN conexión aunque no se haya descargado el trozo completo.
    val context = LocalContext.current
    var localClips by remember { mutableStateOf<List<Pair<LocalMedia, Pair<java.time.LocalDateTime, Long>>>>(emptyList()) }
    LaunchedEffect(favorites.size) {
        val gallery = queryLocalMedia(context).filter { it.isVideo }
        // También los clips recién creados que siguen en la carpeta temporal de la app.
        val temp = withContext(Dispatchers.IO) {
            vm.shareDir.listFiles().orEmpty().filter { it.name.endsWith(".mp4", true) }.map { f ->
                LocalMedia(android.net.Uri.fromFile(f), f.name, true, f.length(), f.lastModified() / 1000, 0)
            }
        }
        localClips = (gallery + temp).mapNotNull { m -> parseClipName(m.name)?.let { m to it } }
        com.r1proviewer.app.AppLog.info(
            "Favoritos: ${gallery.size} videos en galería, ${temp.size} temporales, clips reconocidos: " +
                localClips.joinToString { it.first.name }.ifEmpty { "ninguno" },
        )
    }
    fun clipFor(fav: Favorite): Pair<LocalMedia, Long>? {
        val moment = fav.moment ?: return null
        return localClips.firstNotNullOfOrNull { (m, span) -> clipOffsetFor(moment, span.first, span.second)?.let { m to it } }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { AppLogo(36.dp, Modifier.padding(start = 12.dp, end = 4.dp)) },
                title = {
                    Column {
                        Text("Favoritos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text("${favorites.size} momento(s) marcados", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
            )
        },
        bottomBar = bottomBar,
    ) { pad ->
        if (favorites.isEmpty()) {
            Box(Modifier.padding(pad)) {
                EmptyState(
                    R.drawable.ic_star_border, "Aún no hay favoritos",
                    "Mientras ves un video, toca la estrella para marcar un momento. Aquí podrás volver a él, " +
                        "guardar un clip o una copia en el teléfono.",
                )
            }
            return@Scaffold
        }
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(favorites, key = { it.id }) { fav ->
                val file = byName[fav.fileName]
                val isDown = fav.fileName in downloaded
                val clip = clipFor(fav)
                FavoriteCard(
                    fav = fav,
                    vm = vm,
                    status = when {
                        isDown -> "Trozo completo en el teléfono"
                        clip != null -> "Clip guardado en el teléfono"
                        fav.fpath in wish -> "Se descargará al conectar"
                        file != null && online -> "En el intercomunicador"
                        file != null -> "En el intercomunicador (sin conexión ahora)"
                        else -> "Ya no está en el intercomunicador"
                    },
                    statusOk = isDown || clip != null,
                    onView = {
                        when {
                            file != null && online -> onPlay(fav, file, false)
                            isDown -> onPlayLocal(fav)
                            clip != null -> onPlayLocalMedia(clip.first, clip.second)
                            else -> {
                                com.r1proviewer.app.AppLog.info("Favorito sin copia local: ${fav.fileName} @ ${fav.posMs} ms (momento ${fav.moment})")
                                vm.toast(if (file == null) "Este video ya no está en el intercomunicador" else "Conéctate al intercomunicador para verlo")
                            }
                        }
                    },
                    onClip = {
                        if (file != null && online) onPlay(fav, file, true)
                        else vm.toast("Conéctate al intercomunicador para crear el clip")
                    },
                    onCopy = when {
                        isDown -> null
                        file != null && online -> ({ startDownload(listOf(file)) })
                        file != null -> ({ vm.markForDownload(listOf(file)) })
                        else -> null
                    },
                    onEdit = { editing = fav },
                    onRemove = { removing = fav },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }

    editing?.let { fav ->
        var note by remember(fav.id) { mutableStateOf(fav.note) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Nota del favorito") },
            text = { OutlinedTextField(note, { note = it }, singleLine = true, label = { Text("Nota") }) },
            confirmButton = { Button(onClick = { vm.updateFavoriteNote(fav.id, note); editing = null }) { Text("Guardar") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancelar") } },
        )
    }
    removing?.let { fav ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("¿Quitar de favoritos?") },
            text = { Text("Solo se quita la marca; el video no se borra.") },
            confirmButton = { Button(onClick = { vm.removeFavorite(fav.id); removing = null }) { Text("Quitar") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun FavoriteCard(
    fav: Favorite,
    vm: AppViewModel,
    status: String,
    statusOk: Boolean,
    onView: () -> Unit,
    onClip: () -> Unit,
    onCopy: (() -> Unit)?,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    var img by remember(fav.id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(fav.id) {
        img = withContext(Dispatchers.IO) {
            vm.favoriteThumb(fav.id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
        }
    }
    Card(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(onClick = onView)) {
                Box(
                    Modifier.size(136.dp, 76.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    img?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        ?: AppIcon(R.drawable.ic_star, null, Modifier.size(28.dp), tint = Amber)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        fav.moment?.format(MOMENT_FMT)?.replaceFirstChar { it.titlecase(Locale.forLanguageTag("es")) } ?: fav.fileName,
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    )
                    if (fav.note.isNotBlank()) Text(fav.note, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        if (statusOk) {
                            AppIcon(R.drawable.ic_verified_user, null, Modifier.size(14.dp), tint = OkGreen)
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            status, style = MaterialTheme.typography.labelSmall,
                            color = if (statusOk) OkGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }) { AppIcon(R.drawable.ic_more_vert, "Opciones") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Editar nota") }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(text = { Text("Quitar de favoritos") }, onClick = { menu = false; onRemove() })
                    }
                }
            }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onView, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    AppIcon(R.drawable.ic_play_circle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Ver")
                }
                FilledTonalButton(onClick = onClip, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    AppIcon(R.drawable.ic_content_cut, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Clip ±1 min")
                }
                if (onCopy != null) FilledTonalButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    AppIcon(R.drawable.ic_download, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Copia")
                }
            }
        }
    }
}
