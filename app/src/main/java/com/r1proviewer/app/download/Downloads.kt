package com.r1proviewer.app.download

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.r1proviewer.app.net.VideoFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

sealed interface DlStatus {
    data object Queued : DlStatus
    data class Running(val done: Long, val total: Long, val bytesPerSec: Double) : DlStatus {
        val progress: Float get() = if (total > 0) done.toFloat() / total else 0f
    }
    data class Retrying(val done: Long, val total: Long, val attempt: Int, val reason: String) : DlStatus
    data class Failed(val message: String) : DlStatus
}

/** Estado compartido de las descargas (lo actualiza DownloadService, lo lee la interfaz). */
object Downloads {
    private const val PREFS = "downloads"
    private const val KEY_DONE = "done"

    private val _status = MutableStateFlow<Map<String, DlStatus>>(emptyMap())
    /** Clave = fpath del video. Solo contiene los que están en cola, descargando o con error. */
    val status: StateFlow<Map<String, DlStatus>> = _status.asStateFlow()

    private val _downloaded = MutableStateFlow<Set<String>>(emptySet())
    /** Nombres de archivo ya descargados por completo al teléfono. */
    val downloaded: StateFlow<Set<String>> = _downloaded.asStateFlow()

    private val _wish = MutableStateFlow<Set<String>>(emptySet())
    /** fpath marcados SIN conexión para descargarse solos al reconectar. */
    val wish: StateFlow<Set<String>> = _wish.asStateFlow()

    fun addWish(context: Context, fpaths: Collection<String>) {
        _wish.update { it + fpaths }
        prefs(context).edit().putStringSet("wish", _wish.value).apply()
    }

    fun removeWish(context: Context, fpath: String) {
        _wish.update { it - fpath }
        prefs(context).edit().putStringSet("wish", _wish.value).apply()
    }

    /** Devuelve los marcados y los quita de la lista. */
    fun takeWish(context: Context): Set<String> {
        val w = _wish.value
        _wish.value = emptySet()
        prefs(context).edit().remove("wish").apply()
        return w
    }

    private val queue = ArrayDeque<VideoFile>()
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        _downloaded.value = prefs(context).getStringSet(KEY_DONE, emptySet()).orEmpty().toSet()
        _wish.value = prefs(context).getStringSet("wish", emptySet()).orEmpty().toSet()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enqueue(context: Context, files: List<VideoFile>) {
        init(context)
        var added = 0
        synchronized(queue) {
            for (f in files) {
                val st = _status.value[f.fpath]
                if (st != null && st !is DlStatus.Failed) continue
                queue.addLast(f)
                _status.update { it + (f.fpath to DlStatus.Queued) }
                added++
            }
        }
        if (added > 0) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }
    }

    internal fun next(): VideoFile? = synchronized(queue) { queue.removeFirstOrNull() }
    internal fun pendingCount(): Int = synchronized(queue) { queue.size }

    internal fun update(f: VideoFile, st: DlStatus) = _status.update { it + (f.fpath to st) }

    internal fun finished(context: Context, f: VideoFile) {
        _status.update { it - f.fpath }
        _downloaded.update { it + f.name }
        prefs(context).edit().putStringSet(KEY_DONE, _downloaded.value).apply()
    }

    /** Marca un archivo como guardado en el teléfono (p. ej. una foto). */
    fun markSaved(context: Context, name: String) {
        _downloaded.update { it + name }
        prefs(context).edit().putStringSet(KEY_DONE, _downloaded.value).apply()
    }

    fun cancelAll(context: Context) {
        synchronized(queue) {
            queue.clear()
            _status.value = emptyMap()
        }
        context.startService(Intent(context, DownloadService::class.java).setAction(DownloadService.ACTION_CANCEL))
    }

    fun dismissFailed(f: VideoFile) = _status.update { it - f.fpath }

    // Avance por tramos de una descarga en paralelo (para reanudar): "inicio:fin:hecho;…"
    internal fun parts(context: Context, f: VideoFile): String? = prefs(context).getString("parts_" + f.name, null)
    internal fun setParts(context: Context, f: VideoFile, v: String?) =
        prefs(context).edit().apply { if (v == null) remove("parts_" + f.name) else putString("parts_" + f.name, v) }.apply()

    /** Espera a que no haya descargas activas (para no competir por el Wi-Fi). */
    suspend fun awaitIdle() {
        _status.first { m -> m.values.none { it is DlStatus.Running || it is DlStatus.Retrying } }
    }

    // Archivos a medio bajar (para reanudar): nombre → content:// de MediaStore
    internal fun pendingUri(context: Context, f: VideoFile): String? = prefs(context).getString("pending_" + f.name, null)
    internal fun setPendingUri(context: Context, f: VideoFile, uri: String?) =
        prefs(context).edit().apply { if (uri == null) remove("pending_" + f.name) else putString("pending_" + f.name, uri) }.apply()
}
