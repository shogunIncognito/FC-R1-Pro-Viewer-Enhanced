package com.r1proviewer.app

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.r1proviewer.app.net.VideoFile
import java.io.File

enum class ClipQuality(val label: String, val help: String) {
    ORIGINAL("Original", "Máxima calidad, misma resolución del video. Más pesado."),
    P1080("1080p", "Buena calidad, tamaño medio."),
    P720("Liviano (720p)", "Ideal para WhatsApp: pesa mucho menos."),
}

/** Tramo de un trozo: [startMs, endMs) dentro de [file]. Un clip puede tener varios (cruza trozos). */
data class ClipSegment(val file: VideoFile, val startMs: Long, val endMs: Long)

/**
 * Recorta tramos directamente desde el intercomunicador (solo baja lo necesario, gracias a Range)
 * y los une en un MP4. La red: el proceso está vinculado al Wi-Fi del intercomunicador.
 * Debe usarse desde el hilo principal.
 */
@UnstableApi
class ClipExporter(private val context: Context) {
    private var current: Transformer? = null

    fun start(
        segments: List<ClipSegment>,
        quality: ClipQuality,
        out: File,
        onDone: (File) -> Unit,
        onError: (String) -> Unit,
    ): Transformer {
        current?.cancel()
        out.delete()
        val effects = when (quality) {
            ClipQuality.ORIGINAL -> Effects.EMPTY
            ClipQuality.P1080 -> Effects(emptyList(), listOf(Presentation.createForHeight(1080)))
            ClipQuality.P720 -> Effects(emptyList(), listOf(Presentation.createForHeight(720)))
        }
        val items = segments.map { s ->
            val item = MediaItem.Builder()
                .setUri(s.file.url)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(s.startMs)
                        .setEndPositionMs(s.endMs)
                        .build(),
                )
                .build()
            EditedMediaItem.Builder(item).setEffects(effects).build()
        }
        val composition = Composition.Builder(EditedMediaItemSequence(items)).build()
        val builder = Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264)
        if (quality == ClipQuality.P720) {
            builder.setEncoderFactory(
                DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(3_000_000).build())
                    .build(),
            )
        }
        val t = builder.addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                current = null
                onDone(out)
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                current = null
                out.delete()
                onError("${exportException.errorCodeName}: ${exportException.cause?.message ?: exportException.message}")
            }
        }).build()
        current = t
        t.start(composition, out.absolutePath)
        return t
    }

    fun cancel() {
        current?.cancel()
        current = null
    }
}
