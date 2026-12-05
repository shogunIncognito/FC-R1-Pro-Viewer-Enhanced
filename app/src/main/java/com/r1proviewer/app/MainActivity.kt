package com.r1proviewer.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.ui.AboutScreen
import com.r1proviewer.app.ui.DiagnosticsScreen
import com.r1proviewer.app.ui.ListScreen
import com.r1proviewer.app.ui.PlayerScreen

private sealed interface Screen {
    data object Videos : Screen
    data class Play(val file: VideoFile) : Screen
    data object Diag : Screen
    data object About : Screen
}

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                var screen by remember { mutableStateOf<Screen>(Screen.Videos) }
                when (val s = screen) {
                    Screen.Videos -> ListScreen(
                        vm,
                        onOpen = { screen = Screen.Play(it) },
                        onDiagnostics = { screen = Screen.Diag },
                        onAbout = { screen = Screen.About },
                    )
                    is Screen.Play -> PlayerScreen(s.file, vm) { screen = Screen.Videos }
                    Screen.Diag -> DiagnosticsScreen(vm) { screen = Screen.Videos }
                    Screen.About -> AboutScreen(vm) { screen = Screen.Videos }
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
