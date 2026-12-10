package com.r1proviewer.app.net

import com.r1proviewer.app.AppLog
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.SocketFactory
import kotlin.concurrent.thread

/**
 * Intermediario RTSP local (127.0.0.1) entre el reproductor y el intercomunicador.
 *
 * Por qué: el servidor del R1 Pro (LIVE555 2013) responde al DESCRIBE con un
 * `Content-Base: rtsp://192.168.1.254/0000000N/` distinto en cada sesión, y espera PLAY/TEARDOWN
 * en ESA dirección. Media3 manda el PLAY a la URL original (`xxx.mov`) y el equipo responde 404.
 * El proxy guarda el Content-Base y reescribe la URL de PLAY/PAUSE/TEARDOWN/GET_PARAMETER.
 * Además anota en el registro cada petición y respuesta (sin datos de video).
 */
class RtspProxy(
    private val socketFactory: SocketFactory?,
    private val host: String = DEVICE_HOST,
    private val port: Int = 554,
) {
    private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    val localPort: Int get() = server.localPort
    private val localPrefix get() = "rtsp://127.0.0.1:$localPort"
    private val remotePrefix get() = "rtsp://$host:$port"

    @Volatile private var contentBase: String? = null
    @Volatile private var closed = false
    private val sockets = CopyOnWriteArrayList<Socket>()

    /** URL que debe abrir el reproductor para [remoteUrl] (p. ej. rtsp://192.168.1.254/xxx.mov). */
    fun localUrlFor(remoteUrl: String): String =
        localPrefix + "/" + remoteUrl.substringAfter("://").substringAfter('/', "")

    fun start(): RtspProxy {
        thread(name = "rtsp-proxy", isDaemon = true) {
            while (!closed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { handle(client) }.onFailure {
                    AppLog.error("RTSP proxy: no se pudo conectar al equipo: ${it.message}")
                    runCatching { client.close() }
                }
            }
        }
        return this
    }

    fun close() {
        closed = true
        runCatching { server.close() }
        sockets.forEach { runCatching { it.close() } }
    }

    private fun handle(client: Socket) {
        val upstream = (socketFactory ?: SocketFactory.getDefault()).createSocket(host, port)
        upstream.tcpNoDelay = true
        client.tcpNoDelay = true
        sockets += client; sockets += upstream
        val stop = {
            runCatching { client.close() }
            runCatching { upstream.close() }
        }
        thread(name = "rtsp-c2s", isDaemon = true) {
            runCatching { pump(client.getInputStream(), upstream.getOutputStream(), fromClient = true) }
            stop()
        }
        thread(name = "rtsp-s2c", isDaemon = true) {
            runCatching { pump(upstream.getInputStream(), client.getOutputStream(), fromClient = false) }
            stop()
        }
    }

    /** Copia mensajes RTSP (texto + cuerpo) y tramas intercaladas `$` (RTP/RTCP por TCP). */
    private fun pump(rawIn: InputStream, out: OutputStream, fromClient: Boolean) {
        val inp = BufferedInputStream(rawIn, 64 * 1024)
        while (true) {
            val first = inp.read()
            if (first < 0) return
            if (first == '$'.code) {
                // Trama binaria intercalada: '$' canal(1) longitud(2) datos
                val hdr = ByteArray(3)
                readFully(inp, hdr)
                val len = ((hdr[1].toInt() and 0xFF) shl 8) or (hdr[2].toInt() and 0xFF)
                val data = ByteArray(len)
                readFully(inp, data)
                synchronized(out) {
                    out.write('$'.code); out.write(hdr); out.write(data); out.flush()
                }
                continue
            }
            // Cabecera de texto hasta línea vacía
            val head = ByteArrayOutputStream()
            head.write(first)
            var last4 = first
            while (true) {
                val b = inp.read()
                if (b < 0) return
                head.write(b)
                last4 = (last4 shl 8) or b
                if (last4 == 0x0D0A0D0A || (last4 and 0xFFFF) == 0x0A0A) break
            }
            val text = String(head.toByteArray(), Charsets.ISO_8859_1)
            val len = Regex("(?im)^Content-Length:\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val body = ByteArray(len)
            if (len > 0) readFully(inp, body)
            val rewritten = if (fromClient) rewriteRequest(text) else rewriteResponse(text)
            synchronized(out) {
                out.write(rewritten.toByteArray(Charsets.ISO_8859_1))
                if (len > 0) out.write(body)
                out.flush()
            }
        }
    }

    private fun rewriteRequest(text: String): String {
        val lines = text.split("\r\n").toMutableList()
        val parts = lines.first().split(' ')
        if (parts.size < 3) return text
        val method = parts[0]
        var uri = parts[1].replace(localPrefix, remotePrefix)
        val base = contentBase
        // PLAY & cía. deben ir a la sesión (Content-Base), no a xxx.mov.
        if (base != null && method in setOf("PLAY", "PAUSE", "TEARDOWN", "GET_PARAMETER") &&
            !uri.trimEnd('/').endsWith(base.trimEnd('/').substringAfterLast('/'))
        ) uri = base
        lines[0] = "$method $uri ${parts.drop(2).joinToString(" ")}"
        AppLog.info("RTSP → $method $uri")
        return lines.joinToString("\r\n")
    }

    private fun rewriteResponse(text: String): String {
        val status = text.substringBefore("\r\n")
        val cb = Regex("(?im)^Content-Base:\\s*(\\S+)").find(text)?.groupValues?.get(1)
        if (cb != null) contentBase = cb
        AppLog.info("RTSP ← $status" + (cb?.let { " · Content-Base $it" } ?: ""))
        // El reproductor ve la sesión a través del proxy.
        return if (cb != null) text.replace(cb, cb.replace(Regex("^rtsp://[^/]+"), localPrefix)) else text
    }

    // Para las pruebas automáticas
    internal fun testRewriteRequest(text: String) = rewriteRequest(text)
    internal fun testRewriteResponse(text: String) = rewriteResponse(text)

    private fun readFully(inp: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = inp.read(buf, off, buf.size - off)
            if (n < 0) throw java.io.EOFException()
            off += n
        }
    }
}
