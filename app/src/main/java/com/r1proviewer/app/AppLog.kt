package com.r1proviewer.app

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Registro de eventos y errores de la app, guardado en un archivo propio (máx. ~200 KB).
 * Lo muestra el diagnóstico y se puede compartir. No sale del teléfono por sí solo.
 */
object AppLog {
    private const val MAX_BYTES = 200_000L
    private val FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
    private var file: File? = null

    fun init(context: Context) {
        if (file != null) return
        file = File(context.filesDir, "registro.txt")
        // Cierres inesperados: se anotan antes de que Android cierre la app.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { error("CIERRE INESPERADO en hilo ${t.name}", e) }
            previous?.uncaughtException(t, e)
        }
    }

    fun info(msg: String) = write("I", msg)

    fun error(msg: String, e: Throwable? = null) {
        val trace = e?.let {
            val sw = StringWriter()
            it.printStackTrace(PrintWriter(sw))
            "\n" + sw.toString().lines().take(12).joinToString("\n")
        } ?: ""
        write("E", msg + trace)
    }

    @Synchronized
    private fun write(level: String, msg: String) {
        val f = file ?: return
        runCatching {
            if (f.length() > MAX_BYTES) {
                // Conserva la mitad más reciente.
                val keep = f.readText().takeLast((MAX_BYTES / 2).toInt())
                f.writeText(keep)
            }
            f.appendText("${LocalDateTime.now().format(FMT)} $level $msg\n")
        }
    }

    fun file(): File? = file

    /** Últimas [n] líneas (para el diagnóstico). */
    fun tail(n: Int): String = runCatching {
        file?.takeIf { it.exists() }?.readLines()?.takeLast(n)?.joinToString("\n")
    }.getOrNull().orEmpty()

    fun clear() = runCatching { file?.writeText("") }
}
