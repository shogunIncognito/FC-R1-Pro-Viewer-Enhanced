package com.r1proviewer.app.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLEncoder

data class CmdResult(val cmd: Int, val status: Int?, val value: String?, val string: String?, val raw: String) {
    val ok: Boolean get() = status == 0
}

class ProbeResult(val code: Int, val headers: Headers, val body: ByteArray) {
    fun header(name: String): String? = headers[name]
    fun text(): String = String(body, Charsets.UTF_8)
}

private val LEAF = Regex("<([A-Za-z0-9_]+)>([^<]*)</\\1>")
private val FILE_BLOCK = Regex("<File>(.*?)</File>", RegexOption.DOT_MATCHES_ALL)

/** Novatek responde XML muy simple (y a veces no del todo válido): basta con regex. */
fun xmlLeaves(xml: String): List<Pair<String, String>> =
    LEAF.findAll(xml).map { it.groupValues[1] to it.groupValues[2].trim() }.toList()

fun parseFileList(xml: String): List<VideoFile> = FILE_BLOCK.findAll(xml).mapNotNull { m ->
    val f = xmlLeaves(m.groupValues[1]).toMap()
    val name = f["NAME"] ?: return@mapNotNull null
    VideoFile(
        name = name,
        fpath = f["FPATH"] ?: "A:\\Novatek\\Movie\\$name",
        size = f["SIZE"]?.toLongOrNull() ?: 0L,
        timeText = f["TIME"],
        attr = f["ATTR"]?.toIntOrNull() ?: 0,
    )
}.toList()

fun readUpTo(input: InputStream, max: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0
    while (total < max) {
        val n = input.read(buf, 0, minOf(buf.size, max - total))
        if (n < 0) break
        out.write(buf, 0, n)
        total += n
    }
    return out.toByteArray()
}

/**
 * Acceso HTTP al intercomunicador. Todas las peticiones (comandos, lista, miniaturas)
 * van DE UNA EN UNA por [gate]. El streaming de video va aparte (Media3).
 */
class NovatekApi(private val conn: DeviceConnection) {
    private val gate = Mutex()

    private suspend fun <T> request(
        pathQuery: String,
        headers: Map<String, String> = emptyMap(),
        block: (Response) -> T,
    ): T = gate.withLock {
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(BASE_URL + pathQuery)
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .build()
            try {
                conn.client.newCall(req).execute().use(block)
            } catch (e: java.io.IOException) {
                com.r1proviewer.app.AppLog.error("HTTP $pathQuery → ${e.javaClass.simpleName}: ${e.message}")
                throw e
            }
        }
    }

    suspend fun getText(pathQuery: String): String = request(pathQuery) { r ->
        if (!r.isSuccessful) throw HttpStatusException(r.code)
        r.body?.string().orEmpty()
    }

    suspend fun cmd(cmd: Int, par: Int? = null, str: String? = null): CmdResult {
        val q = buildString {
            append("/?custom=1&cmd=").append(cmd)
            if (par != null) append("&par=").append(par)
            if (str != null) append("&str=").append(URLEncoder.encode(str, "UTF-8"))
        }
        val raw = getText(q)
        val leaves = xmlLeaves(raw).toMap()
        return CmdResult(cmd, leaves["Status"]?.toIntOrNull(), leaves["Value"], leaves["String"], raw)
    }

    /** cmd=3015 ✅ confirmado. Ordenado del más reciente al más antiguo. */
    suspend fun listFiles(): List<VideoFile> =
        parseFileList(getText("/?custom=1&cmd=3015")).sortedByDescending { it.sortTime }

    /**
     * Miniatura (cmd=4001, sin confirmar). Si el servidor ignorara el comando y devolviera
     * el video entero, solo leemos 1 MB y lo descartamos.
     */
    suspend fun thumbnail(f: VideoFile): ByteArray? = request(f.urlPath + "?custom=1&cmd=4001") { r ->
        if (!r.isSuccessful) return@request null
        val stream = r.body?.byteStream() ?: return@request null
        val bytes = readUpTo(stream, 1_000_000)
        val isJpeg = bytes.size > 4 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
        if (isJpeg && bytes.size < 1_000_000) bytes else null
    }

    /** Valores actuales de todos los ajustes (cmd 3014). */
    suspend fun currentValues(): Map<Int, Int> = parseCurrentValues(getText("/?custom=1&cmd=3014"))

    /** Resoluciones que soporta el equipo (cmd 3030 ✅ confirmado). */
    suspend fun movieSizes(): List<MenuOption> = parseMovieSizes(getText("/?custom=1&cmd=3030"))

    /** Menú del firmware con las opciones de cada ajuste (cmd 3031). Vacío si no lo soporta. */
    suspend fun menu(): Pair<List<MenuItem>, String> {
        // RoadCam lo pide con "&str=all" (sin eso el equipo responde -21).
        val raw = getText("/?custom=1&cmd=3031&str=all")
        return parseMenu(raw) to raw
    }

    /**
     * Borra un archivo. 1º cmd 4003 (soportado según 3002); si no responde Status 0, usa el enlace
     * "?del=1" que muestra el explorador web del intercomunicador. Quien llama debe confirmar
     * volviendo a pedir la lista. Devuelve qué se intentó (para el diagnóstico).
     */
    suspend fun deleteFile(f: VideoFile): String {
        val status = try {
            cmd(4003, str = f.fpath).status
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (status == 0) return "cmd 4003 OK"
        return try {
            probe(f.urlPath + "?del=1", maxBytes = 4_000).let { "4003 status=$status → del=1 HTTP ${it.code}" }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            "4003 status=$status → del=1 error: ${friendlyError(e)}"
        }
    }

    /** Miniatura alternativa: un fotograma sacado del propio video (requiere Range). */
    /**
     * Miniatura de una FOTO: las JPEG de la cámara traen una miniatura EXIF al principio, así que
     * basta con bajar los primeros 128 KB (Range) en vez de la foto entera.
     */
    suspend fun photoExifThumb(f: VideoFile): ByteArray? = request(f.urlPath, mapOf("Range" to "bytes=0-131071")) { r ->
        if (r.code != 206 && r.code != 200) return@request null
        val head = r.body?.byteStream()?.let { readUpTo(it, 131_072) } ?: return@request null
        runCatching { android.media.ExifInterface(java.io.ByteArrayInputStream(head)).thumbnailBytes }.getOrNull()
    }

    /** Descarga una foto completa a [out] (unos MB). */
    suspend fun downloadTo(f: VideoFile, out: java.io.File) = request(f.urlPath) { r ->
        if (!r.isSuccessful) throw HttpStatusException(r.code)
        val tmp = java.io.File(out.parentFile, out.name + ".part")
        r.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        if (!tmp.renameTo(out)) { tmp.copyTo(out, overwrite = true); tmp.delete() }
    }

    suspend fun extractFrame(f: VideoFile, timeUs: Long = 2_000_000, maxWidth: Int = 320): ByteArray? = gate.withLock {
        withContext(Dispatchers.IO) { extractFrameJpeg(conn.client, f, timeUs, maxWidth) }
    }

    /** Petición "en crudo" para el diagnóstico: lee como máximo [maxBytes]. */
    suspend fun probe(
        pathQuery: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 64_000,
    ): ProbeResult = request(pathQuery, headers) { r ->
        val body = r.body?.byteStream()?.let { readUpTo(it, maxBytes) } ?: ByteArray(0)
        ProbeResult(r.code, r.headers, body)
    }
}
