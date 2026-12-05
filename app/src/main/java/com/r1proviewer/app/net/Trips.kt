package com.r1proviewer.app.net

import java.time.Duration
import java.time.LocalDateTime

/**
 * Un "viaje": trozos grabados uno detrás de otro sin cortes (el siguiente empieza
 * cuando termina el anterior). [files] en orden cronológico.
 */
data class Trip(val files: List<VideoFile>) {
    val first: VideoFile get() = files.first()
    val start: LocalDateTime? get() = files.first().start
    val end: LocalDateTime? get() = files.last().let { l -> l.start?.plusSeconds(l.durationSec) }
    val durationSec: Long get() = files.sumOf { it.durationSec }
    val size: Long get() = files.sumOf { it.size }
    val id: String get() = files.first().fpath

    /** Segundo del viaje en que empieza cada trozo. */
    val offsetsSec: List<Long> get() = files.runningFold(0L) { acc, f -> acc + f.durationSec }.dropLast(1)

    /** Tiempo global del viaje (ms) → (índice del trozo, posición dentro del trozo en ms). */
    fun locate(globalMs: Long): Pair<Int, Long> {
        var rest = globalMs.coerceAtLeast(0)
        files.forEachIndexed { i, f ->
            val len = f.durationSec * 1000
            if (rest < len || i == files.lastIndex) return i to rest.coerceAtMost(len)
            rest -= len
        }
        return 0 to 0
    }

    /** (índice del trozo, posición en ms) → tiempo global del viaje (ms). */
    fun globalMs(index: Int, posMs: Long): Long = offsetsSec.getOrElse(index) { 0 } * 1000 + posMs
}

/** Tolerancia entre el fin de un trozo y el inicio del siguiente para considerarlos continuos. */
private const val GAP_TOLERANCE_SEC = 15L

/** Agrupa los archivos en viajes. Devuelve los viajes en orden cronológico. */
fun groupTrips(files: List<VideoFile>): List<Trip> {
    val sorted = files.sortedBy { it.sortTime }
    val trips = mutableListOf<MutableList<VideoFile>>()
    for (f in sorted) {
        val cur = trips.lastOrNull()
        val prev = cur?.lastOrNull()
        val continuous = prev?.start != null && f.start != null &&
            kotlin.math.abs(Duration.between(prev.start.plusSeconds(prev.durationSec), f.start).seconds) <= GAP_TOLERANCE_SEC
        if (continuous) cur!!.add(f) else trips.add(mutableListOf(f))
    }
    return trips.map { Trip(it) }
}
