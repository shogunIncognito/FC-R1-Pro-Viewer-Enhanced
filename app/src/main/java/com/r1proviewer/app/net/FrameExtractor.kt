package com.r1proviewer.app.net

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.util.LruCache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Caché global de bloques descargados (24 MB). Así el índice "moov" de un video se baja
 * una sola vez y los siguientes fotogramas del mismo archivo salen mucho más rápido.
 */
private object BlockCache : LruCache<String, ByteArray>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ByteArray) = value.size
}

/**
 * Lee un archivo remoto por bloques con cabecera Range (✅ el R1 Pro responde 206), para que
 * MediaMetadataRetriever saque fotogramas sin descargar el video completo.
 * [maxBytes] limita lo que se descarga por extracción (protege al intercomunicador).
 */
private class HttpRangeDataSource(
    private val client: OkHttpClient,
    private val url: String,
    private val length: Long,
    private val maxBytes: Long,
) : MediaDataSource() {
    private val blockSize = 128 * 1024
    private var downloaded = 0L

    override fun getSize(): Long = length

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= length || size <= 0) return -1
        var pos = position
        var off = offset
        var remaining = minOf(size.toLong(), length - position).toInt()
        var total = 0
        while (remaining > 0) {
            val idx = pos / blockSize
            val key = "$url#$idx"
            val block = BlockCache.get(key) ?: fetch(idx).also { BlockCache.put(key, it) }
            val inBlock = (pos - idx * blockSize).toInt()
            if (inBlock >= block.size) break
            val n = minOf(remaining, block.size - inBlock)
            System.arraycopy(block, inBlock, buffer, off, n)
            pos += n; off += n; remaining -= n; total += n
        }
        return if (total == 0) -1 else total
    }

    private fun fetch(idx: Long): ByteArray {
        val start = idx * blockSize
        val end = minOf(start + blockSize, length) - 1
        if (downloaded + (end - start + 1) > maxBytes) throw IOException("límite de descarga para fotograma superado")
        val req = Request.Builder().url(url).header("Range", "bytes=$start-$end").build()
        client.newCall(req).execute().use { r ->
            if (r.code != 206) throw IOException("el servidor no soporta Range (HTTP ${r.code})")
            val bytes = readUpTo(r.body!!.byteStream(), (end - start + 1).toInt())
            downloaded += bytes.size
            return bytes
        }
    }

    override fun close() = Unit
}

/** Saca el fotograma clave más cercano a [timeUs] del video remoto, como JPEG de [maxWidth] px. Bloqueante. */
fun extractFrameJpeg(client: OkHttpClient, f: VideoFile, timeUs: Long = 2_000_000, maxWidth: Int = 320): ByteArray? {
    val src = HttpRangeDataSource(client, f.url, f.size, maxBytes = 16L * 1024 * 1024)
    val mmr = MediaMetadataRetriever()
    try {
        mmr.setDataSource(src)
        val frame = mmr.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val scaled = if (frame.width > maxWidth)
            Bitmap.createScaledBitmap(frame, maxWidth, frame.height * maxWidth / frame.width, true)
        else frame
        return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    } finally {
        runCatching { mmr.release() }
        src.close()
    }
}
