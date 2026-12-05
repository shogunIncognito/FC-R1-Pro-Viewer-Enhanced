package com.r1proviewer.app.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.r1proviewer.app.AppViewModel
import com.r1proviewer.app.R
import com.r1proviewer.app.net.DayStat
import com.r1proviewer.app.net.recordingBytesPerSecond
import com.r1proviewer.app.net.recordingStats
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ES = Locale.forLanguageTag("es")
private val DAY_DETAIL_FMT = DateTimeFormatter.ofPattern("EEE d MMM", ES)
private val MONTH_FMT = DateTimeFormatter.ofPattern("MMMM yyyy", ES)

/** Color de las barras: ámbar validado contra el fondo de cada modo (prueba de contraste y luminosidad). */
private val BarDark = Color(0xFFC98A00)
private val BarLight = Color(0xFF8A5A00)

/** Horas/minutos legibles: "12 h 30 min", "45 min". */
private fun hm(sec: Long): String = when {
    sec >= 3600 -> "${sec / 3600} h ${(sec % 3600) / 60} min"
    else -> "${(sec + 30) / 60} min"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(vm: AppViewModel, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ui by vm.list.collectAsStateWithLifecycle()
    val files = ui.files.orEmpty()
    val stats = remember(files) { recordingStats(files, recentDayCount = 14) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Estadísticas") },
                navigationIcon = { IconButton(onClick = onBack) { AppIcon(R.drawable.ic_close, "Volver") } },
            )
        },
    ) { pad ->
        if (files.isEmpty()) {
            Column(Modifier.padding(pad)) {
                EmptyState(R.drawable.ic_bar_chart, "Aún no hay datos", "Conéctate al intercomunicador una vez para cargar la lista de grabaciones.")
            }
            return@Scaffold
        }
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            if (ui.offlineSince != null) {
                Text(
                    "Según la última lista guardada.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            // Cifras principales
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                StatTile(R.drawable.ic_access_time, "Tiempo grabado", hm(stats.totalSeconds), Modifier.weight(1f))
                StatTile(R.drawable.ic_calendar_month, "Días con grabación", "${stats.daysRecorded}", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                StatTile(
                    R.drawable.ic_two_wheeler, "Viaje más largo",
                    stats.longestTrip?.let { hm(it.durationSec) } ?: "—", Modifier.weight(1f),
                    sub = stats.longestTrip?.start?.format(DAY_DETAIL_FMT),
                )
                StatTile(R.drawable.ic_speed, "Promedio por día", hm(stats.avgSecondsPerDay), Modifier.weight(1f))
            }

            DailyChartCard(stats.recentDays)

            // Memoria del intercomunicador
            SectionCard("Memoria del intercomunicador", R.drawable.ic_sd_storage) {
                val used = stats.totalBytes
                val free = ui.freeBytes
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    if (free != null) {
                        LinearProgressIndicator(
                            progress = { (used.toFloat() / (used + free)).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    val mins = free?.let { f -> recordingBytesPerSecond(files)?.let { f / it / 60 } }
                    Text(
                        "Videos: ${formatSize(used)}" + (free?.let { " · Libre: ${formatSize(it)}" } ?: "") +
                            (mins?.let { " (≈ $it min de grabación)" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            // Por mes
            SectionCard("Por mes", R.drawable.ic_calendar_month) {
                stats.months.forEachIndexed { i, m ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(m.month.format(MONTH_FMT).replaceFirstChar { it.titlecase(ES) }, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Text(
                            "${hm(m.seconds)} · ${m.days} días · ${formatSize(m.bytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(@DrawableRes icon: Int, label: String, value: String, modifier: Modifier, sub: String? = null) {
    Card(
        modifier.padding(4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Spacer(Modifier.height(6.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
            sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/**
 * Minutos grabados por día (últimos 14 días hasta el último día grabado).
 * Una sola serie → sin leyenda (el título la nombra). Tocar una barra muestra el detalle;
 * también hay vista de tabla.
 */
@Composable
private fun DailyChartCard(days: List<DayStat>) {
    var selected by remember(days) { mutableStateOf<Int?>(null) }
    var asTable by remember { mutableStateOf(false) }
    SectionCard("Minutos grabados por día", R.drawable.ic_bar_chart) {
        // Línea de detalle (tooltip): siempre en tinta de texto, nunca en el color de la serie.
        val detail = selected?.let { days.getOrNull(it) }?.let { d ->
            "${d.day.format(DAY_DETAIL_FMT).replaceFirstChar { it.titlecase(ES) }} · ${hm(d.seconds)}" +
                if (d.trips > 0) " · ${d.trips} viaje(s) · ${formatSize(d.bytes)}" else ""
        } ?: "Toca una barra para ver el detalle"
        Text(
            detail,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (asTable) {
            days.reversed().forEach { d ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(d.day.format(DAY_DETAIL_FMT).replaceFirstChar { it.titlecase(ES) }, Modifier.weight(1f))
                    Text(if (d.seconds > 0) "${hm(d.seconds)} · ${d.trips} viaje(s)" else "—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            BarChart(days, selected, onSelect = { selected = if (selected == it) null else it })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { asTable = !asTable }) { Text(if (asTable) "Ver gráfico" else "Ver como tabla") }
        }
    }
}

@Composable
private fun BarChart(days: List<DayStat>, selected: Int?, onSelect: (Int) -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val barColor = if (dark) BarDark else BarLight
    val grid = MaterialTheme.colorScheme.outlineVariant
    val axis = MaterialTheme.colorScheme.outline
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val inkStrong = MaterialTheme.colorScheme.onSurface
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.sp, color = ink)
    val density = LocalDensity.current

    val maxMin = (days.maxOfOrNull { it.seconds } ?: 0) / 60f
    // Marcas "redondas" para el eje: 3-4 líneas como máximo.
    val step = listOf(5, 10, 15, 30, 60, 120, 240).firstOrNull { maxMin / it <= 4 } ?: 480
    val top = (kotlin.math.ceil(maxMin / step).toInt().coerceAtLeast(1)) * step

    // Las barras crecen al aparecer.
    val grow = remember(days) { Animatable(0f) }
    LaunchedEffect(days) { grow.animateTo(1f, tween(600)) }

    Canvas(
        Modifier.fillMaxWidth().height(190.dp).padding(start = 8.dp, end = 16.dp, top = 8.dp)
            .pointerInput(days) {
                detectTapGestures { o ->
                    val left = with(density) { 34.dp.toPx() }
                    val slot = (size.width - left) / days.size
                    val i = ((o.x - left) / slot).toInt()
                    if (i in days.indices) onSelect(i)
                }
            },
    ) {
        val left = 34.dp.toPx()
        val bottom = size.height - 18.dp.toPx()
        val plotH = bottom - 4.dp.toPx()
        val slot = (size.width - left) / days.size
        val barW = (slot * 0.62f).coerceAtMost(22.dp.toPx())

        // Rejilla recesiva + etiquetas del eje Y (en tinta de texto)
        var v = 0
        while (v <= top) {
            val y = bottom - plotH * v / top
            if (v > 0) drawLine(grid, Offset(left, y), Offset(size.width, y), 1.dp.toPx())
            drawLabel(measurer, if (v >= 60 && v % 60 == 0) "${v / 60} h" else "$v", labelStyle, Offset(0f, y - 7.dp.toPx()))
            v += step
        }
        // Línea base
        drawLine(axis, Offset(left, bottom), Offset(size.width, bottom), 1.dp.toPx())

        val maxIdx = days.indices.maxByOrNull { days[it].seconds }
        days.forEachIndexed { i, d ->
            val cx = left + slot * i + slot / 2
            if (d.seconds > 0) {
                val h = (plotH * (d.seconds / 60f) / top * grow.value).coerceAtLeast(2.dp.toPx())
                val color = if (selected == null || selected == i) barColor else barColor.copy(alpha = 0.35f)
                // Extremo superior redondeado (4 dp), anclado a la línea base.
                val r = 4.dp.toPx().coerceAtMost(barW / 2)
                val path = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = cx - barW / 2, top = bottom - h, right = cx + barW / 2, bottom = bottom,
                            topLeftCornerRadius = CornerRadius(r), topRightCornerRadius = CornerRadius(r),
                        ),
                    )
                }
                drawPath(path, color)
                if (selected == i) drawPath(path, inkStrong, style = Stroke(1.5.dp.toPx()))
                // Etiqueta directa solo en la barra más alta (o la elegida).
                if ((selected == null && i == maxIdx) || selected == i) {
                    val txt = hm(d.seconds)
                    val m = measurer.measure(txt, labelStyle.copy(color = inkStrong, fontWeight = FontWeight.Medium))
                    drawText(m, topLeft = Offset((cx - m.size.width / 2f).coerceIn(left, size.width - m.size.width), bottom - h - m.size.height - 2.dp.toPx()))
                }
            }
            // Eje X: número de día, uno sí y uno no para que no se amontonen.
            if (i % 2 == days.size % 2 || i == days.lastIndex) {
                val m = measurer.measure("${d.day.dayOfMonth}", labelStyle)
                drawText(m, topLeft = Offset(cx - m.size.width / 2f, bottom + 4.dp.toPx()))
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLabel(m: TextMeasurer, text: String, style: TextStyle, at: Offset) {
    drawText(m.measure(text, style), topLeft = at)
}
