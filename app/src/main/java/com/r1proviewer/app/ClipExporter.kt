package com.r1proviewer.app

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.r1proviewer.app.net.VideoFile
import java.io.File

/**
 * Recorta un tramo del video directamente desde el intercomunicador (sin bajar el archivo completo)
 * y lo re-codifica a 1080p H.264, tamaño razonable para WhatsApp/Telegram.
 * La red: el proceso está vinculado al Wi-Fi del intercomunicador (bindProcessToNetwork).
 * Debe usarse desde el hilo principal.
 */
@UnstableApi
class ClipExporter(private val context: Context) {
    private var current: Transformer? = null

    fun start(
        f: VideoFile,
        startMs: Long,
        endMs: Long,
        out: File,
        onDone: (File) -> Unit,
        onError: (String) -> Unit,
    ): Transformer {
        current?.cancel()
        out.delete()
        val item = MediaItem.Builder()
            .setUri(f.url)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .setEndPositionMs(endMs)
                    .build(),
            )
            .build()
        val edited = EditedMediaItem.Builder(item)
            .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(1080))))
            .build()
        val t = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    current = null
                    onDone(out)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    current = null
                    out.delete()
                    onError("${exportException.errorCodeName}: ${exportException.cause?.message ?: exportException.message}")
                }
            })
            .build()
        current = t
        t.start(edited, out.absolutePath)
        return t
    }

    fun cancel() {
        current?.cancel()
        current = null
    }
}
