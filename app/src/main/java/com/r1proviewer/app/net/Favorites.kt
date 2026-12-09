package com.r1proviewer.app.net

import java.time.LocalDateTime

/**
 * Un MOMENTO marcado como favorito: archivo + segundo dentro del archivo, con nota opcional.
 * Se guarda en el teléfono (no depende del firmware) y se identifica el archivo por su NAME.
 */
data class Favorite(
    val id: String,
    val fileName: String,
    val fpath: String,
    val posMs: Long,
    val createdAtMillis: Long,
    val note: String = "",
) {
    /** Hora real del momento: inicio del archivo (por su nombre) + posición. */
    val moment: LocalDateTime?
        get() = runCatching {
            LocalDateTime.parse(fileName.take(14), java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                .plusNanos(posMs * 1_000_000)
        }.getOrNull()
}

private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

fun encodeFavorites(list: List<Favorite>): String = buildString {
    append("#R1FAV1\n")
    list.forEach { f ->
        append(clean(f.id)).append('\t').append(clean(f.fileName)).append('\t').append(clean(f.fpath)).append('\t')
            .append(f.posMs).append('\t').append(f.createdAtMillis).append('\t').append(clean(f.note)).append('\n')
    }
}

fun decodeFavorites(text: String): List<Favorite> {
    val lines = text.lines()
    if (lines.firstOrNull() != "#R1FAV1") return emptyList()
    return lines.drop(1).filter { it.isNotBlank() }.mapNotNull { l ->
        val p = l.split('\t')
        if (p.size < 5) return@mapNotNull null
        Favorite(p[0], p[1], p[2], p[3].toLongOrNull() ?: return@mapNotNull null, p[4].toLongOrNull() ?: 0, p.getOrElse(5) { "" })
    }
}

/** Tramo de ±[marginMs] alrededor de un favorito, en tiempo GLOBAL del viaje que lo contiene. */
fun Trip.windowAround(fileName: String, posMs: Long, marginMs: Long = 60_000): Pair<Long, Long>? {
    val idx = files.indexOfFirst { it.name == fileName }
    if (idx < 0) return null
    val g = globalMs(idx, posMs)
    val total = durationSec * 1000
    return (g - marginMs).coerceAtLeast(0) to (g + marginMs).coerceAtMost(total)
}
