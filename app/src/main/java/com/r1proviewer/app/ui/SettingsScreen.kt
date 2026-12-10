package com.r1proviewer.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.r1proviewer.app.AppViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.launch
import com.r1proviewer.app.net.KNOWN_SETTINGS
import com.r1proviewer.app.net.batteryLabel
import com.r1proviewer.app.net.optionLabel
import com.r1proviewer.app.net.MenuOption
import com.r1proviewer.app.net.isEditableCmd
import com.r1proviewer.app.net.prettyOption

/** Ajuste listo para mostrar: opciones del firmware (3031) o, si no hay, las conocidas. */
private data class SettingRow(
    val cmd: Int,
    val title: String,
    val help: String,
    val options: List<MenuOption>?,
    val fromFirmware: Boolean,
    val editable: Boolean = true,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val ui by vm.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<SettingRow?>(null) }
    var danger by remember { mutableStateOf<Pair<Int, String>?>(null) }
    var dangerStep2 by remember { mutableStateOf<Pair<Int, String>?>(null) }
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { vm.loadSettings() }

    val chunkMin = remember(ui.values) { vm.inferredChunkMinutes() }
    val rows = remember(ui.menu, ui.values, ui.resolutions, chunkMin) {
        val byCmd = ui.menu.associateBy { it.cmd }
        val known = KNOWN_SETTINGS.filter { it.cmd in ui.values || it.cmd in byCmd }.map { d ->
            val m = byCmd[d.cmd]
            val fw = m?.options?.takeIf { it.isNotEmpty() }
                ?: ui.resolutions.takeIf { d.cmd == 2002 && it.isNotEmpty() }
            var help = d.help
            if (fw == null && d.guess) help += " (Nombres deducidos, no confirmados por el equipo.)"
            if (d.cmd == 2003 && chunkMin != null) help += "\nSegún tus videos, hoy graba trozos de $chunkMin min."
            val editable = fw != null || d.editableWithoutMenu
            if (!editable) help += "\nPor seguridad no se puede cambiar hasta que el equipo informe sus opciones."
            SettingRow(d.cmd, d.title, help, fw ?: d.fallback, fw != null, editable)
        }
        // Otros ajustes que el firmware describe y que no conocemos (solo si son seguros).
        val extra = ui.menu.filter { m ->
            m.cmd !in KNOWN_SETTINGS.map { it.cmd } && isEditableCmd(m.cmd) && m.options.isNotEmpty() && m.cmd in ui.values
        }.map { m -> SettingRow(m.cmd, prettyOption(m.name), "Ajuste ${m.cmd} del firmware.", m.options, true) }
        known + extra
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustes del intercomunicador") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                actions = { IconButton(onClick = vm::loadSettings) { Icon(Icons.Default.Refresh, "Recargar") } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            if (ui.loading || ui.busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            ui.busy?.let { Text(it, Modifier.padding(horizontal = 16.dp)) }
            ui.error?.let { MessageCard(it, isError = true) { Button(onClick = vm::loadSettings) { Text("Reintentar") } } }

            Section("Equipo")
            Info("Firmware", ui.firmware ?: "—")
            Info("Memoria libre", ui.freeBytes?.let { formatSize(it) } ?: "—")
            Info("Batería", batteryLabel(ui.battery))
            Info("Tarjeta / memoria", when (ui.card) { "1" -> "Lista"; null -> "—"; else -> "Estado ${ui.card}" })

            Section("Grabación")
            rows.forEach { r ->
                val current = ui.values[r.cmd]
                val label = current?.let { v ->
                    r.options?.firstOrNull { it.index == v }?.let { optionLabel(r.cmd, it) }
                        ?: if (r.cmd == 2003 && chunkMin != null) "$chunkMin min (según tus videos)" else "Valor $v"
                } ?: "—"
                Column(
                    Modifier.fillMaxWidth()
                        .clickable(enabled = current != null && ui.busy == null && r.editable) { editing = r }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(r.title, style = MaterialTheme.typography.titleMedium)
                    Text(label, color = MaterialTheme.colorScheme.primary)
                    Text(r.help, style = MaterialTheme.typography.bodySmall)
                    if (r.cmd == 2012 && current == 0) Text(
                        "Está APAGADO: al desconectar la app el intercomunicador NO volverá a grabar solo. " +
                            "Revisa que esté grabando antes de salir.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                HorizontalDivider()
            }

            WifiSection(vm, ui)

            Section("Fecha y hora")
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("Pone en el intercomunicador la fecha y hora del teléfono (las que se imprimen en el video).", style = MaterialTheme.typography.bodySmall)
                Button(onClick = vm::syncDateTime, enabled = ui.busy == null, modifier = Modifier.padding(vertical = 8.dp)) {
                    Text("Sincronizar con el teléfono")
                }
            }

            Section("Zona peligrosa")
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                OutlinedButton(onClick = { danger = 3010 to "Formatear memoria" }, enabled = ui.busy == null) {
                    Text("Formatear memoria (borra TODOS los videos)")
                }
                OutlinedButton(onClick = { danger = 3011 to "Restablecer ajustes de fábrica" }, enabled = ui.busy == null) {
                    Text("Restablecer ajustes de fábrica")
                }
                Text(
                    "Por seguridad, la app nunca cambia el nombre/clave del Wi-Fi ni actualiza firmware.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
    }

    editing?.let { r ->
        val current = ui.values[r.cmd]
        // Sin opciones conocidas: se muestran índices 0..max(actual+3, 5) para probar con cuidado.
        val options = r.options ?: (0..maxOf((current ?: 0) + 3, 5)).map { MenuOption(it, "Valor $it") }
        var choice by remember(r) { mutableStateOf(current) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(r.title) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    if (!r.fromFirmware && r.options == null) {
                        Text(
                            "El equipo no informó qué significa cada valor. El actual es ${current ?: "?"}. " +
                                "Si cambias, revisa el resultado (p. ej. la duración del siguiente trozo).",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    options.forEach { o ->
                        Row(
                            Modifier.fillMaxWidth().selectable(selected = choice == o.index, onClick = { choice = o.index })
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = choice == o.index, onClick = { choice = o.index })
                            Text(optionLabel(r.cmd, o) + if (o.index == current) "  (actual)" else "")
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = choice != null && choice != current,
                    onClick = {
                        val c = choice!!
                        editing = null
                        vm.applySetting(r.cmd, c, "${r.title}: ${optionLabel(r.cmd, options.first { it.index == c })}")
                    },
                ) { Text("Aplicar") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancelar") } },
        )
    }

    // Doble confirmación para acciones peligrosas.
    danger?.let { (cmd, label) ->
        AlertDialog(
            onDismissRequest = { danger = null },
            title = { Text("$label?") },
            text = {
                Text(
                    if (cmd == 3010) "Se borrarán TODOS los videos de la memoria del intercomunicador, incluidos los protegidos."
                    else "Todos los ajustes del intercomunicador volverán a los de fábrica.",
                )
            },
            confirmButton = {
                Button(onClick = { danger = null; dangerStep2 = cmd to label }) { Text("Continuar") }
            },
            dismissButton = { TextButton(onClick = { danger = null }) { Text("Cancelar") } },
        )
    }
    dangerStep2?.let { (cmd, label) ->
        AlertDialog(
            onDismissRequest = { dangerStep2 = null },
            title = { Text("¿Seguro? No se puede deshacer") },
            text = { Text("Confirma por segunda vez: $label.") },
            confirmButton = {
                Button(
                    onClick = { dangerStep2 = null; vm.dangerous(cmd, label) },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Sí, $label") }
            },
            dismissButton = { TextButton(onClick = { dangerStep2 = null }) { Text("Cancelar") } },
        )
    }
}

/** Red Wi-Fi del intercomunicador: ver y cambiar nombre y clave. */
@Composable
private fun WifiSection(vm: AppViewModel, ui: com.r1proviewer.app.SettingsUi) {
    var showPass by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<String?, String?>?>(null) }

    Section("Red Wi-Fi del intercomunicador")
    Info("Nombre de la red", ui.wifiSsid ?: "—")
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Clave", Modifier.weight(1f))
        Text(ui.wifiPass?.let { if (showPass) it else "•".repeat(it.length) } ?: "—", fontWeight = FontWeight.Medium)
        TextButton(onClick = { showPass = !showPass }, enabled = ui.wifiPass != null) { Text(if (showPass) "Ocultar" else "Mostrar") }
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        OutlinedButton(onClick = {
            val blocker = vm.wifiChangeBlocker()
            if (blocker != null) vm.toast(blocker) else editing = true
        }, enabled = ui.wifiSsid != null && ui.busy == null) { Text("Cambiar nombre o clave") }
        Text(
            "Si olvidas la clave: con el intercomunicador en reposo, mantén la tecla Wi-Fi 8 segundos; " +
                "vuelve a la red de fábrica.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )
    }

    if (editing) {
        var ssid by remember { mutableStateOf(ui.wifiSsid.orEmpty()) }
        var pass by remember { mutableStateOf(ui.wifiPass.orEmpty()) }
        val ssidErr = com.r1proviewer.app.net.ssidProblem(ssid)
        val passErr = com.r1proviewer.app.net.passwordProblem(pass)
        val changed = ssid != ui.wifiSsid || pass != ui.wifiPass
        AlertDialog(
            onDismissRequest = { editing = false },
            icon = { AppIcon(com.r1proviewer.app.R.drawable.ic_wifi, null) },
            title = { Text("Red Wi-Fi del intercomunicador") },
            text = {
                Column {
                    OutlinedTextField(
                        ssid, { ssid = it.trim() }, label = { Text("Nombre de la red") }, singleLine = true,
                        isError = ssidErr != null, supportingText = { ssidErr?.let { Text(it) } },
                    )
                    OutlinedTextField(
                        pass, { pass = it.trim() }, label = { Text("Clave") }, singleLine = true,
                        isError = passErr != null, supportingText = { Text(passErr ?: "8 a 63 caracteres") },
                    )
                }
            },
            confirmButton = {
                Button(enabled = ssidErr == null && passErr == null && changed, onClick = {
                    editing = false
                    confirm = (ssid.takeIf { it != ui.wifiSsid }) to (pass.takeIf { it != ui.wifiPass })
                }) { Text("Revisar") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancelar") } },
        )
    }

    confirm?.let { (newSsid, newPass) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("¿Aplicar la nueva red?") },
            text = {
                Column {
                    Text("El intercomunicador reiniciará su Wi-Fi y el teléfono se desconectará. Después conéctate a la red nueva con esta clave. Anótala:")
                    Text("Red", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
                    Text(newSsid ?: ui.wifiSsid.orEmpty(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Clave", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                    Text(newPass ?: ui.wifiPass.orEmpty(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = {
                Button(onClick = { confirm = null; vm.changeWifi(newSsid, newPass) }) { Text("Aplicar") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Section(title: String) {
    val danger = title == "Zona peligrosa"
    val icon = when (title) {
        "Conexión de la app" -> com.r1proviewer.app.R.drawable.ic_wifi
        "Equipo" -> com.r1proviewer.app.R.drawable.ic_sd_storage
        "Grabación" -> com.r1proviewer.app.R.drawable.ic_videocam
        "Fecha y hora" -> com.r1proviewer.app.R.drawable.ic_calendar_month
        "Red Wi-Fi del intercomunicador" -> com.r1proviewer.app.R.drawable.ic_wifi
        else -> com.r1proviewer.app.R.drawable.ic_error_outline
    }
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(icon, null, Modifier.padding(end = 10.dp), tint = color)
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.Medium)
    }
}
