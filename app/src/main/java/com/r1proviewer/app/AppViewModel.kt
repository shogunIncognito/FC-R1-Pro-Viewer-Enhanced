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
import com.r1proviewer.app.net.NovatekApi
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.friendlyError
import com.r1proviewer.app.ui.formatSize
import com.r1proviewer.app.net.ClipSegment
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
    /** No null = se está mostrando la lista GUARDADA (sin conexión); hora en que se guardó. */
    val offlineSince: Long? = null,
    /** Fotos del intercomunicador (carpeta Photo), separadas de los videos. */
    val photos: List<VideoFile> = emptyList(),
)

data class SettingsUi(
    val loading: Boolean = false,
    val error: String? = null,
    val busy: String? = null,
    val values: Map<Int, Int> = emptyMap(),
    val menu: List<MenuItem> = emptyList(),
    val resolutions: List<com.r1proviewer.app.net.MenuOption> = emptyList(),
    /** Red Wi-Fi actual del intercomunicador (cmd 3029). */
    val wifiSsid: String? = null,
    val wifiPass: String? = null,
    val rawMenu: String = "",
    val firmware: String? = null,
    val freeBytes: Long? = null,
    val battery: String? = null,
    val card: String? = null,
)

sealed interface ClipState {
    data object Idle : ClipState
    data class Exporting(val progress: Int) : ClipState
    data class Done(val file: File, val savedToGallery: Boolean = false) : ClipState
    data class Failed(val message: String) : ClipState
}

@OptIn(UnstableApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val conn = DeviceConnection(app, viewModelScope)
    val api = NovatekApi(conn)
    val thumbs = Thumbnails(api, app.cacheDir) { conn.state.value is ConnState.Ready }
    private val catalogFile = File(app.filesDir, "catalogo.tsv")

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
        updPrefs.edit()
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

    private val updPrefs = app.getSharedPreferences("app", android.content.Context.MODE_PRIVATE)

    /** Preferencias propias de la app (tema, calidad de clip, guía). */
    val prefs = AppPrefs(app)

    /** Novedades de la versión instalada (las notas del release de GitHub), si existen. */
    fun currentReleaseNotes(): Pair<String, String>? {
        if (updPrefs.getInt("whatsnew_code", -1) != BuildConfig.VERSION_CODE) return null
        val notes = updPrefs.getString("whatsnew_notes", null)?.takeIf { it.isNotBlank() } ?: return null
        return (updPrefs.getString("whatsnew_name", null) ?: BuildConfig.VERSION_NAME) to notes
    }

    private val _whatsNew = MutableStateFlow<Pair<String, String>?>(null)
    /** Se muestra una sola vez, al abrir por primera vez una versión recién actualizada. */
    val whatsNew: StateFlow<Pair<String, String>?> = _whatsNew.asStateFlow()

    fun dismissWhatsNew() {
        _whatsNew.value = null
        updPrefs.edit().putBoolean("whatsnew_shown", true).apply()
    }

    init {
        AppLog.init(app)
        AppLog.info("App abierta · versión ${BuildConfig.VERSION_NAME}")
        if (!updPrefs.getBoolean("whatsnew_shown", true)) _whatsNew.value = currentReleaseNotes()
        Downloads.init(app)
        loadSavedCatalog()
        checkForUpdate(silent = true)
        viewModelScope.launch {
            while (true) {
                delay(120_000)
                if (foreground && conn.state.value is ConnState.Ready) refreshBattery()
            }
        }
        conn.start()
        // Conectado → se (re)carga la lista. Desconectado → se sigue mostrando la última, marcada "sin conexión".
        viewModelScope.launch {
            conn.state.map { it is ConnState.Ready }.distinctUntilChanged().collect { ready ->
                if (ready) refresh()
                else timeSyncedThisConnection = false
                if (!ready) _list.update { if (it.files != null && it.offlineSince == null) it.copy(offlineSince = System.currentTimeMillis()) else it }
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
                val all = api.listFiles()
                // La lista del equipo puede traer fotos (Novatek/Photo): no se muestran como videos.
                val files = all.filter { it.isVideo }
                _list.update { it.copy(files = files, photos = all.filter { it.isPhoto }, loading = false, error = null, offlineSince = null) }
                _selected.update { sel -> sel.intersect(files.map { it.fpath }.toSet()) }
                refreshFreeSpace()
                refreshBattery()
                _autoRecording.value = quiet { api.currentValues()[2012] }
                if (prefs.autoSyncTime.value && !timeSyncedThisConnection) {
                    timeSyncedThisConnection = true
                    syncDateTime(silent = true)
                }
                saveCatalog()
                startWishedDownloads(files)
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

    // ------------------------------------------------------------------ Batería del intercomunicador

    private val _battery = MutableStateFlow<String?>(null)
    /** Nivel de batería (cmd 3019: 0 llena … 3 casi vacía, 4 agotada, 5 cargando). */
    val battery: StateFlow<String?> = _battery.asStateFlow()
    private var lowWarned = false

    /** Nivel bajo = 2 (baja), 3 (casi vacía) o 4 (agotada). 5 = cargando, no es bajo. */
    fun isLowBattery(v: String?) = v == "2" || v == "3" || v == "4"

    private suspend fun refreshBattery() {
        val v = quiet { api.cmd(3019).value } ?: return
        _battery.value = v
        if (isLowBattery(v)) {
            if (!lowWarned) {
                lowWarned = true
                toast("Batería del intercomunicador: ${com.r1proviewer.app.net.batteryLabel(v)}. Cárgalo pronto.")
                AppLog.info("Aviso de batería baja: nivel $v")
            }
        } else lowWarned = false
    }

    // ------------------------------------------------------------------ Catálogo sin conexión

    private fun loadSavedCatalog() {
        val saved = runCatching { com.r1proviewer.app.net.decodeCatalog(catalogFile.readText()) }.getOrNull() ?: return
        _list.value = ListUi(files = saved.files.filter { it.isVideo }, freeBytes = saved.freeBytes, offlineSince = saved.savedAtMillis)
    }

    private suspend fun saveCatalog() {
        val ui = _list.value
        val files = ui.files ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                catalogFile.writeText(
                    com.r1proviewer.app.net.encodeCatalog(
                        com.r1proviewer.app.net.SavedCatalog(files, System.currentTimeMillis(), ui.freeBytes),
                    ),
                )
            }
        }
    }

    val isOffline: Boolean get() = _list.value.offlineSince != null || conn.state.value !is ConnState.Ready

    /** Sin conexión: marca videos para descargarlos solos la próxima vez que haya conexión. */
    fun markForDownload(files: List<VideoFile>) {
        Downloads.addWish(getApplication(), files.map { it.fpath })
        toast(if (files.size == 1) "Se descargará al conectarte al intercomunicador" else "${files.size} videos se descargarán al conectarte")
    }

    fun unmarkForDownload(f: VideoFile) = Downloads.removeWish(getApplication(), f.fpath)

    private fun startWishedDownloads(files: List<VideoFile>) {
        val wished = Downloads.takeWish(getApplication())
        if (wished.isEmpty()) return
        val toGet = files.filter { it.fpath in wished && it.name !in Downloads.downloaded.value }
        if (toGet.isNotEmpty()) download(toGet)
    }

    // ------------------------------------------------------------------ Favoritos (momentos marcados)

    private val favFile = File(app.filesDir, "favoritos.tsv")
    private val favThumbDir = File(app.filesDir, "favoritos").apply { mkdirs() }
    private val _favorites = MutableStateFlow(
        runCatching { com.r1proviewer.app.net.decodeFavorites(favFile.readText()) }.getOrDefault(emptyList()),
    )
    /** Más recientes primero. */
    val favorites: StateFlow<List<com.r1proviewer.app.net.Favorite>> = _favorites.asStateFlow()

    /** Miniatura guardada al marcar el favorito (sirve sin conexión). */
    fun favoriteThumb(id: String): File = File(favThumbDir, "$id.jpg")

    private suspend fun saveFavorites() = withContext(Dispatchers.IO) {
        runCatching { favFile.writeText(com.r1proviewer.app.net.encodeFavorites(_favorites.value)) }
    }

    suspend fun addFavorite(f: VideoFile, posMs: Long, note: String, thumb: Bitmap?) {
        val fav = com.r1proviewer.app.net.Favorite(
            id = System.currentTimeMillis().toString(36),
            fileName = f.name, fpath = f.fpath, posMs = posMs,
            createdAtMillis = System.currentTimeMillis(), note = note.trim(),
        )
        if (thumb != null) withContext(Dispatchers.IO) {
            runCatching { favoriteThumb(fav.id).outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
        }
        _favorites.update { listOf(fav) + it }
        saveFavorites()
        AppLog.info("Favorito ${f.name} @ ${posMs / 1000}s")
    }

    fun updateFavoriteNote(id: String, note: String) {
        _favorites.update { list -> list.map { if (it.id == id) it.copy(note = note.trim()) else it } }
        viewModelScope.launch { saveFavorites() }
    }

    fun removeFavorite(id: String) {
        _favorites.update { list -> list.filterNot { it.id == id } }
        favoriteThumb(id).delete()
        viewModelScope.launch { saveFavorites() }
    }

    // ------------------------------------------------------------------ Almacenamiento

    /** (miniaturas guardadas, clips/fotos temporales) en bytes. */
    suspend fun cacheSizes(): Pair<Long, Long> = withContext(Dispatchers.IO) {
        fun size(d: File): Long = d.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        size(File(getApplication<Application>().cacheDir, "thumbs")) to size(shareDir)
    }

    suspend fun clearThumbCache() = withContext(Dispatchers.IO) { thumbs.clearAll() }

    suspend fun clearShareCache() = withContext(Dispatchers.IO) { shareDir.listFiles()?.forEach { it.delete() } }

    // ------------------------------------------------------------------ Filtro por día

    private val _dayFilter = MutableStateFlow<LocalDate?>(null)
    /** Día elegido en el calendario (null = todos). */
    val dayFilter: StateFlow<LocalDate?> = _dayFilter.asStateFlow()
    fun setDayFilter(day: LocalDate?) { _dayFilter.value = day }

    /**
     * Duración real de los trozos deducida de los videos: diferencia entre inicios de archivos
     * consecutivos que forman una grabación continua. Devuelve minutos (el valor más frecuente).
     */
    fun inferredChunkMinutes(): Int? = _list.value.files?.let { com.r1proviewer.app.net.inferChunkMinutes(it) }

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
        if (isOffline) {
            toast("Conéctate al intercomunicador para borrar")
            return onFinished(emptySet())
        }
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
            _list.update { it.copy(files = remaining.filter { f -> f.isVideo }, photos = remaining.filter { f -> f.isPhoto }, busy = null) }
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
                val wifiInfo = quiet { com.r1proviewer.app.net.parseWifiCredentials(api.cmd(3029).raw) }
                _settings.update {
                    it.copy(
                        loading = false, values = values, menu = menu, rawMenu = raw,
                        resolutions = quiet { api.movieSizes() }.orEmpty(),
                        wifiSsid = wifiInfo?.first,
                        wifiPass = wifiInfo?.second,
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
                _autoRecording.value = values[2012]
                toast(
                    when {
                        values[cmd] == par -> "Ajustado: $label"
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

    /** No se puede cambiar la red con descargas o clips en curso (se cortarían). */
    fun wifiChangeBlocker(): String? = when {
        Downloads.status.value.isNotEmpty() -> "Hay descargas en curso: espera a que terminen o cancélalas."
        _clip.value is ClipState.Exporting -> "Se está creando un clip: espera a que termine."
        else -> null
    }

    /**
     * Cambia el nombre (3003) y/o la clave (3004) del Wi-Fi del intercomunicador y lo reinicia (3018),
     * igual que RoadCam. Después el teléfono se desconecta: hay que conectarse a la red nueva.
     */
    fun changeWifi(newSsid: String?, newPass: String?) {
        viewModelScope.launch {
            _settings.update { it.copy(busy = "Cambiando la red Wi-Fi…") }
            try {
                if (newSsid != null) {
                    val r = api.cmd(3003, str = newSsid)
                    AppLog.info("3003 (nombre Wi-Fi) → ${r.status}")
                    if (!r.ok) throw java.io.IOException("El equipo rechazó el nombre (Status ${r.status})")
                }
                if (newPass != null) {
                    val r = api.cmd(3004, str = newPass)
                    AppLog.info("3004 (clave Wi-Fi) → ${r.status}") // la clave nunca se escribe en el registro
                    if (!r.ok) throw java.io.IOException("El equipo rechazó la clave (Status ${r.status})")
                }
                AppLog.info("3018 (reiniciar Wi-Fi) → " + (quiet { api.cmd(3018).status } ?: "sin respuesta"))
                _settings.update { it.copy(busy = null, wifiSsid = newSsid ?: it.wifiSsid, wifiPass = newPass ?: it.wifiPass) }
                toast("Listo. El intercomunicador reinicia su Wi-Fi: conéctate a \"${newSsid ?: _settings.value.wifiSsid}\" con la clave nueva.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _settings.update { it.copy(busy = null) }
                toast(e.message ?: friendlyError(e))
            }
        }
    }

    /** Ya se sincronizó la hora en esta conexión (se repite al reconectar). */
    private var timeSyncedThisConnection = false

    fun syncDateTime(silent: Boolean = false) {
        viewModelScope.launch {
            val now = LocalDateTime.now()
            try {
                val d = api.cmd(3005, str = now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd")))
                val t = api.cmd(3006, str = LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")))
                AppLog.info("Hora sincronizada${if (silent) " (automático)" else ""}: fecha=${d.status}, hora=${t.status}")
                if (!silent || !(d.ok && t.ok)) {
                    toast(if (d.ok && t.ok) "Fecha y hora sincronizadas con el teléfono" else "Respuesta: fecha=${d.status}, hora=${t.status}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(friendlyError(e))
            }
        }
    }

    /** PELIGROSO: la interfaz pide doble confirmación antes de llamar estos. */
    fun dangerous(cmd: Int, label: String) {
        viewModelScope.launch {
            _settings.update { it.copy(busy = "$label…") }
            try {
                val r = api.cmd(cmd, par = if (cmd == 3010) 1 else null)
                toast(if (r.ok) "$label: hecho" else "$label: el equipo respondió Status ${r.status}")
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

    // ------------------------------------------------------------------ Descargas

    // ------------------------------------------------------------------ Fotos del intercomunicador

    /** Pestaña Videos/Fotos de la lista (se conserva al volver del visor). */
    val showPhotos = MutableStateFlow(false)
    private val photoDir = File(app.cacheDir, "photos").apply { mkdirs() }

    /** Foto completa en caché (se baja la primera vez). */
    suspend fun photoFile(f: VideoFile): File {
        val out = File(photoDir, f.name)
        if (!out.exists() || out.length() != f.size) withContext(Dispatchers.IO) { out.delete() }.also { api.downloadTo(f, out) }
        return out
    }

    suspend fun savePhotoToGallery(f: VideoFile): Boolean = try {
        saveToGallery(getApplication(), photoFile(f), "image/jpeg").also { if (it) Downloads.markSaved(getApplication(), f.name) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.error("Guardar foto ${f.name}: ${friendlyError(e)}")
        false
    }

    // ------------------------------------------------------------------ Grabar al desconectar (2012)

    private val _autoRecording = MutableStateFlow<Int?>(null)
    /** Valor de 2012 WIFI_AUTO_RECORDING: 0 = NO vuelve a grabar solo al desconectar la app. */
    val autoRecording: StateFlow<Int?> = _autoRecording.asStateFlow()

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
            onDone = { file ->
                // Si sacaste el clip es para guardarlo: va directo a la galería.
                viewModelScope.launch {
                    val ok = saveToGallery(getApplication(), file, "video/mp4")
                    AppLog.info("Clip listo ${file.name} · galería=$ok")
                    _clip.value = ClipState.Done(file, ok)
                }
            },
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
        out("\n== 3031&str=all (menú) ==")
        try {
            val (menu, raw) = api.menu()
            out("Reconocidos: ${menu.size} ajustes")
            menu.forEach { m -> out("${m.cmd} ${m.name}: " + m.options.joinToString(" ") { "${it.index}=${it.id}" }.take(160)) }
            // Crudo compacto para poder ajustar el lector si el formato es otro.
            if (menu.isEmpty()) out(raw.replace(Regex("\\s+"), " ").take(1800))
            else out("Crudo (inicio): " + raw.replace(Regex("\\s+"), " ").take(500))
        } catch (e: Exception) {
            out("ERROR: ${friendlyError(e)}")
        }
        out("\n== 2019 (vista en vivo) ==")
        out(quiet { api.probe("/?custom=1&cmd=2019", maxBytes = 2000).text().replace(Regex("\\s+"), " ").take(400) } ?: "ERROR")
        out("\n== Carpeta de protegidos ==")
        for (dir in listOf("/Novatek/Movie/RO/", "/Novatek/RO/")) {
            try {
                val r = api.probe(dir, maxBytes = 60_000)
                val links = Regex("href=\"([^\"]+)\"", RegexOption.IGNORE_CASE).findAll(r.text())
                    .map { it.groupValues[1] }.filter { it.endsWith(".MP4", true) }.toList()
                out("$dir → HTTP ${r.code}, ${links.size} videos" + (links.firstOrNull()?.let { " (ej. $it)" } ?: ""))
            } catch (e: Exception) {
                out("$dir → ERROR: ${friendlyError(e)}")
            }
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
        out("Por tipo: ${files.groupingBy { it.name.substringAfterLast('.').uppercase() }.eachCount()} · carpetas: ${files.groupingBy { it.folder }.eachCount()}")
        files.firstOrNull { it.isPhoto }?.let { out("Foto de ejemplo: ${it.fpath} (${it.size / 1000} KB)") }
        val f = files.firstOrNull { it.isVideo && it.size > 8_000_000 } ?: files.firstOrNull { it.isVideo } ?: return
        out("Prueba con ${f.name} (${f.size / 1_000_000} MB)")

        try {
            val r = api.probe(f.urlPath, mapOf("Range" to "bytes=0-1023"), maxBytes = 1024)
            out("Range inicio: HTTP ${r.code} ${if (r.code == 206) "OK" else "FALLA"} Accept-Ranges=${r.header("Accept-Ranges")} CR=${r.header("Content-Range")}")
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
                out("Miniatura $c: HTTP ${r.code} ${r.body.size} B ${if (jpeg) "OK JPEG" else "FALLA " + r.text().take(120).replace(Regex("\\s+"), " ")}")
            } catch (e: Exception) {
                out("Miniatura $c ERROR: ${friendlyError(e)}")
            }
        }
        try {
            val t0 = System.nanoTime()
            val jpg = api.extractFrame(f)
            out("Fotograma: ${if (jpg != null) "OK ${jpg.size} B" else "FALLA"} en ${"%.1f".format((System.nanoTime() - t0) / 1e9)} s")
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
        parts.any { it.startsWith("moov") } -> "moov al inicio (ideal para streaming)"
        parts.any { it.startsWith("mdat") } -> "mdat primero → el índice (moov) está al FINAL: para reproducir hace falta Range"
        else -> "no concluyente"
    }
    return parts.joinToString(" ") + " → " + verdict
}
