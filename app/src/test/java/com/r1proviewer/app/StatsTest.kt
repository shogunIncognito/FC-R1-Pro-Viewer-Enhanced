package com.r1proviewer.app

import com.r1proviewer.app.net.SavedCatalog
import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.batteryLabel
import com.r1proviewer.app.net.decodeCatalog
import com.r1proviewer.app.net.encodeCatalog
import com.r1proviewer.app.net.groupTrips
import com.r1proviewer.app.net.inferChunkMinutes
import com.r1proviewer.app.net.recordingBytesPerSecond
import com.r1proviewer.app.net.recordingStats
import com.r1proviewer.app.net.segments
import com.r1proviewer.app.net.windowAround
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Cálculos de viajes, clips, estadísticas y catálogo guardado. */
class StatsTest {

    /** Trozo que empieza a [start] (yyyyMMddHHmmss) y dura [secs] segundos. */
    private fun chunk(start: String, secs: Long, n: Int, size: Long = secs * 1_267_000): VideoFile {
        val s = java.time.LocalDateTime.parse(start, java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
        val end = s.plusSeconds(secs).format(java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"))
        val name = "${start}_%06d.MP4".format(n)
        return VideoFile(name, "A:\\Novatek\\Movie\\$name", size, end, 32)
    }

    // Viaje de 3 trozos de 10 min seguidos + un trozo suelto más tarde y otro al día siguiente
    private val trip3 = listOf(
        chunk("20261204070000", 600, 1),
        chunk("20261204071000", 600, 2),
        chunk("20261204072000", 300, 3),
    )
    private val all = trip3 + chunk("20261204180000", 120, 4) + chunk("20261205080000", 600, 5)

    @Test
    fun clipSegments_crossChunks() {
        val trip = groupTrips(trip3).single()
        // De 9:30 a 10:30 del viaje: cruza del trozo 1 al 2
        val segs = trip.segments(570_000, 630_000)
        assertEquals(2, segs.size)
        assertEquals(570_000L to 600_000L, segs[0].startMs to segs[0].endMs)
        assertEquals(0L to 30_000L, segs[1].startMs to segs[1].endMs)
        assertEquals(trip3[1].name, segs[1].file.name)
        // Totalmente dentro de un trozo
        assertEquals(1, trip.segments(10_000, 20_000).size)
    }

    @Test
    fun chunkMinutes_fromContinuousFiles() {
        assertEquals(10, inferChunkMinutes(all))
        assertNull(inferChunkMinutes(listOf(trip3[0])))
    }

    @Test
    fun bytesPerSecond_average() {
        assertEquals(1_267_000L, recordingBytesPerSecond(trip3))
    }

    @Test
    fun stats_summary() {
        val st = recordingStats(all, recentDayCount = 3)
        assertEquals(600 + 600 + 300 + 120 + 600L, st.totalSeconds)
        assertEquals(2, st.daysRecorded)
        assertEquals(1500L, st.longestTrip?.durationSec)
        // Días recientes terminan en el último día grabado, incluyendo días en 0
        assertEquals(listOf(LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 5)), st.recentDays.map { it.day })
        assertEquals(listOf(0L, 1620L, 600L), st.recentDays.map { it.seconds })
        assertEquals(2, st.recentDays[1].trips) // 4 dic: viaje de la mañana + trozo de la tarde
        assertEquals(1, st.months.size)
    }

    @Test
    fun catalog_roundTrip() {
        val c = SavedCatalog(all, 1_765_000_000_000, 605_683_712)
        val back = decodeCatalog(encodeCatalog(c))!!
        assertEquals(c.files, back.files)
        assertEquals(c.savedAtMillis, back.savedAtMillis)
        assertEquals(c.freeBytes, back.freeBytes)
        assertNull(decodeCatalog("basura"))
    }

    @Test
    fun favorites_roundTripAndWindow() {
        val favs = listOf(
            com.r1proviewer.app.net.Favorite("a1", trip3[1].name, trip3[1].fpath, 30_000, 1L, "casi\tchoque\nen la 80"),
            com.r1proviewer.app.net.Favorite("a2", trip3[0].name, trip3[0].fpath, 5_000, 2L),
        )
        val back = com.r1proviewer.app.net.decodeFavorites(com.r1proviewer.app.net.encodeFavorites(favs))
        assertEquals(2, back.size)
        assertEquals("casi choque en la 80", back[0].note) // tabuladores/saltos no rompen el archivo
        assertEquals(java.time.LocalDateTime.of(2026, 12, 4, 7, 10, 30), back[0].moment)
        val trip = groupTrips(trip3).single()
        // Favorito a los 30 s del 2º trozo = 630 s del viaje → ±60 s
        assertEquals(570_000L to 690_000L, trip.windowAround(trip3[1].name, 30_000))
        // Al inicio del viaje no baja de 0
        assertEquals(0L to 65_000L, trip.windowAround(trip3[0].name, 5_000))
    }

    @Test
    fun clipNames_coverFavoriteMoment() {
        val (start, secs) = com.r1proviewer.app.net.parseClipName("R1_2026-12-04_18-20-08_120s.mp4")!!
        assertEquals(java.time.LocalDateTime.of(2026, 12, 4, 18, 20, 8), start)
        assertEquals(120L, secs)
        // Android puede renombrar duplicados: "… (1).mp4"
        assertEquals(120L, com.r1proviewer.app.net.parseClipName("R1_2026-12-04_18-20-08_120s (1).mp4")?.second)
        assertNull(com.r1proviewer.app.net.parseClipName("20261204182045_000412.MP4"))
        val moment = java.time.LocalDateTime.of(2026, 12, 4, 18, 21, 8)
        assertEquals(60_000L, com.r1proviewer.app.net.clipOffsetFor(moment, start, secs))
        assertNull(com.r1proviewer.app.net.clipOffsetFor(moment.plusMinutes(5), start, secs))
    }

    @Test
    fun battery_levels() {
        assertEquals("Cargando", batteryLabel("5"))
        assertEquals("Casi vacía", batteryLabel("3"))
        assertEquals("Nivel 9", batteryLabel("9"))
    }
}
