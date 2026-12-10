package com.r1proviewer.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    SYSTEM("Automático (como el teléfono)"),
    DARK("Oscuro"),
    LIGHT("Claro"),
}

/** Preferencias propias de la app (no del intercomunicador). */
class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("ajustes_app", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(
        runCatching { ThemeMode.valueOf(prefs.getString("tema", null) ?: "") }.getOrDefault(ThemeMode.SYSTEM),
    )
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()

    private val _clipQuality = MutableStateFlow(
        runCatching { ClipQuality.valueOf(prefs.getString("calidad_clip", null) ?: "") }.getOrDefault(ClipQuality.P720),
    )
    /** Calidad que aparece elegida por defecto al crear un clip. */
    val clipQuality: StateFlow<ClipQuality> = _clipQuality.asStateFlow()

    private val _autoSyncTime = MutableStateFlow(prefs.getBoolean("hora_auto", true))
    /** Sincronizar la fecha y hora del intercomunicador con el teléfono al conectar (como RoadCam). */
    val autoSyncTime: StateFlow<Boolean> = _autoSyncTime.asStateFlow()

    fun setAutoSyncTime(on: Boolean) {
        _autoSyncTime.value = on
        prefs.edit().putBoolean("hora_auto", on).apply()
    }

    private val _onboardingDone = MutableStateFlow(prefs.getBoolean("guia_vista", false))
    val onboardingDone: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    fun setTheme(m: ThemeMode) {
        _theme.value = m
        prefs.edit().putString("tema", m.name).apply()
    }

    fun setClipQuality(q: ClipQuality) {
        _clipQuality.value = q
        prefs.edit().putString("calidad_clip", q.name).apply()
    }

    fun setOnboardingDone(done: Boolean) {
        _onboardingDone.value = done
        prefs.edit().putBoolean("guia_vista", done).apply()
    }
}
