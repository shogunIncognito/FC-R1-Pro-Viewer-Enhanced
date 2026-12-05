package com.r1proviewer.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.mutableStateMapOf
import com.r1proviewer.app.net.Trip
import com.r1proviewer.app.net.groupTrips
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.filled.Settings
import com.r1proviewer.app.download.DlStatus
import com.r1proviewer.app.download.Downloads
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.Thumbnails
import com.r1proviewer.app.net.ConnState
import com.r1proviewer.app.net.VideoFile
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ES = Locale.forLanguageTag("es")
private val DAY_FMT = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' yyyy", ES)
private val HOUR_FMT = DateTimeFormatter.ofPattern("HH:mm")

fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(ES, "%.1f GB", bytes / 1e9)
    bytes >= 10_000_000 -> String.format(ES, "%d MB", bytes / 1_000_000)
    else -> String.format(ES, "%.1f MB", bytes / 1e6)
}

/** Bytes por segundo de grabación, promediando los videos con duración real conocida. */
fun recordingBytesPerSecond(files: List<VideoFile>): Long? {
    val real = files.filter { !it.durationIsEstimate && it.durationSec > 30 }
    val secs = real.sumOf { it.durationSec }
    return if (secs > 0) (real.sumOf { it.size } / secs).takeIf { it > 0 } else null
}

fun formatDuration(sec: Long): String = when {
    sec < 60 -> "$sec s"
    sec < 3600 -> if (sec % 60 == 0L) "${sec / 60} min" else "${sec / 60} min ${sec % 60} s"
    else -> "${sec / 3600} h ${(sec % 3600) / 60} min"
}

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
    bottomBar: @Composable () -> Unit = {},
) {
    val conn by vm.conn.state.collectAsStateWithLifecycle()
    val ui by vm.list.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val selecting = selected.isNotEmpty()
    val dlStatus by Downloads.status.collectAsStateWithLifecycle()
    val downloaded by Downloads.downloaded.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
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
                    navigationIcon = {
                        IconButton(onClick = vm::clearSelection) { Icon(Icons.Default.Close, "Cancelar selección") }
                    },
                    title = {
                        Column {
                            Text("${selected.size} seleccionado(s)")
                            Text(formatSize(selFiles.sumOf { it.size }), style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    actions = {
                        TextButton(onClick = { vm.setSelected(visible.orEmpty(), true) }) { Text("Todos") }
                        TextButton(onClick = { startDownload(selFiles); vm.clearSelection() }) { Text("⬇ Bajar") }
                        IconButton(onClick = { confirmDelete = true }, enabled = ui.busy == null) {
                            Icon(Icons.Default.Delete, "Borrar seleccionados")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text("R1 Pro Viewer") },
                    actions = {
                        IconButton(onClick = { showCalendar = true }, enabled = !ui.files.isNullOrEmpty()) {
                            Icon(Icons.Default.DateRange, "Filtrar por fecha")
                        }
                        IconButton(onClick = vm::refresh) { Icon(Icons.Default.Refresh, "Refrescar lista") }
                        IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Ajustes del intercomunicador") }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "Más opciones") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("Vista en vivo") },
                                    leadingIcon = { Icon(Icons.Default.PlayArrow, null) },
                                    onClick = { menuOpen = false; onLive() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Diagnóstico") },
                                    leadingIcon = { Icon(Icons.Default.Build, null) },
                                    onClick = { menuOpen = false; onDiagnostics() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Acerca de") },
                                    leadingIcon = { Icon(Icons.Default.Info, null) },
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
        Column(Modifier.padding(pad).fillMaxSize()) {
            UpdatePanel(vm, showUpToDate = false)
            ConnectionBanner(conn, ui, onReconnect = vm::reconnect)
            DownloadsBanner(dlStatus, ui.files.orEmpty())
            if (ui.loading || ui.busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            ui.busy?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            ui.error?.let { msg ->
                MessageCard(msg, isError = true) {
                    Button(onClick = vm::refresh) { Text("Reintentar") }
                }
            }
            dayFilter?.let { d ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    AssistChip(
                        onClick = { showCalendar = true },
                        label = { Text("📅 " + d.format(DAY_FMT).replaceFirstChar { it.titlecase(ES) }) },
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { vm.setDayFilter(null) }) { Text("✕ Ver todos") }
                }
            }
            val files = visible
            when {
                files == null -> CenterText(if (ui.loading) "Cargando lista de videos…" else "Esperando conexión con el intercomunicador…")
                files.isEmpty() -> CenterText(if (dayFilter != null) "No hay videos ese día." else "No hay videos en la memoria del intercomunicador.")
                else -> FileList(
                    files, vm.thumbs, selected, dlStatus, downloaded,
                    onClick = { f -> if (selecting) vm.toggleSelected(f) else onOpen(f) },
                    onLongClick = vm::toggleSelected,
                    onDayClick = { items ->
                        if (selecting) vm.setSelected(items, !items.all { it.fpath in selected })
                    },
                    onTripToggle = { items -> vm.setSelected(items, !items.all { it.fpath in selected }) },
                )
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

    if (confirmDelete) {
        val targets = ui.files.orEmpty().filter { it.fpath in selected }
        val protected = targets.count { it.readOnly }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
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

@Composable
private fun CenterText(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ConnectionBanner(state: ConnState, ui: com.r1proviewer.app.ListUi, onReconnect: () -> Unit) {
    val context = LocalContext.current
    val openWifi = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
    when (state) {
        ConnState.Ready -> {
            val info = buildList {
                add("● Conectado")
                ui.files?.let { add("${it.size} videos") }
                ui.freeBytes?.let { free ->
                    // Informativo: minutos de grabación que caben, según el tamaño real de tus videos.
                    val mins = ui.files?.let { recordingBytesPerSecond(it) }?.let { bps -> free / bps / 60 }
                    add("libre: ${formatSize(free)}" + (mins?.let { " (≈ $it min de grabación)" } ?: ""))
                }
            }.joinToString(" · ")
            Text(
                info,
                color = Color(0xFF2E7D32),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        ConnState.Checking -> MessageCard("Comprobando conexión con 192.168.1.254…", isError = false) {}
        ConnState.Searching -> MessageCard(
            "Buscando la red Wi-Fi del intercomunicador.\n\n" +
                "1. Enciende el Wi-Fi del R1 Pro.\n" +
                "2. En Ajustes → Wi-Fi del teléfono, conéctate a la red FreedConn.\n" +
                "3. Si el teléfono avisa que la red no tiene internet, elige mantener la conexión.",
            isError = false,
        ) {
            Button(onClick = openWifi) { Text("Abrir ajustes Wi-Fi") }
            OutlinedButton(onClick = onReconnect) { Text("Reconectar") }
        }
        is ConnState.NotReachable -> MessageCard(state.reason, isError = true) {
            Button(onClick = onReconnect) { Text("Reconectar") }
            OutlinedButton(onClick = openWifi) { Text("Ajustes Wi-Fi") }
        }
    }
}

@Composable
fun MessageCard(text: String, isError: Boolean, buttons: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer
            else MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(text)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileList(
    files: List<VideoFile>,
    thumbs: Thumbnails,
    selected: Set<String>,
    dlStatus: Map<String, DlStatus>,
    downloaded: Set<String>,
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
    LazyColumn(Modifier.fillMaxSize()) {
        groups.forEach { (day, trips) ->
            val dayFiles = trips.flatMap { it.files }
            stickyHeader(key = "h-$day") {
                DayHeader(day, dayFiles, selecting, allSelected = dayFiles.all { it.fpath in selected }) { onDayClick(dayFiles) }
            }
            trips.forEach { trip ->
                if (trip.files.size == 1) {
                    val f = trip.first
                    item(key = f.fpath) {
                        FileRow(f, thumbs, selecting, f.fpath in selected, dlStatus[f.fpath], f.name in downloaded, onClick, onLongClick)
                        HorizontalDivider()
                    }
                } else {
                    val open = expanded[trip.id] == true
                    item(key = "t-${trip.id}") {
                        TripRow(
                            trip, thumbs, selecting,
                            allSelected = trip.files.all { it.fpath in selected },
                            expanded = open,
                            onClick = { if (selecting) onTripToggle(trip.files) else onClick(trip.first) },
                            onLongClick = { onTripToggle(trip.files) },
                            onToggleExpand = { expanded[trip.id] = !open },
                        )
                        HorizontalDivider()
                    }
                    if (open) {
                        items(trip.files, key = { it.fpath }) { f ->
                            Box(Modifier.padding(start = 20.dp)) {
                                FileRow(f, thumbs, selecting, f.fpath in selected, dlStatus[f.fpath], f.name in downloaded, onClick, onLongClick)
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

/** Fila de un viaje (varios trozos seguidos). Tocar = reproducir desde el inicio del viaje. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TripRow(
    trip: Trip,
    thumbs: Thumbnails,
    selecting: Boolean,
    allSelected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleExpand: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (allSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) Checkbox(checked = allSelected, onCheckedChange = { onClick() })
        Box {
            Thumb(trip.first, thumbs, Modifier.size(width = 128.dp, height = 72.dp).clip(RoundedCornerShape(6.dp)))
            Surface(
                color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(4.dp),
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
            ) {
                Text("${trip.files.size} trozos", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "🏍 ${trip.start?.format(HOUR_FMT) ?: "--:--"} – ${trip.end?.format(HOUR_FMT) ?: "--:--"}",
                style = MaterialTheme.typography.titleMedium,
            )
            Text("Viaje · ${formatDuration(trip.durationSec)} · ${formatSize(trip.size)}", style = MaterialTheme.typography.bodyMedium)
        }
        IconButton(onClick = onToggleExpand) {
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                if (expanded) "Ocultar trozos" else "Ver trozos",
            )
        }
    }
}

@Composable
private fun DayHeader(day: LocalDate?, items: List<VideoFile>, selecting: Boolean, allSelected: Boolean, onClick: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().clickable(enabled = selecting, onClick = onClick)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    day?.format(DAY_FMT)?.replaceFirstChar { it.titlecase(ES) } ?: "Sin fecha",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${items.size} videos · ${formatDuration(items.sumOf { it.durationSec })} · ${formatSize(items.sumOf { it.size })}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (selecting) Checkbox(checked = allSelected, onCheckedChange = { onClick() })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    f: VideoFile,
    thumbs: Thumbnails,
    selecting: Boolean,
    isSelected: Boolean,
    dl: DlStatus?,
    isDownloaded: Boolean,
    onClick: (VideoFile) -> Unit,
    onLongClick: (VideoFile) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .combinedClickable(onClick = { onClick(f) }, onLongClick = { onLongClick(f) })
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) Checkbox(checked = isSelected, onCheckedChange = { onClick(f) })
        Thumb(f, thumbs, Modifier.size(width = 128.dp, height = 72.dp).clip(RoundedCornerShape(6.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val from = f.start?.format(HOUR_FMT) ?: "--:--"
            val to = f.end?.takeIf { !f.durationIsEstimate }?.format(HOUR_FMT)
            Text(if (to != null) "$from – $to" else from, style = MaterialTheme.typography.titleMedium)
            Text(
                "${if (f.durationIsEstimate) "≈ " else ""}${formatDuration(f.durationSec)} · ${formatSize(f.size)}",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (f.readOnly) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, null, Modifier.size(14.dp))
                Text(" Protegido (ATTR ${f.attr})", style = MaterialTheme.typography.bodySmall)
            } else if (f.attr != 32) {
                Text("ATTR ${f.attr}", style = MaterialTheme.typography.bodySmall)
            }
            when (dl) {
                is DlStatus.Running -> {
                    Text("⬇ ${(dl.progress * 100).toInt()} %", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    LinearProgressIndicator(progress = { dl.progress }, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
                }
                is DlStatus.Retrying -> Text("⬇ reintentando…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                is DlStatus.Failed -> Text("⬇ falló: ${dl.message}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
                DlStatus.Queued -> Text("⬇ en cola", style = MaterialTheme.typography.bodySmall)
                null -> if (isDownloaded) Text("✔ En el teléfono", style = MaterialTheme.typography.bodySmall, color = Color(0xFF2E7D32))
            }
            if (!f.folder.equals("Movie", ignoreCase = true)) {
                Text("Carpeta: ${f.folder}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Thumb(f: VideoFile, thumbs: Thumbnails, modifier: Modifier) {
    var bmp by remember(f.name) { mutableStateOf(thumbs.cached(f)) }
    // Solo se pide cuando la fila es visible; si se sale de pantalla, se cancela.
    LaunchedEffect(f.name) { if (bmp == null) bmp = thumbs.load(f) }
    Box(modifier.background(Color(0xFF263238)), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Default.PlayArrow, null, tint = Color(0xFFB0BEC5))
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
    val text = buildString {
        when (val st = running?.value) {
            is DlStatus.Running -> append("Descargando $name · ${(st.progress * 100).toInt()} %" +
                if (st.bytesPerSec > 0) " · ${String.format(ES, "%.1f", st.bytesPerSec / 1e6)} MB/s" else "")
            is DlStatus.Retrying -> append("Reintentando $name (${st.attempt}): ${st.reason}")
            else -> append("Descargas")
        }
        if (queued > 0) append(" · $queued en cola")
        if (failed > 0) append(" · $failed con error")
    }
    MessageCard(text + "\nSe guardan en Galería › Movies/R1ProViewer. Puedes apagar la pantalla.", isError = false) {
        OutlinedButton(onClick = { Downloads.cancelAll(context) }) { Text("Cancelar descargas") }
    }
}
