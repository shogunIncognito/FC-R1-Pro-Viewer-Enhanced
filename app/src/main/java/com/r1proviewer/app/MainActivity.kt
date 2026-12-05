package com.r1proviewer.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.ui.AboutScreen
import com.r1proviewer.app.ui.DiagnosticsScreen
import com.r1proviewer.app.ui.ListScreen
import com.r1proviewer.app.ui.PlayerScreen
import com.r1proviewer.app.ui.SettingsScreen

private sealed interface Screen {
    data object Videos : Screen
    /** [files] en orden cronológico para poder ir al trozo anterior/siguiente. */
    data class Play(val files: List<VideoFile>, val start: Int) : Screen
    data object Diag : Screen
    data object About : Screen
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                var screen by remember { mutableStateOf<Screen>(Screen.Videos) }

                // Descargar: la 1ª vez pide permiso de notificaciones (para ver el progreso);
                // si se niega, descarga igual.
                var pendingDownload by remember { mutableStateOf<List<VideoFile>>(emptyList()) }
                val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    vm.download(pendingDownload)
                    pendingDownload = emptyList()
                }
                val startDownload: (List<VideoFile>) -> Unit = { files ->
                    if (files.isNotEmpty()) {
                        val needAsk = Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        if (needAsk) {
                            pendingDownload = files
                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            vm.download(files)
                        }
                    }
                }

                // "Novedades" tras una actualización (una sola vez).
                val whatsNew by vm.whatsNew.collectAsState()
                whatsNew?.let { (name, notes) ->
                    AlertDialog(
                        onDismissRequest = vm::dismissWhatsNew,
                        title = { Text("Novedades · $name") },
                        text = { Text(notes, modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) },
                        confirmButton = { TextButton(onClick = vm::dismissWhatsNew) { Text("¡Listo!") } },
                    )
                }

                when (val s = screen) {
                    Screen.Videos -> ListScreen(
                        vm,
                        onOpen = { f ->
                            val all = (vm.list.value.files ?: listOf(f)).sortedBy { it.sortTime }
                            screen = Screen.Play(all, all.indexOfFirst { it.fpath == f.fpath }.coerceAtLeast(0))
                        },
                        onDiagnostics = { screen = Screen.Diag },
                        onAbout = { screen = Screen.About },
                        onSettings = { screen = Screen.Settings },
                        startDownload = startDownload,
                    )
                    is Screen.Play -> PlayerScreen(s.files, s.start, vm, startDownload) { screen = Screen.Videos }
                    Screen.Diag -> DiagnosticsScreen(vm) { screen = Screen.Videos }
                    Screen.About -> AboutScreen(vm) { screen = Screen.Videos }
                    Screen.Settings -> SettingsScreen(vm) { screen = Screen.Videos }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.setForeground(true)
    }

    override fun onStop() {
        vm.setForeground(false)
        super.onStop()
    }
}
