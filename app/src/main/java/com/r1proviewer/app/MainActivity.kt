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
import com.r1proviewer.app.ui.R1Theme
import com.r1proviewer.app.ui.StatsScreen
import com.r1proviewer.app.ui.FavoritesScreen
import com.r1proviewer.app.ui.PhotoScreen
import com.r1proviewer.app.ui.AppSettingsScreen
import com.r1proviewer.app.ui.OnboardingScreen
import com.r1proviewer.app.ui.findLocalVideo
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.r1proviewer.app.ui.AppIcon
import com.r1proviewer.app.ui.LiveScreen
import com.r1proviewer.app.ui.LocalMedia
import com.r1proviewer.app.ui.LocalPlayerScreen
import com.r1proviewer.app.ui.PhoneScreen
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.runtime.Composable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith

private sealed interface Screen {
    data object Videos : Screen
    /** [files] en orden cronológico para poder ir al trozo anterior/siguiente. */
    data class Play(
        val files: List<VideoFile>,
        val start: Int,
        val startMs: Long = 0L,
        /** Abrir con el editor de clip ya armado (±1 min), desde un favorito. */
        val clipAround: Boolean = false,
        /** Pantalla a la que vuelve. */
        val back: Screen = Videos,
    ) : Screen
    data object Diag : Screen
    data object About : Screen
    data object Settings : Screen
    data object Phone : Screen
    data class LocalPlay(val media: LocalMedia, val startMs: Long = 0L, val back: Screen = Phone) : Screen
    data object Favorites : Screen
    data class Photo(val photo: VideoFile) : Screen
    data object Live : Screen
    data object Stats : Screen
    data object AppSettings : Screen
    data object Guide : Screen
}

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by vm.prefs.theme.collectAsState()
            R1Theme(themeMode) {
                // La primera vez se muestra la guía de bienvenida.
                var screen by remember {
                    mutableStateOf<Screen>(if (vm.prefs.onboardingDone.value) Screen.Videos else Screen.Guide)
                }
                val scope = rememberCoroutineScope()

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

                // Barra inferior: lo que está en el intercomunicador | lo que ya está en el teléfono.
                val bottomBar: @Composable () -> Unit = {
                    NavigationBar {
                        NavigationBarItem(
                            selected = screen == Screen.Videos,
                            onClick = { screen = Screen.Videos },
                            icon = { AppIcon(R.drawable.ic_video_library, null) },
                            label = { Text("Intercomunicador") },
                        )
                        NavigationBarItem(
                            selected = screen == Screen.Favorites,
                            onClick = { screen = Screen.Favorites },
                            icon = { AppIcon(R.drawable.ic_star, null) },
                            label = { Text("Favoritos") },
                        )
                        NavigationBarItem(
                            selected = screen == Screen.Phone,
                            onClick = { screen = Screen.Phone },
                            icon = { AppIcon(R.drawable.ic_phone_android, null) },
                            label = { Text("En el teléfono") },
                        )
                    }
                }

                // Transición suave entre pantallas.
                AnimatedContent(
                    targetState = screen,
                    contentKey = { it::class },
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                    label = "pantallas",
                ) { s ->
                    when (s) {
                        Screen.Phone -> PhoneScreen(onPlay = { screen = Screen.LocalPlay(it) }, bottomBar = bottomBar)
                        is Screen.LocalPlay -> LocalPlayerScreen(s.media, s.startMs) { screen = s.back }
                        Screen.Favorites -> FavoritesScreen(
                            vm,
                            onPlay = { fav, file, clip ->
                                val all = (vm.list.value.files ?: listOf(file)).sortedBy { it.sortTime }
                                screen = Screen.Play(
                                    all, all.indexOfFirst { it.fpath == file.fpath }.coerceAtLeast(0),
                                    startMs = fav.posMs, clipAround = clip, back = Screen.Favorites,
                                )
                            },
                            onPlayLocal = { fav ->
                                scope.launch {
                                    val local = findLocalVideo(this@MainActivity, fav.fileName)
                                    if (local != null) screen = Screen.LocalPlay(local, fav.posMs, back = Screen.Favorites)
                                    else vm.toast("No se encontró la copia en la galería del teléfono")
                                }
                            },
                            onPlayLocalMedia = { media, ms -> screen = Screen.LocalPlay(media, ms, back = Screen.Favorites) },
                            startDownload = startDownload,
                            bottomBar = bottomBar,
                        )
                        Screen.Live -> LiveScreen(vm) { screen = Screen.Videos }
                        Screen.Stats -> StatsScreen(vm) { screen = Screen.Videos }
                        is Screen.Photo -> PhotoScreen(s.photo, vm) { screen = Screen.Videos }
                        Screen.AppSettings -> AppSettingsScreen(vm, onShowGuide = { screen = Screen.Guide }) { screen = Screen.Videos }
                        Screen.Guide -> OnboardingScreen {
                            vm.prefs.setOnboardingDone(true)
                            screen = Screen.Videos
                        }
                        Screen.Videos -> ListScreen(
                            vm,
                            onOpen = { f ->
                                val all = (vm.list.value.files ?: listOf(f)).sortedBy { it.sortTime }
                                screen = Screen.Play(all, all.indexOfFirst { it.fpath == f.fpath }.coerceAtLeast(0))
                            },
                            onDiagnostics = { screen = Screen.Diag },
                            onAbout = { screen = Screen.About },
                            onSettings = { screen = Screen.Settings },
                            onLive = { screen = Screen.Live },
                            onStats = { screen = Screen.Stats },
                            onAppSettings = { screen = Screen.AppSettings },
                            onOpenPhoto = { screen = Screen.Photo(it) },
                            // Sin conexión: un video ya descargado se abre desde la galería del teléfono.
                            onOpenLocal = { f ->
                                scope.launch {
                                    val local = findLocalVideo(this@MainActivity, f.name)
                                    if (local != null) screen = Screen.LocalPlay(local, back = Screen.Videos)
                                    else vm.toast("No se encontró ${f.name} en la galería del teléfono")
                                }
                            },
                            startDownload = startDownload,
                            bottomBar = bottomBar,
                        )
                        is Screen.Play -> PlayerScreen(s.files, s.start, vm, startDownload, s.startMs, s.clipAround) { screen = s.back }
                        Screen.Diag -> DiagnosticsScreen(vm) { screen = Screen.Videos }
                        Screen.About -> AboutScreen(vm) { screen = Screen.Videos }
                        Screen.Settings -> SettingsScreen(vm) { screen = Screen.Videos }
                    }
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
