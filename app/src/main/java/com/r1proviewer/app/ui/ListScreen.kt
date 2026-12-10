package com.r1proviewer.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.ListUi
import com.r1proviewer.app.R
import com.r1proviewer.app.Thumbnails
import com.r1proviewer.app.download.DlStatus
import com.r1proviewer.app.download.Downloads
import com.r1proviewer.app.net.ConnState
import com.r1proviewer.app.net.Trip
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.groupTrips
import com.r1proviewer.app.net.recordingBytesPerSecond
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ES = Locale.forLanguageTag("es")
private val HOUR_FMT = DateTimeFormatter.ofPattern("HH:mm")
private val SAVED_FMT = DateTimeFormatter.ofPattern("d MMM HH:mm", ES)

fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(ES, "%.1f GB", bytes / 1e9)
    bytes >= 10_000_000 -> String.format(ES, "%d MB", bytes / 1_000_000)
    else -> String.format(ES, "%.1f MB", bytes / 1e6)
}

fun formatDuration(sec: Long): String = when {
    sec < 60 -> "$sec s"
    sec < 3600 -> if (sec % 60 == 0L) "${sec / 60} min" else "${sec / 60} min ${sec % 60} s"
    else -> "${sec / 3600} h ${(sec % 3600) / 60} min"
}

/** Duración corta para las etiquetas sobre miniaturas: "9:59", "1:02:10". */
private fun shortDuration(sec: Long): String =
    if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, (sec % 3600) / 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    vm: AppViewModel,
    onOpen: (VideoFile) -> Unit,
    onDiagnostics: () -> Unit,
    onAbout: () -> Unit,
    onSettings: () -> Unit,
    onLive: () -> Unit,
    startDownload: (List<VideoFile>) -> Unit,
    onOpenLocal: (VideoFile) -> Unit = {},
    onStats: () -> Unit = {},
    onAppSettings: () -> Unit = {},
    onOpenPhoto: (VideoFile) -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
) {
    val conn by vm.conn.state.collectAsStateWithLifecycle()
    val ui by vm.list.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val selecting = selected.isNotEmpty()
    val dlStatus by Downloads.status.collectAsStateWithLifecycle()
    val downloaded by Downloads.downloaded.collectAsStateWithLifecycle()
    val wish by Downloads.wish.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val favNames = remember(favorites) { favorites.map { it.fileName }.toSet() }
    var confirmDelete by remember { mutableStateOf(false) }
    // Sin conexión se muestra la lista guardada; los videos no descargados se pueden "marcar".
    val offline = ui.offlineSince != null || conn !is ConnState.Ready
    var askWish by remember { mutableStateOf<VideoFile?>(null) }
    val openVideo: (VideoFile) -> Unit = { f ->
        when {
            !offline -> onOpen(f)
            f.name in downloaded -> onOpenLocal(f)
            else -> askWish = f
        }
    }
    val dayFilter by vm.dayFilter.collectAsStateWithLifecycle()
    var showCalendar by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    // Lista visible (con filtro de día aplicado).
    val visible = remember(ui.files, dayFilter) { ui.files?.let { fs -> dayFilter?.let { d -> fs.filter { it.day == d } } ?: fs } }

    BackHandler(enabled = selecting) { vm.clearSelection() }
    BackHandler(enabled = !selecting && dayFilter != null) { vm.setDayFilter(null) }

    Scaffold(
        topBar = {
            if (selecting) {
                val selFiles = ui.files.orEmpty().filter { it.fpath in selected }
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    navigationIcon = {
                        IconButton(onClick = vm::clearSelection) { AppIcon(R.drawable.ic_close, "Cancelar selección") }
                    },
                    title = {
                        Column {
                            Text("${selected.size} seleccionado(s)", style = MaterialTheme.typography.titleMedium)
                            Text(formatSize(selFiles.sumOf { it.size }), style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    actions = {
                        TextButton(onClick = { vm.setSelected(visible.orEmpty(), true) }) { Text("Todos") }
                        IconButton(onClick = {
                            if (offline) vm.markForDownload(selFiles) else startDownload(selFiles)
                            vm.clearSelection()
                        }) {
                            AppIcon(R.drawable.ic_download, if (offline) "Descargar al conectar" else "Descargar seleccionados")
                        }
                        if (!offline) IconButton(onClick = { confirmDelete = true }, enabled = ui.busy == null) {
                            AppIcon(R.drawable.ic_delete, "Borrar seleccionados")
                        }
                    },
                )
            } else {
                TopAppBar(
                    navigationIcon = { AppLogo(36.dp, Modifier.padding(start = 12.dp, end = 4.dp)) },
                    title = {
                        Column {
                            Text("R1 Pro Viewer", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            ConnectionPill(conn, ui)
                        }
                    },
                    actions = {
                        IconButton(onClick = { showCalendar = true }, enabled = !ui.files.isNullOrEmpty()) {
                            AppIcon(R.drawable.ic_calendar_month, "Filtrar por fecha")
                        }
                        IconButton(onClick = onSettings) { AppIcon(R.drawable.ic_settings, "Ajustes del intercomunicador") }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { AppIcon(R.drawable.ic_more_vert, "Más opciones") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Refrescar lista") },
                                    leadingIcon = { AppIcon(R.drawable.ic_refresh, null) },
                                    onClick = { menuOpen = false; vm.refresh() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Vista en vivo") },
                                    leadingIcon = { AppIcon(R.drawable.ic_videocam, null) },
                                    onClick = { menuOpen = false; onLive() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Estadísticas") },
                                    leadingIcon = { AppIcon(R.drawable.ic_bar_chart, null) },
                                    onClick = { menuOpen = false; onStats() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Ajustes de la app") },
                                    leadingIcon = { AppIcon(R.drawable.ic_tune, null) },
                                    onClick = { menuOpen = false; onAppSettings() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Diagnóstico") },
                                    leadingIcon = { AppIcon(R.drawable.ic_build, null) },
                                    onClick = { menuOpen = false; onDiagnostics() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Acerca de") },
                                    leadingIcon = { AppIcon(R.drawable.ic_info, null) },
                                    onClick = { menuOpen = false; onAbout() },
                                )
                            }
                        }
                    },
                )
            }
        },
        bottomBar = bottomBar,
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().animateContentSize()) {
            if (ui.busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            UpdatePanel(vm, showUpToDate = false)
            ConnectionNotice(conn, hasSavedList = ui.files != null, onReconnect = vm::reconnect)
            val autoRec by vm.autoRecording.collectAsStateWithLifecycle()
            if (conn is ConnState.Ready && autoRec == 0) {
                NoticeCard(
                    R.drawable.ic_error_outline,
                    "No volverá a grabar solo al desconectarte",
                    "\"Grabar al desconectar la app\" está apagado: revisa que el intercomunicador esté grabando antes de salir.",
                    isError = true,
                ) { TextButton(onClick = onSettings) { Text("Ir a Ajustes") } }
            }
            val battery by vm.battery.collectAsStateWithLifecycle()
            if (conn is ConnState.Ready && vm.isLowBattery(battery)) {
                NoticeCard(
                    R.drawable.ic_battery_std,
                    "Batería del intercomunicador: ${com.r1proviewer.app.net.batteryLabel(battery)}",
                    "Cárgalo pronto: si se apaga, deja de grabar.",
                    isError = battery == "3" || battery == "4",
                )
            }
            DownloadsBanner(dlStatus, ui.files.orEmpty())
            ui.busy?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall) }
            ui.error?.let { msg ->
                NoticeCard(R.drawable.ic_error_outline, "No se pudo cargar la lista", msg, isError = true) {
                    Button(onClick = vm::refresh) { Text("Reintentar") }
                }
            }
            dayFilter?.let { d ->
                InputChip(
                    selected = true,
                    onClick = { showCalendar = true },
                    label = { Text(dayLabel(d)) },
                    leadingIcon = { AppIcon(R.drawable.ic_calendar_month, null, Modifier.size(18.dp)) },
                    trailingIcon = {
                        AppIcon(R.drawable.ic_close, "Quitar filtro", Modifier.size(18.dp).clickable { vm.setDayFilter(null) })
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            val showPhotos by vm.showPhotos.collectAsStateWithLifecycle()
            val visiblePhotos = remember(ui.photos, dayFilter) { dayFilter?.let { d -> ui.photos.filter { it.day == d } } ?: ui.photos }
            if (ui.photos.isNotEmpty()) {
                Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showPhotos, onClick = { vm.showPhotos.value = false },
                        label = { Text("Videos · ${visible?.size ?: 0}") },
                        leadingIcon = { AppIcon(R.drawable.ic_videocam, null, Modifier.size(18.dp)) },
                    )
                    FilterChip(
                        selected = showPhotos, onClick = { vm.clearSelection(); vm.showPhotos.value = true },
                        label = { Text("Fotos · ${visiblePhotos.size}") },
                        leadingIcon = { AppIcon(R.drawable.ic_photo_camera, null, Modifier.size(18.dp)) },
                    )
                }
            }
            val files = visible
            if (showPhotos && ui.photos.isNotEmpty()) {
                if (visiblePhotos.isEmpty()) EmptyState(R.drawable.ic_photo_camera, "Sin fotos ese día", "Elige otro día en el calendario.")
                else PullToRefreshBox(isRefreshing = ui.loading, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
                    PhotoGrid(visiblePhotos, vm, online = !offline, onOpen = onOpenPhoto)
                }
            } else when {
                files == null && (ui.loading || conn is ConnState.Checking) -> SkeletonList()
                files == null -> EmptyState(
                    R.drawable.ic_wifi,
                    "Esperando al intercomunicador",
                    "Cuando el teléfono esté conectado a su Wi-Fi, aquí aparecerán tus grabaciones.",
                )
                files.isEmpty() -> EmptyState(
                    R.drawable.ic_video_library,
                    if (dayFilter != null) "Sin videos ese día" else "Memoria vacía",
                    if (dayFilter != null) "Elige otro día en el calendario." else "No hay grabaciones en el intercomunicador.",
                )
                // Deslizar hacia abajo para refrescar la lista.
                else -> PullToRefreshBox(isRefreshing = ui.loading, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) {
                    FileList(
                        files, vm.thumbs, selected, dlStatus, downloaded, wish, online = !offline, favNames = favNames,
                        onClick = { f -> if (selecting) vm.toggleSelected(f) else openVideo(f) },
                        onLongClick = vm::toggleSelected,
                        onDayClick = { items ->
                            if (selecting) vm.setSelected(items, !items.all { it.fpath in selected })
                        },
                        onTripToggle = { items -> vm.setSelected(items, !items.all { it.fpath in selected }) },
                    )
                }
            }
        }
    }

    if (showCalendar) {
        RecordingsCalendarDialog(
            files = ui.files.orEmpty(),
            selected = dayFilter,
            onPick = { vm.setDayFilter(it); showCalendar = false },
            onClear = { vm.setDayFilter(null); showCalendar = false },
            onDismiss = { showCalendar = false },
        )
    }

    askWish?.let { f ->
        AlertDialog(
            onDismissRequest = { askWish = null },
            icon = { AppIcon(R.drawable.ic_wifi_off, null) },
            title = { Text("Sin conexión") },
            text = {
                Text(
                    if (f.fpath in wish) "Este video ya está marcado: se descargará solo la próxima vez que te conectes al intercomunicador."
                    else "Este video está en el intercomunicador y no lo tienes en el teléfono. ¿Lo marco para que se descargue solo la próxima vez que te conectes?",
                )
            },
            confirmButton = {
                if (f.fpath in wish) TextButton(onClick = { vm.unmarkForDownload(f); askWish = null }) { Text("Quitar marca") }
                else Button(onClick = { vm.markForDownload(listOf(f)); askWish = null }) { Text("Descargar al conectar") }
            },
            dismissButton = { TextButton(onClick = { askWish = null }) { Text("Cerrar") } },
        )
    }

    if (confirmDelete) {
        val targets = ui.files.orEmpty().filter { it.fpath in selected }
        val protected = targets.count { it.readOnly }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { AppIcon(R.drawable.ic_delete, null) },
            title = { Text("¿Borrar ${targets.size} video(s)?") },
            text = {
                Text(
                    "Se borrarán ${formatSize(targets.sumOf { it.size })} de la memoria del intercomunicador. " +
                        "No se puede deshacer." +
                        if (protected > 0) "\n\n$protected están marcados como PROTEGIDOS; puede que no se dejen borrar." else "",
                )
            },
            confirmButton = {
                Button(onClick = { confirmDelete = false; vm.deleteFiles(targets) }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

/** Estado de conexión compacto bajo el título: "● Conectado · 119 videos · 605 MB (≈ 8 min)". */
@Composable
private fun ConnectionPill(state: ConnState, ui: ListUi) {
    if (state !is ConnState.Ready && ui.offlineSince != null && state !is ConnState.Checking) {
        val at = java.time.Instant.ofEpochMilli(ui.offlineSince).atZone(java.time.ZoneId.systemDefault())
        StatusPill("Sin conexión · lista del ${at.format(SAVED_FMT)}", MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    when (state) {
        ConnState.Ready -> {
            val parts = buildList {
                add("Conectado")
                ui.files?.let { add("${it.size} videos") }
                ui.freeBytes?.let { free ->
                    // Informativo: minutos de grabación que caben, según el tamaño real de tus videos.
                    val mins = ui.files?.let { recordingBytesPerSecond(it) }?.let { bps -> free / bps / 60 }
                    add("libre ${formatSize(free)}" + (mins?.let { " ≈ $it min" } ?: ""))
                }
            }
            StatusPill(parts.joinToString(" · "), OkGreen)
        }
        ConnState.Checking -> StatusPill("Conectando…", Amber)
        ConnState.Searching -> StatusPill("Sin conexión", MaterialTheme.colorScheme.onSurfaceVariant)
        is ConnState.NotReachable -> StatusPill("No responde", MaterialTheme.colorScheme.error)
    }
}

/** Ayuda solo cuando NO hay conexión. */
@Composable
private fun ConnectionNotice(state: ConnState, hasSavedList: Boolean, onReconnect: () -> Unit) {
    val context = LocalContext.current
    val openWifi = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
    when (state) {
        ConnState.Searching -> if (hasSavedList) NoticeCard(
            R.drawable.ic_wifi_off,
            "Viendo tu última lista guardada",
            "Los videos que ya descargaste se pueden ver; los demás se pueden marcar para bajarlos al conectarte.",
        ) {
            TextButton(onClick = openWifi) { Text("Conectar") }
        } else NoticeCard(
            R.drawable.ic_wifi_off,
            "Conecta el teléfono al intercomunicador",
            "Enciende el Wi-Fi del R1 Pro y conéctate a su red (de fábrica se llama FreedConn). Si el teléfono avisa que no tiene internet, elige mantener la conexión.",
        ) {
            Button(onClick = openWifi) { Text("Abrir Wi-Fi") }
            OutlinedButton(onClick = onReconnect) { Text("Reconectar") }
        }
        is ConnState.NotReachable -> NoticeCard(R.drawable.ic_error_outline, "El intercomunicador no responde", state.reason, isError = true) {
            Button(onClick = onReconnect) { Text("Reconectar") }
            OutlinedButton(onClick = openWifi) { Text("Wi-Fi") }
        }
        else -> Unit
    }
}

/** Compatibilidad con pantallas que aún usan la tarjeta simple. */
@Composable
fun MessageCard(text: String, isError: Boolean, buttons: @Composable () -> Unit) {
    NoticeCard(if (isError) R.drawable.ic_error_outline else R.drawable.ic_info, text, null, isError) { buttons() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileList(
    files: List<VideoFile>,
    thumbs: Thumbnails,
    selected: Set<String>,
    dlStatus: Map<String, DlStatus>,
    downloaded: Set<String>,
    wish: Set<String>,
    online: Boolean,
    favNames: Set<String>,
    onClick: (VideoFile) -> Unit,
    onLongClick: (VideoFile) -> Unit,
    onDayClick: (List<VideoFile>) -> Unit,
    onTripToggle: (List<VideoFile>) -> Unit,
) {
    // Día → viajes (más reciente primero); dentro de cada viaje, trozos en orden cronológico.
    val groups = remember(files) {
        files.groupBy { it.day }.mapValues { (_, items) -> groupTrips(items).reversed() }
    }
    val selecting = selected.isNotEmpty()
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 12.dp)) {
        groups.forEach { (day, trips) ->
            val dayFiles = trips.flatMap { it.files }
            stickyHeader(key = "h-$day") {
                DayHeader(day, dayFiles, selecting, allSelected = dayFiles.all { it.fpath in selected }) { onDayClick(dayFiles) }
            }
            trips.forEach { trip ->
                if (trip.files.size == 1) {
                    val f = trip.first
                    item(key = f.fpath) {
                        Box(Modifier.animateItem()) { VideoCard(f, thumbs, selecting, f.fpath in selected, dlStatus[f.fpath], f.name in downloaded, onClick, onLongClick, wished = f.fpath in wish, online = online, favorite = f.name in favNames) }
                    }
                } else {
                    val open = expanded[trip.id] == true
                    item(key = "t-${trip.id}") {
                        Box(Modifier.animateItem()) { TripCard(
                            trip, thumbs, selecting,
                            allSelected = trip.files.all { it.fpath in selected },
                            expanded = open,
                            downloadedCount = trip.files.count { it.name in downloaded },
                            online = online,
                            onClick = { if (selecting) onTripToggle(trip.files) else onClick(trip.first) },
                            onLongClick = { onTripToggle(trip.files) },
                            onToggleExpand = { expanded[trip.id] = !open },
                        ) }
                    }
                    if (open) {
                        items(trip.files, key = { it.fpath }) { f ->
                            Box(Modifier.animateItem().padding(start = 24.dp)) {
                                VideoCard(f, thumbs, selecting, f.fpath in selected, dlStatus[f.fpath], f.name in downloaded, onClick, onLongClick, compact = true, wished = f.fpath in wish, online = online, favorite = f.name in favNames)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayHeader(day: LocalDate?, items: List<VideoFile>, selecting: Boolean, allSelected: Boolean, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth().clickable(enabled = selecting, onClick = onClick)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(dayLabel(day), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${items.size} videos · ${formatDuration(items.sumOf { it.durationSec })} · ${formatSize(items.sumOf { it.size })}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selecting) Checkbox(checked = allSelected, onCheckedChange = { onClick() })
        }
    }
}

/** Tarjeta de un viaje (varios trozos seguidos). Tocar = reproducir desde el inicio del viaje. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TripCard(
    trip: Trip,
    thumbs: Thumbnails,
    selecting: Boolean,
    allSelected: Boolean,
    expanded: Boolean,
    downloadedCount: Int,
    online: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleExpand: () -> Unit,
) {
    ItemCard(selected = allSelected, onClick = onClick, onLongClick = onLongClick) {
        if (selecting) Checkbox(checked = allSelected, onCheckedChange = { onClick() })
        Box {
            Thumb(trip.first, thumbs, Modifier.size(width = 136.dp, height = 76.dp).clip(MaterialTheme.shapes.small), online)
            Badge(shortDuration(trip.durationSec), Modifier.align(Alignment.BottomEnd).padding(4.dp))
            Badge("${trip.files.size}", Modifier.align(Alignment.TopStart).padding(4.dp), icon = R.drawable.ic_video_library)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(R.drawable.ic_two_wheeler, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(
                    "${trip.start?.format(HOUR_FMT) ?: "--:--"} – ${trip.end?.format(HOUR_FMT) ?: "--:--"}",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                "Viaje · ${trip.files.size} trozos · ${formatSize(trip.size)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (downloadedCount > 0) DownloadedLabel(if (downloadedCount == trip.files.size) "En el teléfono" else "$downloadedCount de ${trip.files.size} en el teléfono")
        }
        IconButton(onClick = onToggleExpand) {
            AppIcon(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more, if (expanded) "Ocultar trozos" else "Ver trozos")
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoCard(
    f: VideoFile,
    thumbs: Thumbnails,
    selecting: Boolean,
    isSelected: Boolean,
    dl: DlStatus?,
    isDownloaded: Boolean,
    onClick: (VideoFile) -> Unit,
    onLongClick: (VideoFile) -> Unit,
    compact: Boolean = false,
    wished: Boolean = false,
    online: Boolean = true,
    favorite: Boolean = false,
) {
    ItemCard(selected = isSelected, onClick = { onClick(f) }, onLongClick = { onLongClick(f) }) {
        if (selecting) Checkbox(checked = isSelected, onCheckedChange = { onClick(f) })
        val w = if (compact) 112.dp else 136.dp
        Box {
            Thumb(f, thumbs, Modifier.size(width = w, height = w * 9 / 16).clip(MaterialTheme.shapes.small), online)
            Badge((if (f.durationIsEstimate) "≈" else "") + shortDuration(f.durationSec), Modifier.align(Alignment.BottomEnd).padding(4.dp))
            if (f.readOnly) Badge("", Modifier.align(Alignment.TopStart).padding(4.dp), icon = R.drawable.ic_lock)
            if (favorite) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                AppIcon(R.drawable.ic_star, "Tiene favoritos", Modifier.size(18.dp), tint = Amber)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val from = f.start?.format(HOUR_FMT) ?: "--:--"
            val to = f.end?.takeIf { !f.durationIsEstimate }?.format(HOUR_FMT)
            Text(if (to != null) "$from – $to" else from, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                formatSize(f.size) + if (f.readOnly) " · protegido" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (dl) {
                is DlStatus.Running -> {
                    Text("Descargando ${(dl.progress * 100).toInt()} %", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    LinearProgressIndicator(progress = { dl.progress }, modifier = Modifier.fillMaxWidth().padding(top = 3.dp))
                }
                is DlStatus.Retrying -> Text("Reintentando descarga…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                is DlStatus.Failed -> Text("Descarga falló: ${dl.message}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
                DlStatus.Queued -> Text("En cola de descarga", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                null -> when {
                    isDownloaded -> DownloadedLabel("En el teléfono")
                    wished -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        AppIcon(R.drawable.ic_download, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(4.dp))
                        Text("Se descargará al conectar", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadedLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        AppIcon(R.drawable.ic_download_done, null, Modifier.size(14.dp), tint = OkGreen)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = OkGreen)
    }
}

/** Contenedor común de las tarjetas de la lista. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ItemCard(
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
private fun Thumb(f: VideoFile, thumbs: Thumbnails, modifier: Modifier, online: Boolean = true) {
    var bmp by remember(f.name) { mutableStateOf(thumbs.cached(f)) }
    var loading by remember(f.name) { mutableStateOf(bmp == null) }
    // Solo se pide cuando la fila es visible; si se sale de pantalla, se cancela.
    // Se reintenta al recuperar la conexión (sin conexión solo hay las guardadas en disco).
    LaunchedEffect(f.name, online) {
        if (bmp == null) {
            loading = true
            bmp = thumbs.load(f)
        }
        loading = false
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        Crossfade(targetState = bmp, animationSpec = tween(350), label = "thumb") { b ->
            when {
                b != null -> Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                loading -> Box(Modifier.fillMaxSize().shimmer())
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AppIcon(R.drawable.ic_videocam, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

/** Resumen de descargas activas arriba de la lista. */
@Composable
private fun DownloadsBanner(status: Map<String, DlStatus>, files: List<VideoFile>) {
    if (status.isEmpty()) return
    val context = LocalContext.current
    val running = status.entries.firstOrNull { it.value is DlStatus.Running || it.value is DlStatus.Retrying }
    val queued = status.values.count { it == DlStatus.Queued }
    val failed = status.values.count { it is DlStatus.Failed }
    val name = running?.let { e -> files.firstOrNull { it.fpath == e.key }?.name ?: e.key.substringAfterLast('\\') }
    val title = when (val st = running?.value) {
        is DlStatus.Running -> "Descargando · ${(st.progress * 100).toInt()} %" +
            (if (st.bytesPerSec > 0) " · ${String.format(ES, "%.1f", st.bytesPerSec / 1e6)} MB/s" else "") +
            (if (st.bytesPerSec > 0) " · faltan ${formatDuration(((st.total - st.done) / st.bytesPerSec).toLong().coerceAtLeast(1))}" else "")
        is DlStatus.Retrying -> "Reintentando descarga (${st.attempt})"
        else -> "Descargas"
    }
    val detail = listOfNotNull(
        name,
        (running?.value as? DlStatus.Retrying)?.reason,
        queued.takeIf { it > 0 }?.let { "$it en cola" },
        failed.takeIf { it > 0 }?.let { "$it con error" },
        "Se guardan en Galería › Movies/R1ProViewer; puedes apagar la pantalla.",
        "Consejo: desconecta el Bluetooth del intercomunicador mientras descargas (se interfieren y baja la velocidad).",
    ).joinToString(" · ")
    NoticeCard(R.drawable.ic_download, title, detail) {
        (running?.value as? DlStatus.Running)?.let {
            LinearProgressIndicator(progress = { it.progress }, modifier = Modifier.weight(1f).height(6.dp).padding(top = 14.dp))
        }
        TextButton(onClick = { Downloads.cancelAll(context) }) { Text("Cancelar") }
    }
}
