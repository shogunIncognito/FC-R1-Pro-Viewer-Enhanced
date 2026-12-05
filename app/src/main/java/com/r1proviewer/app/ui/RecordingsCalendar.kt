package com.r1proviewer.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.r1proviewer.app.net.VideoFile
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ES = Locale.forLanguageTag("es")
private val MONTH_FMT = DateTimeFormatter.ofPattern("MMMM 'de' yyyy", ES)

/**
 * Calendario mensual que resalta los días con grabaciones (círculo + número de videos).
 * Los días sin grabaciones no se pueden elegir.
 */
@Composable
fun RecordingsCalendarDialog(
    files: List<VideoFile>,
    selected: LocalDate?,
    onPick: (LocalDate) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val byDay = remember(files) { files.filter { it.day != null }.groupBy { it.day!! } }
    val months = remember(byDay) { byDay.keys.map { YearMonth.from(it) }.distinct().sorted() }
    var month by remember {
        mutableStateOf(selected?.let { YearMonth.from(it) } ?: months.lastOrNull() ?: YearMonth.now())
    }
    val monthDays = byDay.filterKeys { YearMonth.from(it) == month }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = null,
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val prev = months.lastOrNull { it < month }
                    val next = months.firstOrNull { it > month }
                    // Las flechas saltan directo al mes anterior/siguiente que TENGA grabaciones.
                    IconButton(onClick = { prev?.let { month = it } }, enabled = prev != null) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Mes anterior con grabaciones")
                    }
                    Text(
                        month.format(MONTH_FMT).replaceFirstChar { it.titlecase(ES) },
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { next?.let { month = it } }, enabled = next != null) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Mes siguiente con grabaciones")
                    }
                }
                Text(
                    "${monthDays.size} día(s) con grabaciones · ${monthDays.values.sumOf { it.size }} videos",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    textAlign = TextAlign.Center,
                )
                Row(Modifier.fillMaxWidth()) {
                    listOf("L", "M", "M", "J", "V", "S", "D").forEach {
                        Text(
                            it, Modifier.weight(1f), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                val first = month.atDay(1)
                val offset = first.dayOfWeek.value - 1 // lunes = 0
                val cells = offset + month.lengthOfMonth()
                val rows = (cells + 6) / 7
                for (r in 0 until rows) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        for (c in 0 until 7) {
                            val dayNum = r * 7 + c - offset + 1
                            Box(Modifier.weight(1f).aspectRatio(1f).padding(2.dp), contentAlignment = Alignment.Center) {
                                if (dayNum in 1..month.lengthOfMonth()) {
                                    val date = month.atDay(dayNum)
                                    DayCell(date, monthDays[date]?.size ?: 0, date == selected, date == LocalDate.now()) {
                                        onPick(date)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } },
        dismissButton = if (selected != null) {
            { TextButton(onClick = onClear) { Text("Ver todos los días") } }
        } else null,
    )
}

@Composable
private fun DayCell(date: LocalDate, count: Int, isSelected: Boolean, isToday: Boolean, onClick: () -> Unit) {
    val has = count > 0
    val bg = when {
        isSelected -> MaterialTheme.colorScheme.primary
        has -> MaterialTheme.colorScheme.primaryContainer
        else -> Color.Transparent
    }
    val fg = when {
        isSelected -> MaterialTheme.colorScheme.onPrimary
        has -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape).background(bg)
            .clickable(enabled = has, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                date.dayOfMonth.toString(),
                color = fg,
                fontWeight = if (has || isToday) FontWeight.Bold else FontWeight.Normal,
                fontSize = 14.sp,
            )
            if (has) Text("$count", color = fg, fontSize = 9.sp, lineHeight = 9.sp)
        }
    }
}
