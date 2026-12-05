package com.r1proviewer.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.r1proviewer.app.AppViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val text by vm.diag.collectAsStateWithLifecycle()
    val running by vm.diagRunning.collectAsStateWithLifecycle()
    val heartbeat by vm.heartbeat.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Diagnóstico") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)) {
            Text(
                "Prueba solo comandos de LECTURA (no graba, no borra, no cambia ajustes) " +
                    "y descarga como máximo 4 MB de un video. Al terminar, pulsa Copiar o Compartir y pásame el texto.",
            )
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = vm::runDiagnostics, enabled = !running) { Text("Ejecutar") }
                OutlinedButton(onClick = {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm.setPrimaryClip(ClipData.newPlainText("Diagnóstico R1 Pro Viewer", text))
                    Toast.makeText(context, "Copiado", Toast.LENGTH_SHORT).show()
                }, enabled = text.isNotEmpty()) { Text("Copiar") }
                OutlinedButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(Intent.createChooser(send, "Compartir diagnóstico"))
                }, enabled = text.isNotEmpty()) { Text("Compartir") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    com.r1proviewer.app.AppLog.file()?.takeIf { it.exists() }?.let {
                        com.r1proviewer.app.shareFile(context, it, "text/plain")
                    } ?: Toast.makeText(context, "El registro está vacío", Toast.LENGTH_SHORT).show()
                }) { Text("Compartir registro") }
                TextButton(onClick = {
                    com.r1proviewer.app.AppLog.clear()
                    Toast.makeText(context, "Registro borrado", Toast.LENGTH_SHORT).show()
                }) { Text("Borrar registro") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = heartbeat, onCheckedChange = vm::setHeartbeat)
                Text("  Heartbeat cada 5 s (experimental)")
            }
            if (running) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
            SelectionContainer(
                Modifier.weight(1f).fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState()),
            ) {
                Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
    }
}
