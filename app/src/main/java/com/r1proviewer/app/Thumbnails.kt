package com.r1proviewer.app

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.r1proviewer.app.net.NovatekApi
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.friendlyError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Miniaturas con caché en memoria + disco. Se piden de una en una (ver NovatekApi.gate).
 * 1º intenta cmd=4001 (miniatura del firmware); si no funciona, saca un fotograma del video.
 */
class Thumbnails(private val api: NovatekApi, cacheDir: File, private val online: () -> Boolean) {
    private val mem = LruCache<String, ImageBitmap>(150)
    private val failed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val disk = File(cacheDir, "thumbs").apply { mkdirs() }

    /**
     * null = sin probar; false = el firmware no da miniaturas con 4001 → no insistir.
     * Confirmado en el R1 Pro (firmware R1_ProV1.1_20231011): 4001 responde Status -3,
     * así que se va directo al fotograma del video.
     */
    @Volatile private var cmd4001Works: Boolean? = false
    @Volatile var lastError: String? = null
        private set

    fun cached(f: VideoFile): ImageBitmap? = mem.get(f.name)

    suspend fun load(f: VideoFile): ImageBitmap? {
        mem.get(f.name)?.let { return it }
        if (f.name in failed) return null
        val file = File(disk, f.name + ".jpg")
        var bytes = withContext(Dispatchers.IO) { if (file.exists()) file.readBytes() else null }
        // Sin conexión solo sirven las guardadas en disco (sin marcarla como fallida: se reintenta al conectar).
        if (bytes == null && !online()) return null
        if (bytes == null) {
            // Mientras se descarga un video, las miniaturas nuevas esperan para no restarle velocidad.
            com.r1proviewer.app.download.Downloads.awaitIdle()
            bytes = fetch(f)
            if (bytes != null) withContext(Dispatchers.IO) { runCatching { file.writeBytes(bytes) } }
        }
        val bmp = bytes?.let { b ->
            withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
        }
        if (bmp == null) failed += f.name else mem.put(f.name, bmp)
        return bmp
    }

    private suspend fun fetch(f: VideoFile): ByteArray? {
        if (cmd4001Works != false) {
            try {
                val b = api.thumbnail(f)
                if (b != null) {
                    cmd4001Works = true; return b
                }
                if (cmd4001Works == null) cmd4001Works = false
                lastError = "cmd 4001 no devolvió un JPEG"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = "cmd 4001: ${friendlyError(e)}"
            }
        }
        return try {
            api.extractFrame(f)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = "fotograma: ${e.javaClass.simpleName}: ${e.message}"
            null
        }
    }

    // ---------------------------------------------------------- fotogramas en cualquier minuto

    private val frames = LruCache<String, ImageBitmap>(240)

    fun cachedFrame(f: VideoFile, ms: Long): ImageBitmap? = frames.get("${f.name}@${ms / 1000}")

    /** Fotograma pequeño del segundo [ms] del video (para la tira del viaje y el editor de clips). */
    suspend fun frameAt(f: VideoFile, ms: Long): ImageBitmap? {
        val key = "${f.name}@${ms / 1000}"
        frames.get(key)?.let { return it }
        val bytes = try {
            api.extractFrame(f, ms * 1000, maxWidth = 200)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return null
        val bmp = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
        if (bmp != null) frames.put(key, bmp)
        return bmp
    }

    /** Miniatura de una FOTO: EXIF por Range; si no trae, se decodifica la foto reducida. */
    suspend fun loadPhoto(f: VideoFile, photoFile: suspend (VideoFile) -> File?): ImageBitmap? {
        mem.get(f.name)?.let { return it }
        if (f.name in failed) return null
        val file = File(disk, f.name + ".jpg")
        var bytes = withContext(Dispatchers.IO) { if (file.exists()) file.readBytes() else null }
        if (bytes == null && !online()) return null
        if (bytes == null) {
            com.r1proviewer.app.download.Downloads.awaitIdle()
            bytes = try { api.photoExifThumb(f) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            if (bytes == null) {
                // Sin miniatura EXIF: foto completa, reducida a ~320 px.
                val full = try { photoFile(f) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                bytes = full?.let { pf ->
                    withContext(Dispatchers.Default) {
                        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(pf.absolutePath, o)
                        var sample = 1
                        while (o.outWidth / (sample * 2) >= 320) sample *= 2
                        BitmapFactory.decodeFile(pf.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })?.let { b ->
                            java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
                        }
                    }
                }
            }
            if (bytes != null) withContext(Dispatchers.IO) { runCatching { file.writeBytes(bytes) } }
        }
        val bmp = bytes?.let { b -> withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() } }
        if (bmp == null) failed += f.name else mem.put(f.name, bmp)
        return bmp
    }

    /** Borra todas las miniaturas guardadas (memoria y disco). */
    fun clearAll() {
        mem.evictAll()
        frames.evictAll()
        failed.clear()
        disk.listFiles()?.forEach { it.delete() }
    }

    /** Al refrescar la lista se reintentan las que fallaron. */
    fun reset() {
        failed.clear()
    }
}
