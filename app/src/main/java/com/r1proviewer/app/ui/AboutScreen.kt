package com.r1proviewer.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.BuildConfig
import com.r1proviewer.app.UpdateState

const val COPYRIGHT = "© 2026 Samuel Aya. Todos los derechos reservados."

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(vm: AppViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Acerca de") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        ) {
            AppLogo(72.dp)
            Spacer(Modifier.height(12.dp))
            Text("R1 Pro Viewer", style = MaterialTheme.typography.headlineSmall)
            Text("Versión ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
            Spacer(Modifier.height(8.dp))
            Text(
                "Visor de videos para el intercomunicador FreedConn R1 Pro. " +
                    "Solo se comunica con el intercomunicador (192.168.1.254)" +
                    if (vm.updater.enabled) " y con GitHub para buscar actualizaciones." else ".",
            )
            Spacer(Modifier.height(8.dp))
            Text(COPYRIGHT, style = MaterialTheme.typography.bodySmall)
            // Enlace al perfil de GitHub del autor (el dueño del repo configurado en r1.updateRepo).
            val owner = vm.updater.repo.substringBefore('/', "")
            if (owner.isNotBlank()) {
                val uriHandler = LocalUriHandler.current
                Text(
                    "github.com/$owner",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.clickable { uriHandler.openUri("https://github.com/$owner") },
                )
            }
            Text(
                "No afiliada a FreedConn ni a los autores de RoadCam.",
                style = MaterialTheme.typography.bodySmall,
            )
            vm.currentReleaseNotes()?.let { (name, notes) ->
                Spacer(Modifier.height(24.dp))
                Text("Novedades de esta versión", style = MaterialTheme.typography.titleMedium)
                Text(name, style = MaterialTheme.typography.bodySmall)
                Text(notes, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(24.dp))
            Text("Actualizaciones", style = MaterialTheme.typography.titleMedium)
            if (!vm.updater.enabled) {
                Text("Las actualizaciones automáticas aún no están configuradas (falta el repositorio de GitHub).")
            } else {
                Text("Repositorio: github.com/${vm.updater.repo}", style = MaterialTheme.typography.bodySmall)
                UpdatePanel(vm, showUpToDate = true)
            }
        }
    }
}

/** Muestra el estado de la actualización y sus botones. Se usa en "Acerca de" y como aviso en la lista. */
@Composable
fun UpdatePanel(vm: AppViewModel, showUpToDate: Boolean) {
    val state by vm.update.collectAsStateWithLifecycle()
    when (val s = state) {
        UpdateState.Idle -> if (showUpToDate) Button(onClick = { vm.checkForUpdate() }) { Text("Buscar actualización") }
        UpdateState.Checking -> if (showUpToDate) Text("Buscando…")
        UpdateState.UpToDate -> if (showUpToDate) Column {
            Text("Tienes la última versión.")
            Button(onClick = { vm.checkForUpdate() }) { Text("Buscar de nuevo") }
        }
        is UpdateState.Available -> MessageCard(
            "Hay una versión nueva: ${s.info.name}" + if (s.info.notes.isNotBlank()) "\n\n${s.info.notes.take(500)}" else "",
            isError = false,
        ) { Button(onClick = { vm.downloadUpdate(s.info) }) { Text("Descargar e instalar") } }
        is UpdateState.Downloading -> Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text("Descargando ${s.info.name}… ${(s.progress * 100).toInt()} %")
            LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
        }
        is UpdateState.Ready -> MessageCard(
            "Descargada ${s.info.name}. Si Android pidió permiso para instalar apps, actívalo y pulsa Instalar.",
            isError = false,
        ) { Button(onClick = { vm.installUpdate(s.apk) }) { Text("Instalar") } }
        is UpdateState.Failed -> if (showUpToDate) MessageCard(s.message, isError = true) {
            Button(onClick = { vm.checkForUpdate() }) { Text("Reintentar") }
        }
    }
}
