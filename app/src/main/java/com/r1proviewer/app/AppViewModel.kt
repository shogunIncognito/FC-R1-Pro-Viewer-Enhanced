package com.r1proviewer.app

import android.app.Application
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.r1proviewer.app.download.Downloads
import com.r1proviewer.app.net.ConnState
import com.r1proviewer.app.net.MenuItem
import com.r1proviewer.app.net.DeviceConnection
import com.r1proviewer.app.net.DeviceWifi
import com.r1proviewer.app.net.NovatekApi
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.friendlyError
import com.r1proviewer.app.ui.formatSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

data class ListUi(
    val files: List<VideoFile>? = null,
    val loading: Boolean = false,
    val error: String? = null,
    /** Texto de operación en curso (p. ej. "Borrando 2 de 5…"). */
    val busy: String? = null,
    /** Espacio libre en la memoria del intercomunicador (cmd 3017). */
    val freeBytes: Long? = null,
)

data class SettingsUi(
    val loading: Boolean = false,
    val error: String? = null,
    val busy: String? = null,
    val values: Map<Int, Int> = emptyMap(),
    val menu: List<MenuItem> = emptyList(),
    val resolutions: List<com.r1proviewer.app.net.MenuOption> = emptyList(),
    val rawMenu: String = "",
    val firmware: String? = null,
    val freeBytes: Long? = null,
    val battery: String? = null,
    val card: String? = null,
)

sealed interface ClipState {
    data object Idle : ClipState
    data class Exporting(val progress: Int) : ClipState
    data class Done(val file: File) : ClipState
    data class Failed(val message: String) : ClipState
}

@OptIn(UnstableApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val conn = DeviceConnection(app, viewModelScope)
    val api = NovatekApi(conn)
    val thumbs = Thumbnails(api, app.cacheDir)

    private val _list = MutableStateFlow(ListUi())
    val list: StateFlow<ListUi> = _list.asStateFlow()

    private val _diag = MutableStateFlow("")
    val diag: StateFlow<String> = _diag.asStateFlow()
    private val _diagRunning = MutableStateFlow(false)
    val diagRunning: StateFlow<Boolean> = _diagRunning.asStateFlow()

    /** Heartbeat experimental (cmd 3016 cada 5 s), apagado por defecto. */
    private val _heartbeat = MutableStateFlow(false)
    val heartbeat: StateFlow<Boolean> = _heartbeat.asStateFlow()
    private var foreground = false
    private var hbJob: Job? = null

    // ------------------------------------------------------------------ Actualizaciones
    val updater = Updater(app)
    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update: StateFlow<UpdateState> = _update.asStateFlow()

    /** [silent] = búsqueda automática al abrir: si falla (sin internet), no molesta. */
    fun checkForUpdate(silent: Boolean = false) {
        if (!updater.enabled || _update.value is UpdateState.Checking || _update.value is UpdateState.Downloading) return
        _update.value = UpdateState.Checking
        viewModelScope.launch {
            _update.value = try {
                updater.check()?.let { UpdateState.Available(it) } ?: UpdateState.UpToDate
            } catch (e: Exception) {
                if (silent) UpdateState.Idle else UpdateState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun downloadUpdate(info: UpdateInfo) {
        if (_update.value is UpdateState.Downloading) return
        _update.value = UpdateState.Downloading(info, 0f)
        // Se guardan las notas para mostrarlas como "Novedades" al abrir la versión nueva.
        prefs.edit()
            .putInt("whatsnew_code", info.versionCode)
            .putString("whatsnew_name", info.name)
            .putString("whatsnew_notes", info.notes)
            .putBoolean("whatsnew_shown", false)
            .apply()
        viewModelScope.launch {
            _update.value = try {
                val apk = updater.download(info) { p -> _update.value = UpdateState.Downloading(info, p) }
                UpdateState.Ready(info, apk).also { updater.install(apk) }
            } catch (e: Exception) {
                UpdateState.Failed("No se pudo descargar: ${e.message}")
            }
        }
    }

    fun installUpdate(apk: java.io.File) = updater.install(apk)

    private val prefs = app.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)

    /** Novedades de la versión instalada (las notas del release de GitHub), si existen. */
    fun currentReleaseNotes(): Pair<String, String>? {
        if (prefs.getInt("whatsnew_code", -1) != BuildConfig.VERSION_CODE) return null
        val notes = prefs.getString("whatsnew_notes", null)?.takeIf { it.isNotBlank() } ?: return null
        return (prefs.getString("whatsnew_name", null) ?: BuildConfig.VERSION_NAME) to notes
    }

    private val _whatsNew = MutableStateFlow<Pair<String, String>?>(null)
    /** Se muestra una sola vez, al abrir por primera vez una versión recién actualizada. */
    val whatsNew: StateFlow<Pair<String, String>?> = _whatsNew.asStateFlow()

    fun dismissWhatsNew() {
        _whatsNew.value = null
        prefs.edit().putBoolean("whatsnew_shown", true).apply()
    }

    init {
        AppLog.init(app)
        AppLog.info("App abierta · versión ${BuildConfig.VERSION_NAME}")
        if (!prefs.getBoolean("whatsnew_shown", true)) _whatsNew.value = currentReleaseNotes()
        Downloads.init(app)
        checkForUpdate(silent = true)
        conn.start()
        // Cada vez que la conexión pasa a "lista", se (re)carga la lista de videos.
        viewModelScope.launch {
            conn.state.map { it is ConnState.Ready }.distinctUntilChanged().collect { ready ->
                if (ready) refresh()
            }
        }
    }

    fun reconnect() = conn.reconnect()

    fun toast(msg: String) = Toast.makeText(getApplication(), msg, Toast.LENGTH_LONG).show()

    fun refresh() {
        if (_list.value.loading) return
        _list.update { it.copy(loading = true, error = null) }
        thumbs.reset()
        viewModelScope.launch {
            try {
                val files = api.listFiles()
                _list.update { it.copy(files = files, loading = false, error = null) }
                _selected.update { sel -> sel.intersect(files.map { it.fpath }.toSet()) }
                refreshFreeSpace()
            } catch (e: Exception) {
                _list.update { it.copy(loading = false, error = friendlyError(e)) }
            }
        }
    }

    private suspend fun refreshFreeSpace() {
        val free = try {
            api.cmd(3017).value?.toLongOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        _list.update { it.copy(freeBytes = free) }
    }

    // ------------------------------------------------------------------ Filtro por día

    private val _dayFilter = MutableStateFlow<LocalDate?>(null)
    /** Día elegido en el calendario (null = todos). */
    val dayFilter: StateFlow<LocalDate?> = _dayFilter.asStateFlow()
    fun setDayFilter(day: LocalDate?) { _dayFilter.value = day }

    /**
     * Duración real de los trozos deducida de los videos: diferencia entre inicios de archivos
     * consecutivos que forman una grabación continua. Devuelve minutos (el valor más frecuente).
     */
    fun inferredChunkMinutes(): Int? {
        val files = _list.value.files?.filter { it.start != null }?.sortedBy { it.start } ?: return null
        val gaps = files.zipWithNext().mapNotNull { (a, b) ->
            val gap = java.time.Duration.between(a.start, b.start).seconds
            // Continuo: el siguiente empieza justo cuando termina el anterior (± 5 s).
            if (!a.durationIsEstimate && kotlin.math.abs(gap - a.durationSec) <= 5 && gap in 50..3700)
                ((gap + 30) / 60).toInt() else null
        }
        return gaps.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    }

    // ------------------------------------------------------------------ Selección y borrado

    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    /** fpath de los videos seleccionados (modo selección múltiple). */
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()

    fun toggleSelected(f: VideoFile) = _selected.update { if (f.fpath in it) it - f.fpath else it + f.fpath }
    fun setSelected(files: Collection<VideoFile>, on: Boolean) =
        _selected.update { if (on) it + files.map { f -> f.fpath } else it - files.map { f -> f.fpath }.toSet() }
    fun clearSelection() { _selected.value = emptySet() }

    private var lastDeleteLog: String? = null

    /**
     * Borra los videos de uno en uno y luego vuelve a pedir la lista para CONFIRMAR qué se borró
     * de verdad. [onFinished] recibe los fpath borrados.
     */
    fun deleteFiles(targets: List<VideoFile>, onFinished: (Set<String>) -> Unit = {}) {
        if (targets.isEmpty() || _list.value.busy != null) return onFinished(emptySet())
        viewModelScope.launch {
            val log = mutableListOf<String>()
            targets.forEachIndexed { i, f ->
                _list.update { it.copy(busy = "Borrando ${i + 1} de ${targets.size}…") }
                log += "${f.name}: ${api.deleteFile(f)}"
            }
            lastDeleteLog = log.joinToString("\n")
            AppLog.info("Borrado: " + log.joinToString(" | "))
            val remaining = try {
                api.listFiles()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (remaining == null) {
                _list.update { it.copy(busy = null) }
                toast("No se pudo confirmar el borrado. Pulsa refrescar.")
                onFinished(emptySet())
                return@launch
            }
            val still = remaining.map { it.fpath }.toSet()
            val deleted = targets.filter { it.fpath !in still }
            val failed = targets.size - deleted.size
            _list.update { it.copy(files = remaining, busy = null) }
            _selected.update { it - deleted.map { f -> f.fpath }.toSet() }
            refreshFreeSpace()
            toast(
                if (failed == 0) "Se borraron ${deleted.size} video(s) · ${formatSize(deleted.sumOf { it.size })} liberados"
                else "Se borraron ${deleted.size}; NO se pudieron borrar $failed (¿protegidos?)",
            )
            onFinished(deleted.map { it.fpath }.toSet())
        }
    }

    // ------------------------------------------------------------------ Ajustes del intercomunicador

    private val _settings = MutableStateFlow(SettingsUi())
    val settings: StateFlow<SettingsUi> = _settings.asStateFlow()

    private suspend fun <T> quiet(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    fun loadSettings() {
        if (_settings.value.loading) return
        _settings.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            try {
                val values = api.currentValues()
                val (menu, raw) = quiet { api.menu() } ?: (emptyList<MenuItem>() to "")
                _settings.update {
                    it.copy(
                        loading = false, values = values, menu = menu, rawMenu = raw,
                        resolutions = quiet { api.movieSizes() }.orEmpty(),
                        firmware = quiet { api.cmd(3012).string },
                        freeBytes = quiet { api.cmd(3017).value?.toLongOrNull() },
                        battery = quiet { api.cmd(3019).value },
                        card = quiet { api.cmd(3024).value },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _settings.update { it.copy(loading = false, error = friendlyError(e)) }
            }
        }
    }

    /** Cambia un ajuste y vuelve a leer 3014 para confirmar que quedó aplicado. */
    fun applySetting(cmd: Int, par: Int, label: String) {
        viewModelScope.launch {
            _settings.update { it.copy(busy = "Aplicando…") }
            try {
                val r = api.cmd(cmd, par = par)
                val values = api.currentValues()
                _settings.update { it.copy(values = values, busy = null) }
                toast(
                    when {
                        values[cmd] == par -> "✔ Ajustado: $label"
                        r.ok -> "El equipo aceptó el cambio pero aún muestra otro valor; refresca en unos segundos."
                        else -> "El intercomunicador rechazó el cambio (Status ${r.status})."
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _settings.update { it.copy(busy = null) }
                toast(friendlyError(e))
            }
        }
    }

    fun syncDateTime() {
        viewModelScope.launch {
            val now = LocalDateTime.now()
            try {
                val d = api.cmd(3005, str = now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")))
                val t = api.cmd(3006, str = LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")))
                toast(if (d.ok && t.ok) "✔ Fecha y hora sincronizadas con el teléfono" else "Respuesta: fecha=${d.status}, hora=${t.status}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(friendlyError(e))
            }
        }
    }

    /** ⚠️ Peligroso: la interfaz pide doble confirmación antes de llamar estos. */
    fun dangerous(cmd: Int, label: String) {
        viewModelScope.launch {
            _settings.update { it.copy(busy = "$label…") }
            try {
                val r = api.cmd(cmd, par = if (cmd == 3010) 1 else null)
                toast(if (r.ok) "✔ $label: hecho" else "$label: el equipo respondió Status ${r.status}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(friendlyError(e))
            }
            _settings.update { it.copy(busy = null) }
            loadSettings()
            refresh()
        }
    }

    /** Manda un comando sin esperar respuesta (p. ej. apagar la vista en vivo al salir). */
    fun sendInBackground(cmd: Int, par: Int? = null) {
        viewModelScope.launch { quiet { api.cmd(cmd, par = par) } }
    }

    // ------------------------------------------------------------------ Conexión automática

    private val _wifi = MutableStateFlow(DeviceWifi.load(app))
    val wifi: StateFlow<DeviceWifi.Config> = _wifi.asStateFlow()

    fun saveWifi(cfg: DeviceWifi.Config) {
        DeviceWifi.save(getApplication(), cfg)
        _wifi.value = cfg
        AppLog.info("Conexión ${if (cfg.usable) "automática a '${cfg.ssid}'" else "manual"}")
        // Se vuelve a pedir la red con el nuevo modo.
        conn.stop()
        conn.start()
    }

    /**
     * Lee nombre y clave del Wi-Fi del propio intercomunicador (cmd 3029, solo lectura) y activa
     * la conexión automática. Devuelve false si no se pudieron reconocer (se pide a mano).
     */
    suspend fun readWifiFromDevice(): Boolean {
        val raw = quiet { api.cmd(3029).raw } ?: return false.also { toast("No se pudo leer: ¿estás conectado al intercomunicador?") }
        val (ssid, pass) = DeviceWifi.parseCredentials(raw)
        // No se registra la clave en el log: solo qué etiquetas trajo la respuesta.
        AppLog.info("3029 etiquetas: " + com.r1proviewer.app.net.xmlLeaves(raw).joinToString { it.first })
        if (ssid.isNullOrBlank() || pass.isNullOrBlank()) {
            _wifi.value = _wifi.value.copy(ssid = ssid ?: _wifi.value.ssid)
            return false
        }
        saveWifi(DeviceWifi.Config(auto = true, ssid = ssid, pass = pass))
        toast("✔ Conexión automática activada para \"$ssid\"")
        return true
    }

    // ------------------------------------------------------------------ Descargas

    fun download(files: List<VideoFile>) {
        Downloads.enqueue(getApplication(), files)
        toast(if (files.size == 1) "Descargando ${files[0].name}…" else "${files.size} videos en cola de descarga")
    }

    // ------------------------------------------------------------------ Fotos y clips para compartir

    val shareDir: File = File(app.cacheDir, "share").apply {
        mkdirs()
        // Limpia lo compartido hace más de 1 día.
        listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
    }

    suspend fun saveFrame(bmp: Bitmap, name: String): File = withContext(Dispatchers.IO) {
        File(shareDir, name).also { out -> out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
    }

    private val clipExporter = ClipExporter(app)
    private val _clip = MutableStateFlow<ClipState>(ClipState.Idle)
    val clip: StateFlow<ClipState> = _clip.asStateFlow()

    fun exportClip(segments: List<ClipSegment>, quality: ClipQuality, name: String) {
        if (_clip.value is ClipState.Exporting || segments.isEmpty()) return
        _clip.value = ClipState.Exporting(0)
        val out = File(shareDir, name)
        AppLog.info("Clip $name · ${quality.name} · " + segments.joinToString { "${it.file.name}[${it.startMs}-${it.endMs}]" })
        val t = clipExporter.start(
            segments, quality, out,
            onDone = { _clip.value = ClipState.Done(it) },
            onError = { _clip.value = ClipState.Failed(it); AppLog.error("Clip $name: $it") },
        )
        viewModelScope.launch {
            val holder = ProgressHolder()
            while (_clip.value is ClipState.Exporting) {
                delay(400)
                if (_clip.value is ClipState.Exporting &&
                    t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE
                ) _clip.value = ClipState.Exporting(holder.progress)
            }
        }
    }

    fun cancelClip() {
        clipExporter.cancel()
        _clip.value = ClipState.Idle
    }

    fun dismissClip() { _clip.value = ClipState.Idle }

    fun setForeground(fg: Boolean) {
        foreground = fg
        updateHeartbeat()
    }

    fun setHeartbeat(on: Boolean) {
        _heartbeat.value = on
        updateHeartbeat()
    }

    private fun updateHeartbeat() {
        val shouldRun = foreground && _heartbeat.value
        if (shouldRun && hbJob?.isActive != true) {
            hbJob = viewModelScope.launch {
                while (isActive) {
                    if (conn.state.value is ConnState.Ready) runCatching { api.cmd(3016) }
                    delay(5_000)
                }
            }
        } else if (!shouldRun) {
            hbJob?.cancel()
            hbJob = null
        }
    }

    // ------------------------------------------------------------------ Diagnóstico

    fun runDiagnostics() {
        if (_diagRunning.value) return
        _diagRunning.value = true
        viewModelScope.launch {
            val sb = StringBuilder()
            fun out(s: String) {
                sb.appendLine(s); _diag.value = sb.toString()
            }
            try {
                diagnostics(::out)
            } catch (e: Exception) {
                out("\n!! Diagnóstico interrumpido: ${friendlyError(e)}")
            } finally {
                out("\n--- fin ---")
                _diagRunning.value = false
            }
        }
    }

    /** Diagnóstico COMPACTO (el chat corta los textos de más de ~5.000 caracteres). */
    private suspend fun diagnostics(out: (String) -> Unit) {
        out("R1 Pro Viewer ${BuildConfig.VERSION_NAME} · ${LocalDateTime.now().withNano(0)}")
        out("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} · ${conn.state.value.javaClass.simpleName}")

        suspend fun short(c: Int): String = try {
            val r = api.cmd(c)
            "Status=${r.status}" + (r.value?.let { " Value=$it" } ?: "") + (r.string?.let { " String=$it" } ?: "")
        } catch (e: Exception) {
            "ERROR ${e.javaClass.simpleName}"
        }
        out("3012 ${short(3012)} | 3017 ${short(3017)} | 3019 ${short(3019)} | 3024 ${short(3024)}")

        // Menú del firmware: es lo que necesito para los ajustes.
        out("\n== 3031 menú ==")
        try {
            val (menu, raw) = api.menu()
            if (menu.isEmpty()) out("Sin ítems reconocidos. Crudo:\n" + raw.take(1500))
            menu.forEach { m -> out("${m.cmd} ${m.name}: " + m.options.joinToString(" ") { "${it.index}=${it.id}" }) }
        } catch (e: Exception) {
            out("ERROR: ${friendlyError(e)}")
        }
        out("\n== 3030 ==")
        try {
            out(api.probe("/?custom=1&cmd=3030", maxBytes = 3000).text().replace(Regex("\\s+"), " ").take(600))
        } catch (e: Exception) {
            out("ERROR: ${friendlyError(e)}")
        }

        val files = try {
            api.listFiles()
        } catch (e: Exception) {
            out("3015 ERROR: ${friendlyError(e)}"); return
        }
        out("\n${files.size} archivos · ATTR ${files.groupingBy { it.attr }.eachCount()}")
        val f = files.firstOrNull { it.size > 8_000_000 } ?: files.firstOrNull() ?: return
        out("Prueba con ${f.name} (${f.size / 1_000_000} MB)")

        try {
            val r = api.probe(f.urlPath, mapOf("Range" to "bytes=0-1023"), maxBytes = 1024)
            out("Range inicio: HTTP ${r.code} ${if (r.code == 206) "✔" else "✘"} Accept-Ranges=${r.header("Accept-Ranges")} CR=${r.header("Content-Range")}")
            out("MP4: ${describeAtoms(r.body)}")
        } catch (e: Exception) {
            out("Range inicio ERROR: ${friendlyError(e)}")
        }
        try {
            val mid = f.size / 2
            val r = api.probe(f.urlPath, mapOf("Range" to "bytes=$mid-${mid + 1023}"), maxBytes = 1024)
            out("Range mitad: HTTP ${r.code} CR=${r.header("Content-Range")}")
        } catch (e: Exception) {
            out("Range mitad ERROR: ${friendlyError(e)}")
        }
        try {
            val t0 = System.nanoTime()
            val r = api.probe(f.urlPath, mapOf("Range" to "bytes=0-4194303"), maxBytes = 4 * 1024 * 1024)
            val mbps = r.body.size / 1e6 / ((System.nanoTime() - t0) / 1e9)
            out("Velocidad: ${"%.2f".format(mbps)} MB/s → 760 MB ≈ ${if (mbps > 0) (760 / mbps / 60).toInt() else -1} min")
        } catch (e: Exception) {
            out("Velocidad ERROR: ${friendlyError(e)}")
        }
        for (c in listOf(4001, 4002)) {
            try {
                val r = api.probe(f.urlPath + "?custom=1&cmd=$c", maxBytes = 600_000)
                val jpeg = r.body.size > 2 && r.body[0] == 0xFF.toByte() && r.body[1] == 0xD8.toByte()
                out("Miniatura $c: HTTP ${r.code} ${r.body.size} B ${if (jpeg) "✔ JPEG" else "✘ " + r.text().take(120).replace(Regex("\\s+"), " ")}")
            } catch (e: Exception) {
                out("Miniatura $c ERROR: ${friendlyError(e)}")
            }
        }
        try {
            val t0 = System.nanoTime()
            val jpg = api.extractFrame(f)
            out("Fotograma: ${if (jpg != null) "✔ ${jpg.size} B" else "✘"} en ${"%.1f".format((System.nanoTime() - t0) / 1e9)} s")
        } catch (e: Exception) {
            out("Fotograma ERROR: ${e.javaClass.simpleName}: ${e.message}")
        }
        out("Últ. error miniaturas: ${thumbs.lastError ?: "ninguno"}")
        out("Últ. borrado: ${lastDeleteLog?.replace("\n", " | ") ?: "ninguno"}")
        out("\n== Registro (últimas 25 líneas) ==")
        out(AppLog.tail(25).lines().joinToString("\n") { it.take(160) })
    }

    override fun onCleared() {
        conn.stop()
    }
}

/** Describe los primeros "átomos" del MP4 para saber si el índice (moov) está al inicio o al final. */
fun describeAtoms(b: ByteArray): String {
    fun u32(o: Int): Long = ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
        ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)
    val parts = mutableListOf<String>()
    var off = 0L
    while (off + 8 <= b.size && parts.size < 5) {
        val o = off.toInt()
        val size = u32(o)
        val type = String(b, o + 4, 4, Charsets.ISO_8859_1)
        parts += "$type($size)"
        if (size < 8) break
        off += size
    }
    val verdict = when {
        parts.any { it.startsWith("moov") } -> "moov al inicio ✔ (ideal para streaming)"
        parts.any { it.startsWith("mdat") } -> "mdat primero → el índice (moov) está al FINAL: para reproducir hace falta Range"
        else -> "no concluyente"
    }
    return parts.joinToString(" ") + " → " + verdict
}
