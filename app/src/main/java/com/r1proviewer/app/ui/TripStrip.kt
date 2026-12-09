package com.r1proviewer.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.r1proviewer.app.Thumbnails
import com.r1proviewer.app.net.Trip
import java.time.format.DateTimeFormatter

private val HM = DateTimeFormatter.ofPattern("HH:mm")

/**
 * Tira de miniaturas del viaje (una por minuto) para encontrar un momento concreto
 * en recorridos largos: se recorre con el dedo y al tocar una escena se salta ahí.
 */
@Composable
fun TripStrip(trip: Trip, globalPosMs: Long, thumbs: Thumbnails, marks: Set<Int> = emptySet(), onSeek: (Long) -> Unit) {
    val minutes = ((trip.durationSec + 59) / 60).toInt().coerceAtLeast(1)
    val currentMin = (globalPosMs / 60_000).toInt().coerceIn(0, minutes - 1)
    val state = rememberLazyListState()

    // Mantiene visible el minuto que se está reproduciendo (sin pelear si el usuario está desplazando).
    LaunchedEffect(currentMin) {
        if (!state.isScrollInProgress) state.animateScrollToItem((currentMin - 1).coerceAtLeast(0))
    }

    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        val start = trip.start?.format(HM) ?: "--:--"
        val end = trip.end?.format(HM) ?: "--:--"
        androidx.compose.foundation.layout.Row(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(com.r1proviewer.app.R.drawable.ic_two_wheeler, null, Modifier.size(16.dp), tint = Amber)
            Text(
                "  Viaje $start – $end · ${formatDuration(trip.durationSec)} · ${trip.files.size} trozo(s) · " +
                    "${fmtClock(globalPosMs)} / ${fmtClock(trip.durationSec * 1000)}",
                color = Color(0xFFE0E0E0),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = 8.dp)) {
            items(minutes) { m ->
                val ms = m * 60_000L + 5_000L // unos segundos dentro del minuto (evita cortes negros)
                val (ci, pos) = trip.locate(ms)
                val file = trip.files[ci]
                var img by remember(file.name, pos / 1000) { mutableStateOf(thumbs.cachedFrame(file, pos)) }
                LaunchedEffect(file.name, pos / 1000) { if (img == null) img = thumbs.frameAt(file, pos) }
                val selected = m == currentMin
                Column(
                    Modifier.padding(horizontal = 3.dp).clickable { onSeek(m * 60_000L) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF263238))
                            .then(if (selected) Modifier.border(BorderStroke(2.dp, Color(0xFFFFC107)), RoundedCornerShape(4.dp)) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        img?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        if (m in marks) Box(Modifier.align(Alignment.TopEnd).padding(2.dp)) {
                            AppIcon(com.r1proviewer.app.R.drawable.ic_star, "Favorito", Modifier.size(16.dp), tint = Amber)
                        }
                    }
                    val clock = trip.start?.plusMinutes(m.toLong())?.format(HM) ?: fmtClock(m * 60_000L)
                    Text(
                        clock,
                        color = if (selected) Color(0xFFFFC107) else Color(0xFFBDBDBD),
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

fun fmtClock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
