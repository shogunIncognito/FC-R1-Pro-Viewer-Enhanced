package com.r1proviewer.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.ClipQuality
import com.r1proviewer.app.R
import com.r1proviewer.app.ThemeMode
import kotlinx.coroutines.launch

/** Ajustes de la app (no del intercomunicador): apariencia, clips, almacenamiento, guía. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSettingsScreen(vm: AppViewModel, onShowGuide: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val theme by vm.prefs.theme.collectAsStateWithLifecycle()
    val quality by vm.prefs.clipQuality.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var sizes by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { sizes = vm.cacheSizes() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustes de la app") },
                navigationIcon = { IconButton(onClick = onBack) { AppIcon(R.drawable.ic_close, "Volver") } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionCard("Apariencia", R.drawable.ic_tune) {
                ThemeMode.entries.forEach { m ->
                    RadioRow(m.label, selected = theme == m) { vm.prefs.setTheme(m) }
                }
            }
            SectionCard("Intercomunicador", R.drawable.ic_calendar_month) {
                val autoTime by vm.prefs.autoSyncTime.collectAsStateWithLifecycle()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Sincronizar fecha y hora al conectar", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Pone en el intercomunicador la hora del teléfono cada vez que te conectas (la que se imprime en los videos).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    androidx.compose.material3.Switch(checked = autoTime, onCheckedChange = vm.prefs::setAutoSyncTime)
                }
            }
            SectionCard("Clips", R.drawable.ic_content_cut) {
                Text(
                    "Calidad elegida por defecto al crear un clip (se puede cambiar cada vez).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                ClipQuality.entries.forEach { q ->
                    RadioRow("${q.label} · ${q.help}", selected = quality == q) { vm.prefs.setClipQuality(q) }
                }
            }
            SectionCard("Almacenamiento", R.drawable.ic_sd_storage) {
                val (thumbs, share) = sizes ?: (0L to 0L)
                StorageRow("Miniaturas guardadas", "Se vuelven a generar cuando hacen falta.", thumbs) {
                    scope.launch { vm.clearThumbCache(); reload++ }
                }
                StorageRow("Clips y fotos temporales", "Los que guardaste en la galería no se borran.", share) {
                    scope.launch { vm.clearShareCache(); reload++ }
                }
            }
            SectionCard("Ayuda", R.drawable.ic_info) {
                OutlinedButton(onClick = onShowGuide, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text("Ver la guía de bienvenida")
                }
            }
        }
    }
}

@Composable
private fun RadioRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StorageRow(title: String, help: String, bytes: Long, onClear: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("$title · ${formatSize(bytes)}", style = MaterialTheme.typography.bodyLarge)
            Text(help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = onClear, enabled = bytes > 0) { Text("Borrar") }
    }
}
