package com.r1proviewer.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Acento ámbar (el mismo de las manijas del editor de clips). */
val Amber = Color(0xFFFFB300)
val OkGreen = Color(0xFF4CAF50)

private val Dark = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF241A00),
    primaryContainer = Color(0xFF3F2E00),
    onPrimaryContainer = Color(0xFFFFDF9E),
    secondary = Color(0xFF80CBC4),
    onSecondary = Color(0xFF00201D),
    secondaryContainer = Color(0xFF1F3533),
    onSecondaryContainer = Color(0xFFB2DFDB),
    background = Color(0xFF0E1116),
    onBackground = Color(0xFFE6E8EB),
    surface = Color(0xFF0E1116),
    onSurface = Color(0xFFE6E8EB),
    surfaceVariant = Color(0xFF1E252E),
    onSurfaceVariant = Color(0xFFAEB6C0),
    surfaceContainerLowest = Color(0xFF0A0D11),
    surfaceContainerLow = Color(0xFF141920),
    surfaceContainer = Color(0xFF181E26),
    surfaceContainerHigh = Color(0xFF1F262F),
    surfaceContainerHighest = Color(0xFF262E38),
    outline = Color(0xFF3A434E),
    outlineVariant = Color(0xFF2A313A),
    error = Color(0xFFFF6B6B),
    errorContainer = Color(0xFF4A1C1C),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val Light = lightColorScheme(
    primary = Color(0xFF8A5A00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDFA3),
    onPrimaryContainer = Color(0xFF2B1C00),
    secondary = Color(0xFF00695C),
    secondaryContainer = Color(0xFFCDEAE6),
    onSecondaryContainer = Color(0xFF00201D),
    background = Color(0xFFF6F7F9),
    surface = Color(0xFFF6F7F9),
    surfaceVariant = Color(0xFFE6E9EE),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFF0F2F5),
    surfaceContainerHigh = Color(0xFFE9ECF0),
    surfaceContainerHighest = Color(0xFFE2E6EB),
    errorContainer = Color(0xFFFFDAD6),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
)

@Composable
fun R1Theme(mode: com.r1proviewer.app.ThemeMode = com.r1proviewer.app.ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        com.r1proviewer.app.ThemeMode.SYSTEM -> isSystemInDarkTheme()
        com.r1proviewer.app.ThemeMode.DARK -> true
        com.r1proviewer.app.ThemeMode.LIGHT -> false
    }
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        shapes = AppShapes,
        content = content,
    )
}
