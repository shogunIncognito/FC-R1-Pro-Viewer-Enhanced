package com.r1proviewer.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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

fun formatSize(bytes: Long): String =
    if (bytes >= 1_000_000_000) String.format(ES, "%.1f GB", bytes / 1e9)
    else String.format(ES, "%d MB", bytes / 1_000_000)

fun formatDuration(sec: Long): String = when {
    sec < 60 -> "$sec s"
    sec < 3600 -> if (sec % 60 == 0L) "${sec / 60} min" else "${sec / 60} min ${sec % 60} s"
    else -> "${sec / 3600} h ${(sec % 3600) / 60} min"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(vm: AppViewModel, onOpen: (VideoFile) -> Unit, onDiagnostics: () -> Unit, onAbout: () -> Unit) {
    val conn by vm.conn.state.collectAsStateWithLifecycle()
    val ui by vm.list.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("R1 Pro Viewer") },
                actions = {
                    IconButton(onClick = vm::refresh) { Icon(Icons.Default.Refresh, "Refrescar lista") }
                    IconButton(onClick = onDiagnostics) { Icon(Icons.Default.Build, "Diagnóstico") }
                    IconButton(onClick = onAbout) { Icon(Icons.Default.Info, "Acerca de") }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            UpdatePanel(vm, showUpToDate = false)
            ConnectionBanner(conn, onReconnect = vm::reconnect)
            if (ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            ui.error?.let { msg ->
                MessageCard(msg, isError = true) {
                    Button(onClick = vm::refresh) { Text("Reintentar") }
                }
            }
            val files = ui.files
            when {
                files == null -> CenterText(if (ui.loading) "Cargando lista de videos…" else "Esperando conexión con el intercomunicador…")
                files.isEmpty() -> CenterText("No hay videos en la memoria del intercomunicador.")
                else -> FileList(files, vm.thumbs, onOpen)
            }
        }
    }
}

@Composable
private fun CenterText(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ConnectionBanner(state: ConnState, onReconnect: () -> Unit) {
    val context = LocalContext.current
    val openWifi = { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
    when (state) {
        ConnState.Ready -> Text(
            "● Conectado al intercomunicador",
            color = Color(0xFF2E7D32),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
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
private fun FileList(files: List<VideoFile>, thumbs: Thumbnails, onOpen: (VideoFile) -> Unit) {
    val groups = remember(files) { files.groupBy { it.day } }
    LazyColumn(Modifier.fillMaxSize()) {
        groups.forEach { (day, items) ->
            stickyHeader(key = "h-$day") { DayHeader(day, items) }
            items(items, key = { it.fpath }) { f ->
                FileRow(f, thumbs, onOpen)
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun DayHeader(day: LocalDate?, items: List<VideoFile>) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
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
    }
}

@Composable
private fun FileRow(f: VideoFile, thumbs: Thumbnails, onOpen: (VideoFile) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(f) }.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
