package com.r1proviewer.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

enum class ClipHandle { START, END, BODY }

private val Accent = Color(0xFFFFC107)

/**
 * Línea de tiempo tipo CapCut:
 *  - arrastrar la manija izquierda/derecha mueve inicio/fin,
 *  - arrastrar el tramo amarillo lo desplaza completo,
 *  - tocar fuera mueve el cabezal de reproducción.
 * [onDrag] se llama continuamente (para previsualizar); [onDragEnd] al soltar.
 */
@Composable
fun ClipTimeline(
    durationMs: Long,
    startMs: Long,
    endMs: Long,
    positionMs: Long,
    maxLengthMs: Long,
    onChange: (start: Long, end: Long, moved: ClipHandle) -> Unit,
    onDragEnd: (ClipHandle) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** Miniaturas repartidas a lo largo de la línea (pueden ser null mientras cargan). */
    thumbs: List<ImageBitmap?> = emptyList(),
) {
    val density = LocalDensity.current
    val handleW = with(density) { 14.dp.toPx() }
    val hitSlop = with(density) { 28.dp.toPx() }
    val minLen = 1_000L
    val dur = durationMs.coerceAtLeast(1)

    val start by rememberUpdatedState(startMs)
    val end by rememberUpdatedState(endMs)
    var active by remember { mutableStateOf<ClipHandle?>(null) }
    var grabOffsetMs by remember { mutableStateOf(0L) }

    Canvas(
        modifier.fillMaxWidth().height(72.dp)
            .pointerInput(dur) {
                val trackW = size.width - 2 * handleW
                fun xToMs(x: Float) = (((x - handleW) / trackW) * dur).toLong().coerceIn(0, dur)
                fun msToX(ms: Long) = handleW + ms.toFloat() / dur * trackW
                detectDragGestures(
                    onDragStart = { o ->
                        val sx = msToX(start) - handleW / 2
                        val ex = msToX(end) + handleW / 2
                        active = when {
                            kotlin.math.abs(o.x - sx) <= hitSlop && kotlin.math.abs(o.x - sx) <= kotlin.math.abs(o.x - ex) -> ClipHandle.START
                            kotlin.math.abs(o.x - ex) <= hitSlop -> ClipHandle.END
                            o.x in sx..ex -> ClipHandle.BODY.also { grabOffsetMs = xToMs(o.x) - start }
                            else -> null
                        }
                    },
                    onDrag = { change, _ ->
                        val h = active ?: return@detectDragGestures
                        change.consume()
                        val ms = xToMs(change.position.x)
                        when (h) {
                            ClipHandle.START -> {
                                val s = ms.coerceIn(maxOf(0, end - maxLengthMs), end - minLen)
                                onChange(s, end, h)
                            }
                            ClipHandle.END -> {
                                val e = ms.coerceIn(start + minLen, minOf(dur, start + maxLengthMs))
                                onChange(start, e, h)
                            }
                            ClipHandle.BODY -> {
                                val len = end - start
                                val s = (ms - grabOffsetMs).coerceIn(0, dur - len)
                                onChange(s, s + len, h)
                            }
                        }
                    },
                    onDragEnd = { active?.let(onDragEnd); active = null },
                    onDragCancel = { active?.let(onDragEnd); active = null },
                )
            }
            .pointerInput(dur) {
                val trackW = size.width - 2 * handleW
                detectTapGestures { o -> onSeek((((o.x - handleW) / trackW) * dur).toLong().coerceIn(0, dur)) }
            },
    ) {
        val trackW = size.width - 2 * handleW
        fun msToX(ms: Long) = handleW + ms.toFloat() / dur * trackW
        val top = 8.dp.toPx()
        val h = size.height - 2 * top
        val sx = msToX(startMs)
        val ex = msToX(endMs)

        // Pista completa
        drawRoundRect(Color(0xFF3A3A3A), Offset(handleW, top), Size(trackW, h), CornerRadius(6.dp.toPx()))
        // Miniaturas de fondo (recortadas al centro para llenar cada casilla)
        if (thumbs.isNotEmpty()) {
            val slotW = trackW / thumbs.size
            thumbs.forEachIndexed { i, img ->
                if (img == null) return@forEachIndexed
                val slotAspect = slotW / h
                val imgAspect = img.width.toFloat() / img.height
                val (srcW, srcH) = if (imgAspect > slotAspect) (img.height * slotAspect).toInt() to img.height
                else img.width to (img.width / slotAspect).toInt()
                drawImage(
                    img,
                    srcOffset = IntOffset((img.width - srcW) / 2, (img.height - srcH) / 2),
                    srcSize = IntSize(srcW, srcH),
                    dstOffset = IntOffset((handleW + i * slotW).toInt(), top.toInt()),
                    dstSize = IntSize(slotW.toInt() + 1, h.toInt()),
                )
            }
        }
        // Fuera del tramo: oscurecido. Dentro: claro con borde amarillo.
        drawRect(Color.Black.copy(alpha = 0.55f), Offset(handleW, top), Size(sx - handleW, h))
        drawRect(Color.Black.copy(alpha = 0.55f), Offset(ex, top), Size(handleW + trackW - ex, h))
        if (thumbs.isEmpty()) drawRect(Accent.copy(alpha = 0.28f), Offset(sx, top), Size(ex - sx, h))
        drawRect(Accent, Offset(sx, top), Size(ex - sx, h), style = Stroke(3.dp.toPx()))
        // Manijas
        val r = CornerRadius(4.dp.toPx())
        drawRoundRect(Accent, Offset(sx - handleW, top - 2.dp.toPx()), Size(handleW, h + 4.dp.toPx()), r)
        drawRoundRect(Accent, Offset(ex, top - 2.dp.toPx()), Size(handleW, h + 4.dp.toPx()), r)
        val grip = Color(0xFF5D4300)
        drawLine(grip, Offset(sx - handleW / 2, top + h * 0.3f), Offset(sx - handleW / 2, top + h * 0.7f), 2.dp.toPx())
        drawLine(grip, Offset(ex + handleW / 2, top + h * 0.3f), Offset(ex + handleW / 2, top + h * 0.7f), 2.dp.toPx())
        // Cabezal de reproducción
        val px = msToX(positionMs.coerceIn(0, dur))
        drawLine(Color.White, Offset(px, 0f), Offset(px, size.height), 2.dp.toPx())
        drawCircle(Color.White, 4.dp.toPx(), Offset(px, 3.dp.toPx()))
    }
}
