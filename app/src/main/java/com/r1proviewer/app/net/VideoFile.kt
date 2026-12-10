package com.r1proviewer.app.net

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val NAME_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")
private val TIME_FMT = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss")

/** ~760 MB por 10 min en 2K → ~1,27 MB/s. Solo para estimar si no hay otra info. */
private const val BYTES_PER_SECOND_ESTIMATE = 1_267_000L

data class VideoFile(
    val name: String,
    val fpath: String,
    val size: Long,
    val timeText: String?,
    val attr: Int,
) {
    /** "A:\Novatek\Movie\X.MP4" → "/Novatek/Movie/X.MP4" (URL-encoded por segmento). */
    val urlPath: String = "/" + fpath.substringAfter(':').replace('\\', '/').trim('/')
        .split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    val url: String get() = BASE_URL + urlPath

    /** Carpeta que lo contiene (normalmente "Movie"). */
    val folder: String = fpath.replace('\\', '/').substringBeforeLast('/').substringAfterLast('/')

    /** Inicio de la grabación, sacado del nombre YYYYMMDDHHMMSS_NNNNNN.MP4 */
    val start: LocalDateTime? = runCatching { LocalDateTime.parse(name.take(14), NAME_FMT) }.getOrNull()

    /** <TIME>: parece ser la hora de fin / última modificación. */
    val end: LocalDateTime? = timeText?.let { runCatching { LocalDateTime.parse(it.trim(), TIME_FMT) }.getOrNull() }

    private val realDuration: Long? =
        if (start != null && end != null) Duration.between(start, end).seconds.takeIf { it in 1..7200 } else null

    /** Duración en segundos: fin - inicio si es coherente; si no, estimada por tamaño. */
    val durationSec: Long = realDuration ?: (size / BYTES_PER_SECOND_ESTIMATE)
    val durationIsEstimate: Boolean = realDuration == null

    val isVideo: Boolean = name.substringAfterLast('.').uppercase() in setOf("MP4", "MOV", "TS", "AVI")
    val isPhoto: Boolean = name.substringAfterLast('.').uppercase() in setOf("JPG", "JPEG")

    /** Atributo FAT: bit 0 = solo lectura (típico de videos bloqueados/protegidos por evento). */
    val readOnly: Boolean = attr and 1 != 0

    val sortTime: LocalDateTime = start ?: end ?: LocalDateTime.MIN
    val day: LocalDate? = (start ?: end)?.toLocalDate()
}
