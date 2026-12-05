package com.r1proviewer.app.net

import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth

/** Tramo de un trozo: [startMs, endMs) dentro de [file]. Un clip puede tener varios (cruza trozos). */
data class ClipSegment(val file: VideoFile, val startMs: Long, val endMs: Long)

/** Divide un tramo GLOBAL del viaje [startMs, endMs) en pedazos por trozo. Ignora pedazos < 200 ms. */
fun Trip.segments(startMs: Long, endMs: Long): List<ClipSegment> = files.mapIndexedNotNull { i, f ->
    val off = offsetsSec[i] * 1000
    val s = maxOf(startMs, off)
    val e = minOf(endMs, off + f.durationSec * 1000)
    if (e - s >= 200) ClipSegment(f, s - off, e - off) else null
}

/**
 * Duración real de los trozos deducida de los videos: diferencia entre inicios de archivos
 * consecutivos que forman una grabación continua. Devuelve minutos (el valor más frecuente).
 */
fun inferChunkMinutes(files: List<VideoFile>): Int? {
    val sorted = files.filter { it.start != null }.sortedBy { it.start }
    val gaps = sorted.zipWithNext().mapNotNull { (a, b) ->
        val gap = Duration.between(a.start, b.start).seconds
        // Continuo: el siguiente empieza justo cuando termina el anterior (± 5 s).
        if (!a.durationIsEstimate && kotlin.math.abs(gap - a.durationSec) <= 5 && gap in 50..3700)
            ((gap + 30) / 60).toInt() else null
    }
    return gaps.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
}

/** Bytes por segundo de grabación, promediando los videos con duración real conocida. */
fun recordingBytesPerSecond(files: List<VideoFile>): Long? {
    val real = files.filter { !it.durationIsEstimate && it.durationSec > 30 }
    val secs = real.sumOf { it.durationSec }
    return if (secs > 0) (real.sumOf { it.size } / secs).takeIf { it > 0 } else null
}

/** cmd 3019 devuelve un NIVEL (estándar Novatek), no un porcentaje. */
fun batteryLabel(v: String?): String = when (v) {
    null -> "—"
    "0" -> "Llena"
    "1" -> "Media"
    "2" -> "Baja"
    "3" -> "Casi vacía"
    "4" -> "Agotada"
    "5" -> "Cargando"
    else -> "Nivel $v"
}

// ------------------------------------------------------------------ Estadísticas

data class DayStat(val day: LocalDate, val seconds: Long, val trips: Int, val bytes: Long)
data class MonthStat(val month: YearMonth, val seconds: Long, val days: Int, val bytes: Long)

data class RecordingStats(
    val totalSeconds: Long,
    val totalBytes: Long,
    val daysRecorded: Int,
    val longestTrip: Trip?,
    val avgSecondsPerDay: Long,
    /** Días consecutivos (incluye los que no tienen grabación, con 0) hasta el último día grabado. */
    val recentDays: List<DayStat>,
    val months: List<MonthStat>,
)

/** Resumen de grabaciones. [recentDayCount] = cuántos días mostrar en el gráfico. */
fun recordingStats(files: List<VideoFile>, recentDayCount: Int = 14): RecordingStats {
    val dated = files.filter { it.day != null }
    val trips = groupTrips(dated)
    val byDay = dated.groupBy { it.day!! }
    val tripsByDay = trips.groupBy { it.first.day }
    val lastDay = byDay.keys.maxOrNull()
    val recent = if (lastDay == null) emptyList() else (recentDayCount - 1 downTo 0).map { back ->
        val d = lastDay.minusDays(back.toLong())
        val fs = byDay[d].orEmpty()
        DayStat(d, fs.sumOf { it.durationSec }, tripsByDay[d]?.size ?: 0, fs.sumOf { it.size })
    }
    val months = byDay.entries.groupBy { YearMonth.from(it.key) }.map { (m, days) ->
        val fs = days.flatMap { it.value }
        MonthStat(m, fs.sumOf { it.durationSec }, days.size, fs.sumOf { it.size })
    }.sortedByDescending { it.month }
    val total = dated.sumOf { it.durationSec }
    return RecordingStats(
        totalSeconds = total,
        totalBytes = files.sumOf { it.size },
        daysRecorded = byDay.size,
        longestTrip = trips.maxByOrNull { it.durationSec },
        avgSecondsPerDay = if (byDay.isEmpty()) 0 else total / byDay.size,
        recentDays = recent,
        months = months,
    )
}

// ------------------------------------------------------------------ Catálogo guardado

/** Lista guardada para verla sin conexión. */
data class SavedCatalog(val files: List<VideoFile>, val savedAtMillis: Long, val freeBytes: Long?)

/** Formato de texto simple: 1ª línea cabecera, luego un archivo por línea separado por tabuladores. */
fun encodeCatalog(c: SavedCatalog): String = buildString {
    append("#R1CAT1\t").append(c.savedAtMillis).append('\t').append(c.freeBytes ?: -1).append('\n')
    c.files.forEach { f ->
        append(f.name).append('\t').append(f.fpath).append('\t').append(f.size).append('\t')
            .append(f.timeText.orEmpty()).append('\t').append(f.attr).append('\n')
    }
}

fun decodeCatalog(text: String): SavedCatalog? {
    val lines = text.lines().filter { it.isNotBlank() }
    val head = lines.firstOrNull()?.split('\t') ?: return null
    if (head.firstOrNull() != "#R1CAT1") return null
    val files = lines.drop(1).mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 5) return@mapNotNull null
        VideoFile(p[0], p[1], p[2].toLongOrNull() ?: 0, p[3].ifBlank { null }, p[4].toIntOrNull() ?: 0)
    }
    return SavedCatalog(
        files = files,
        savedAtMillis = head.getOrNull(1)?.toLongOrNull() ?: 0,
        freeBytes = head.getOrNull(2)?.toLongOrNull()?.takeIf { it >= 0 },
    )
}
