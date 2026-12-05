package com.r1proviewer.app.net

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Lee un archivo remoto por bloques con cabecera Range, para que MediaMetadataRetriever
 * pueda sacar un fotograma sin descargar el video completo (~760 MB).
 * [maxBytes] limita lo que se descarga en total (protege al intercomunicador).
 */
private class HttpRangeDataSource(
    private val client: OkHttpClient,
    private val url: String,
    private val length: Long,
    private val maxBytes: Long,
) : MediaDataSource() {
    private val blockSize = 128 * 1024
    private val blocks = object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?) = size > 16
    }
    var downloaded = 0L
        private set

    override fun getSize(): Long = length

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= length || size <= 0) return -1
        var pos = position
        var off = offset
        var remaining = minOf(size.toLong(), length - position).toInt()
        var total = 0
        while (remaining > 0) {
            val idx = pos / blockSize
            val block = blocks[idx] ?: fetch(idx).also { blocks[idx] = it }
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
        if (downloaded + (end - start + 1) > maxBytes) throw IOException("límite de descarga para miniatura superado")
        val req = Request.Builder().url(url).header("Range", "bytes=$start-$end").build()
        client.newCall(req).execute().use { r ->
            if (r.code != 206) throw IOException("el servidor no soporta Range (HTTP ${r.code})")
            val bytes = readUpTo(r.body!!.byteStream(), (end - start + 1).toInt())
            downloaded += bytes.size
            return bytes
        }
    }

    override fun close() = blocks.clear()
}

/** Saca un fotograma (~2 s) del video remoto y lo devuelve como JPEG pequeño. Bloqueante. */
fun extractFrameJpeg(client: OkHttpClient, f: VideoFile, maxWidth: Int = 320): ByteArray? {
    val src = HttpRangeDataSource(client, f.url, f.size, maxBytes = 16L * 1024 * 1024)
    val mmr = MediaMetadataRetriever()
    try {
        mmr.setDataSource(src)
        val frame = mmr.getFrameAtTime(2_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val scaled = if (frame.width > maxWidth)
            Bitmap.createScaledBitmap(frame, maxWidth, frame.height * maxWidth / frame.width, true)
        else frame
        return ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    } finally {
        runCatching { mmr.release() }
        src.close()
    }
}
