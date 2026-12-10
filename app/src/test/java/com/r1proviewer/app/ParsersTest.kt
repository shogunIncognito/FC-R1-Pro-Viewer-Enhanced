package com.r1proviewer.app

import com.r1proviewer.app.net.VideoFile
import com.r1proviewer.app.net.groupTrips
import com.r1proviewer.app.net.parseCurrentValues
import com.r1proviewer.app.net.parseFileList
import com.r1proviewer.app.net.parseMovieSizes
import com.r1proviewer.app.net.prettyOption
import com.r1proviewer.app.net.xmlLeaves
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pruebas con respuestas REALES capturadas del R1 Pro (firmware R1_ProV1.1_20231011). */
class ParsersTest {

    private val fileListXml = """
        <LIST>
        <ALLFile><File>
        <NAME>20261117073411_000299.MP4</NAME>
        <FPATH>A:\Novatek\Movie\20261117073411_000299.MP4</FPATH>
        <SIZE>761226176</SIZE>
        <TIMECODE>1567702405</TIMECODE>
        <TIME>2026/11/17 07:44:10</TIME>
        <ATTR>32</ATTR>
        </File></ALLFile>
        <ALLFile><File>
        <NAME>20261117074411_000300.MP4</NAME>
        <FPATH>A:\Novatek\Movie\20261117074411_000300.MP4</FPATH>
        <SIZE>380000000</SIZE>
        <TIME>2026/11/17 07:49:11</TIME>
        <ATTR>33</ATTR>
        </File></ALLFile>
        </LIST>
    """.trimIndent()

    @Test
    fun fileList_parsesAllFields() {
        val files = parseFileList(fileListXml)
        assertEquals(2, files.size)
        val f = files[0]
        assertEquals("20261117073411_000299.MP4", f.name)
        assertEquals(761226176L, f.size)
        assertEquals("/Novatek/Movie/20261117073411_000299.MP4", f.urlPath)
        assertEquals("Movie", f.folder)
        assertEquals(599L, f.durationSec) // 07:34:11 → 07:44:10
        assertFalse(f.durationIsEstimate)
        assertFalse(f.readOnly)
        assertTrue(files[1].readOnly) // ATTR 33 = solo lectura
    }

    @Test
    fun trips_groupContinuousChunks() {
        val files = parseFileList(fileListXml) + VideoFile(
            "20261117120000_000301.MP4", "A:\\Novatek\\Movie\\20261117120000_000301.MP4",
            100_000_000, "2026/11/17 12:01:00", 32,
        )
        val trips = groupTrips(files)
        assertEquals(2, trips.size)
        assertEquals(2, trips[0].files.size) // 07:34 + 07:44 seguidos
        assertEquals(1, trips[1].files.size) // 12:00 aparte
        val t = trips[0]
        assertEquals(0 to 0L, t.locate(0))
        assertEquals(1 to 1_000L, t.locate(600_000)) // 599 s del 1º + 1 s
        assertEquals(600_000L, t.globalMs(1, 1_000))
    }

    @Test
    fun currentValues_pairsCmdAndStatus() {
        val xml = "<Function><Cmd>2002</Cmd><Status>11</Status><Cmd>2003</Cmd><Status>4</Status><Cmd>2022</Cmd><Status>8000</Status></Function>"
        assertEquals(mapOf(2002 to 11, 2003 to 4, 2022 to 8000), parseCurrentValues(xml))
    }

    @Test
    fun movieSizes_fromRealResponse() {
        val xml = """<LIST> <Item> <Name>QHD P30</Name> <Index>6</Index> <Size>2560*1440</Size> <FrameRate>30</FrameRate> <Type>4</Type> </Item>
            <Item> <Name>FHD P30</Name> <Index>11</Index> <Size>1920*1080</Size> <FrameRate>30</FrameRate> <Type>4</Type> </Item> </LIST>"""
        val sizes = parseMovieSizes(xml)
        assertEquals(listOf(6, 11), sizes.map { it.index })
        assertEquals("FHD P30 (1080p)", sizes[1].id)
    }

    @Test
    fun cmdResult_leaves() {
        val xml = "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n<Function>\n<Cmd>3012</Cmd>\n<Status>0</Status>\n<String>R1_ProV1.1_20231011</String>\n</Function>"
        val m = xmlLeaves(xml).toMap()
        assertEquals("0", m["Status"])
        assertEquals("R1_ProV1.1_20231011", m["String"])
    }

    @Test
    fun wifi_parseAndValidate() {
        val xml = "<Function><Cmd>3029</Cmd><Status>0</Status><SSID>FreedConnR</SSID><PASSPHRASE>12345678</PASSPHRASE></Function>"
        assertEquals("FreedConnR" to "12345678", com.r1proviewer.app.net.parseWifiCredentials(xml))
        assertEquals(null, com.r1proviewer.app.net.ssidProblem("Mi_Moto-R1"))
        assertTrue(com.r1proviewer.app.net.ssidProblem("con espacio") != null)
        assertTrue(com.r1proviewer.app.net.ssidProblem("a&b") != null)
        assertEquals(null, com.r1proviewer.app.net.passwordProblem("clave.segura_1"))
        assertTrue(com.r1proviewer.app.net.passwordProblem("corta") != null)
        assertTrue(com.r1proviewer.app.net.passwordProblem("con#rara1") != null)
    }

    @Test
    fun rtspProxy_rewritesPlayToContentBase() {
        val proxy = com.r1proviewer.app.net.RtspProxy(null)
        try {
            val local = proxy.localUrlFor("rtsp://192.168.1.254/xxx.mov")
            assertEquals("rtsp://127.0.0.1:${proxy.localPort}/xxx.mov", local)
            // DESCRIBE va al equipo
            val describe = proxy.testRewriteRequest("DESCRIBE $local RTSP/1.0\r\nCSeq: 2\r\n\r\n")
            assertTrue(describe.startsWith("DESCRIBE rtsp://192.168.1.254:554/xxx.mov RTSP/1.0"))
            // La respuesta trae el Content-Base de la sesión; el reproductor lo ve a través del proxy
            val resp = proxy.testRewriteResponse("RTSP/1.0 200 OK\r\nCSeq: 2\r\nContent-Base: rtsp://192.168.1.254/00000003/\r\nContent-Length: 0\r\n\r\n")
            assertTrue(resp.contains("Content-Base: rtsp://127.0.0.1:${proxy.localPort}/00000003/"))
            // PLAY a la URL original → se reescribe a la sesión (lo que hace RoadCam)
            val play = proxy.testRewriteRequest("PLAY $local RTSP/1.0\r\nCSeq: 5\r\n\r\n")
            assertTrue(play, play.startsWith("PLAY rtsp://192.168.1.254/00000003/ RTSP/1.0"))
            // SETUP del track se resuelve contra el Content-Base
            val setup = proxy.testRewriteRequest("SETUP rtsp://127.0.0.1:${proxy.localPort}/00000003/track1 RTSP/1.0\r\nCSeq: 3\r\n\r\n")
            assertTrue(setup.startsWith("SETUP rtsp://192.168.1.254:554/00000003/track1"))
        } finally {
            proxy.close()
        }
    }

    @Test
    fun prettyOption_names() {
        assertEquals("3 min", prettyOption("CYCLIC_REC_3MIN"))
        assertEquals("Apagado", prettyOption("OFF"))
    }

    @Test
    fun atoms_detectMoovPosition() {
        // ftyp(16) + moov(8)
        val b = byteArrayOf(0, 0, 0, 16, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 8, 'm'.code.toByte(), 'o'.code.toByte(), 'o'.code.toByte(), 'v'.code.toByte())
        assertTrue(describeAtoms(b).contains("moov al inicio"))
    }
}
