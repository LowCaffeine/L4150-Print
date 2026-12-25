/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.scan.Crop
import com.l4150print.core.scan.JpegInfo
import com.l4150print.core.scan.PdfWriter
import com.l4150print.core.scan.ScanArea
import com.l4150print.core.scan.ScanClient
import com.l4150print.core.scan.ScanMode
import com.l4150print.core.scan.ScanStoppedException
import com.l4150print.core.scan.ScannerBusyException
import com.l4150print.core.scan.ScannerException
import com.l4150print.core.scan.ScannerUnreachableException
import com.l4150print.core.scan.blackLimit
import com.l4150print.core.scan.hasColour
import com.l4150print.core.scan.trimJpeg
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.util.zip.InflaterInputStream
import javax.imageio.ImageIO
import javax.net.SocketFactory
import kotlin.concurrent.thread

/** A scanner that keeps to the exchange seen on the L4150 and notes every command. */
private class FakeScanner(
    private val image: ByteArray = ByteArray(5000) { it.toByte() },
    private val block: Int = 2000,
    private val lock: Int = 6,
    private val emptyReplies: Int = 0,
    private val headFor: (String, Int) -> String? = { _, _ -> null },
) : AutoCloseable {
    private val server = ServerSocket(0)
    val port get() = server.localPort
    val log = mutableListOf<String>()
    var settings = ""
    private val worker = thread { try { server.accept().use { serve(DataInputStream(it.getInputStream()), it.getOutputStream()) } } catch (_: IOException) { } }

    private fun serve(input: DataInputStream, output: java.io.OutputStream) {
        fun packet(body: ByteArray) = output.write(
            byteArrayOf(73, 83, 0x20, 0, 0, 12) + java.nio.ByteBuffer.allocate(4).putInt(body.size).array() + byteArrayOf(0, 0) + body,
        )
        fun head(text: String) = packet(text.toByteArray().copyOf(64))
        packet(ByteArray(3))
        var at = 0
        var images = 0
        var pending = ByteArray(0)
        var settingsLength = 0
        while (true) {
            val header = ByteArray(6).also(input::readFully)
            val body = ByteArray(input.readInt())
            input.readShort()
            input.readFully(body)
            when (header[2].toInt() * 256 + header[3]) {
                0x2100 -> { log += "lock"; packet(byteArrayOf(lock.toByte())) }
                0x2101 -> { log += "unlock"; return }
                0x2000 -> {
                    val fields = java.nio.ByteBuffer.wrap(body)
                    val length = fields.getInt()
                    val expected = fields.getInt()
                    val data = body.copyOfRange(8, body.size)
                    assertEquals(length, data.size)
                    if (data.contentEquals(byteArrayOf(28, 88))) { packet(byteArrayOf(6)); continue }
                    if (settingsLength > 0) {
                        assertEquals(settingsLength, data.size)
                        settingsLength = 0
                        settings = String(data)
                        head(headFor("PARA", 0) ?: "PARAx0000000#parOK  ")
                        continue
                    }
                    if (data.isEmpty()) { assertEquals(pending.size, expected); packet(pending); continue }
                    val text = String(data)
                    if (text.startsWith("PARA")) { settingsLength = text.substring(5).toInt(16); assertEquals(0, expected); packet(ByteArray(0)); continue }
                    assertEquals(64, expected)
                    val name = text.take(4)
                    log += name.trim()
                    val own = headFor(name, images)
                    if (name != "IMG ") { head(own ?: "${name}x0000000#    "); continue }
                    images++
                    if (own != null) { head(own); continue }
                    if (images <= emptyReplies) { head("IMG x0000000"); continue }
                    pending = image.copyOfRange(at, minOf(at + block, image.size))
                    at += pending.size
                    head("IMG x%07x".format(pending.size) + if (at == image.size) "#peni0001648i0002338" else "")
                }
            }
        }
    }

    override fun close() {
        worker.join(3000)
        server.close()
    }
}

class ScanTest {
    private fun scan(
        scanner: FakeScanner,
        mode: ScanMode = ScanMode.COLOUR,
        cancelled: () -> Boolean = { false },
        out: ByteArrayOutputStream = ByteArrayOutputStream(),
    ) = ScanClient(SocketFactory.getDefault(), "127.0.0.1", scanner.port, answerTimeoutMs = 2000, scanTimeoutMs = 2000, pauseMs = 1)
        .scan(ScanArea.a4(300), mode, out, cancelled)

    @Test fun wholePageArrivesAndTheScannerIsReleased() {
        val image = ByteArray(5000) { it.toByte() }
        val out = ByteArrayOutputStream()
        FakeScanner(image, emptyReplies = 2).use {
            assertTrue(scan(it, out = out))
            it.close()
            assertArrayEquals(image, out.toByteArray())
            assertEquals(listOf("lock", "TRDT", "IMG", "IMG", "IMG", "IMG", "IMG", "FIN", "unlock"), it.log)
            // The text from the working script's documentation, for the same scan.
            assertEquals(
                "#FB #COLC024#FMTJPG #JPGd090#GMMUG18#RSMd300#RSSd300#BSZi1048576#ACQi0000000i0000000i0002480i0003507",
                it.settings,
            )
        }
    }

    @Test fun greyIsAskedFor() = FakeScanner().use {
        assertTrue(scan(it, ScanMode.GREY))
        assertTrue("#COLM008" in it.settings)
    }

    @Test fun areasMatchTheTestedScan() {
        assertEquals(ScanArea(200, 1648, 2338), ScanArea.a4(200))
        assertEquals(ScanArea(300, 2480, 3507), ScanArea.a4(300))
    }

    @Test fun cancelStopsAndReleases() {
        var asked = 0
        FakeScanner().use {
            assertFalse(scan(it, cancelled = { ++asked > 2 }))
            it.close()
            assertEquals(listOf("lock", "TRDT", "IMG", "CAN", "FIN", "unlock"), it.log)
        }
    }

    @Test fun reservedByAnotherDevice() {
        FakeScanner(lock = 21).use {
            assertThrows(ScannerBusyException::class.java) { scan(it) }
        }
    }

    @Test fun busyAnswerReleasesTheScanner() {
        FakeScanner(headFor = { name, _ -> if (name == "TRDT") "TRDTx0000000#nrdBUSY" else null }).use {
            assertThrows(ScannerBusyException::class.java) { scan(it) }
            it.close()
            assertEquals(listOf("lock", "TRDT", "FIN", "unlock"), it.log)
        }
    }

    @Test fun rejectedSettings() = FakeScanner(headFor = { name, _ -> if (name == "PARA") "PARAx0000000#parFAIL" else null }).use {
        assertThrows(ScannerException::class.java) { scan(it) }
        it.close()
        assertEquals(listOf("lock", "FIN", "unlock"), it.log)
    }

    @Test fun errorDuringTheScan() = FakeScanner(headFor = { name, n -> if (name == "IMG " && n == 1) "IMG x0000000#errFB ERR " else null }).use {
        assertTrue("errFB" in assertThrows(ScannerException::class.java) { scan(it) }.reply)
        it.close()
        assertEquals(listOf("CAN", "FIN", "unlock"), it.log.takeLast(3))
    }

    @Test fun stoppedAtThePrinter() = FakeScanner(headFor = { name, n -> if (name == "IMG " && n == 1) "IMG x0000000#atnCAN " else null }).use {
        assertThrows(ScanStoppedException::class.java) { scan(it) }
        it.close()
        assertEquals(listOf("IMG", "IMG", "FIN", "unlock"), it.log.takeLast(4))
    }

    @Test fun noScannerThere() {
        val port = ServerSocket(0).use { it.localPort }
        assertThrows(ScannerUnreachableException::class.java) {
            ScanClient(SocketFactory.getDefault(), "127.0.0.1", port, connectTimeoutMs = 3000).scan(ScanArea.a4(200), ScanMode.COLOUR, ByteArrayOutputStream())
        }
    }

    // Colour or not

    /** A page as the scanner sees it: tinted paper and black text, shrunk to 75 dpi. */
    private fun page(draw: java.awt.Graphics2D.() -> Unit = {}): IntArray {
        val big = BufferedImage(1648, 2338, BufferedImage.TYPE_INT_RGB)
        big.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            color = Color(243, 250, 253)
            fillRect(0, 0, 1648, 2338)
            draw()
        }
        return BufferedImage(620, 880, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().run {
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                drawImage(big, 0, 0, 620, 880, null)
            }
        }.getRGB(0, 0, 620, 880, null, 0, 620)
    }

    private fun java.awt.Graphics2D.text(colour: Color, lines: Int) {
        color = colour
        font = java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 32)
        repeat(lines) { drawString("The quick brown fox jumps over the lazy dog, line $it", 160, 200 + 50 * it) }
    }

    @Test fun blackTextOnTintedPaperIsNotColour() {
        assertFalse(hasColour(page()))
        assertFalse(hasColour(page { text(Color(30, 32, 35), 40) }))
    }

    @Test fun littleColourIsEnough() {
        assertTrue(hasColour(page { text(Color(30, 60, 170), 1) }))
        assertTrue(hasColour(page { text(Color(30, 32, 35), 40); color = Color(200, 30, 30); fillRect(1200, 1900, 120, 60) }))
    }

    /** With SCAN_SAMPLE set to a real scan, says what the app would make of it. */
    @Test fun realScan() {
        val file = System.getenv("SCAN_SAMPLE")
        assumeTrue(file != null)
        val image = ImageIO.read(File(file))
        val info = File(file).inputStream().use { JpegInfo.read(it) }
        assertEquals(image.width to image.height, info.width to info.height)
        val small = BufferedImage(image.width / 2, image.height / 2, BufferedImage.TYPE_INT_RGB)
        small.createGraphics().run {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(image, 0, 0, small.width, small.height, null)
        }
        println("REAL SCAN $info colour=" + hasColour(small.getRGB(0, 0, small.width, small.height, null, 0, small.width)))
    }

    @Test fun blackLimitSplitsInkFromPaper() {
        val text = IntArray(256).also { for (v in 30..60) it[v] = 100; for (v in 230..250) it[v] = 5000 }
        assertTrue(blackLimit(text) in 90..190)
        val empty = IntArray(256).also { for (v in 235..250) it[v] = 5000 }
        assertTrue("paper grain stays white", blackLimit(empty) <= 190)
        val pencil = IntArray(256).also { for (v in 140..170) it[v] = 100; for (v in 235..250) it[v] = 5000 }
        assertTrue("grey pencil is kept", blackLimit(pencil) > 170)
    }

    // PDF

    private fun jpeg(type: Int): ByteArray = ByteArrayOutputStream().also {
        ImageIO.write(BufferedImage(80, 120, type), "jpg", it)
    }.toByteArray()

    @Test fun pdfHoldsThePicturesUnchanged() {
        val grey = jpeg(BufferedImage.TYPE_BYTE_GRAY)
        val colour = jpeg(BufferedImage.TYPE_INT_RGB)
        val out = ByteArrayOutputStream()
        PdfWriter(out).use { pdf ->
            for (j in listOf(grey, colour)) pdf.addJpeg(ByteArrayInputStream(j), JpegInfo.read(ByteArrayInputStream(j)), 200, if (j === grey) 0 else 5)
            pdf.addMono(20, 3, 200) { y, row -> row.fill(if (y == 1) 0 else -1) }
        }
        val bytes = out.toByteArray()
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(String(grey, Charsets.ISO_8859_1) in text && String(colour, Charsets.ISO_8859_1) in text)
        assertTrue("/DeviceGray" in text && "/DeviceRGB" in text && "/Count 3" in text && "/Rotate 90" in text)
        assertTrue("/MediaBox [0 0 28.80 43.20]" in text)

        // Every entry of the table points at its object, and the table is where the end says.
        val table = text.substringAfter("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.startsWith("xref", table))
        val entries = text.substring(table).lines().filter { it.endsWith(" 00000 n ") }
        entries.forEachIndexed { i, line -> assertTrue("object ${i + 1}", text.startsWith("${i + 1} 0 obj", line.take(10).toInt())) }
        assertEquals(2 + 3 * 4, entries.size)

        val from = text.indexOf("stream\n", text.indexOf("/FlateDecode")) + 7
        val rows = InflaterInputStream(ByteArrayInputStream(bytes, from, bytes.size - from)).readNBytes(9)
        assertArrayEquals(byteArrayOf(-1, -1, -1, 0, 0, 0, -1, -1, -1), rows)
        System.getenv("PDF_OUT")?.let { File(it).writeBytes(bytes) }
    }

    @Test fun leftOversAfterThePictureAreCutOff() {
        val file = File.createTempFile("scan", ".jpg")
        try {
            val picture = jpeg(BufferedImage.TYPE_INT_RGB)
            // The left-overs can be part of another picture, with an end of its own.
            for (rest in listOf(ByteArray(0), ByteArray(7), picture)) {
                file.writeBytes(picture + rest)
                assertTrue(trimJpeg(file))
                assertArrayEquals(picture, file.readBytes())
            }
            file.writeBytes(picture.copyOf(picture.size - 2))
            assertFalse(trimJpeg(file))
            assertEquals("left as it was", picture.size - 2L, file.length())
        } finally {
            file.delete()
        }
    }

    @Test fun cropTurnsWithThePage() {
        val crop = Crop(0.1f, 0.2f, 0.5f, 0.9f)
        // Turned clockwise, the left edge becomes the top one and the bottom edge the left one.
        val once = crop.turned(1)
        assertEquals(0.1f, once.left, 1e-5f)
        assertEquals(0.1f, once.top, 1e-5f)
        assertEquals(0.8f, once.right, 1e-5f)
        assertEquals(0.5f, once.bottom, 1e-5f)
        for (turns in 0..3) {
            val back = crop.turned(turns).turned(-turns)
            listOf(back.left - crop.left, back.top - crop.top, back.right - crop.right, back.bottom - crop.bottom).forEach { assertEquals(0f, it, 1e-5f) }
            assertEquals(back.top, crop.turned(1).turned(1).turned(turns).turned(2 - turns).top, 1e-5f)
        }
        assertArrayEquals(intArrayOf(0, 0, 80, 120), Crop.WHOLE.pixels(80, 120))
        assertArrayEquals(intArrayOf(79, 119, 80, 120), Crop(1f, 1f, 1f, 1f).pixels(80, 120))
    }

    @Test fun jpegHeaderIsRead() {
        assertEquals(JpegInfo(80, 120, 1), JpegInfo.read(ByteArrayInputStream(jpeg(BufferedImage.TYPE_BYTE_GRAY))))
        assertThrows(IOException::class.java) { JpegInfo.read(ByteArrayInputStream("%PDF".toByteArray())) }
        assertThrows(EOFException::class.java) { JpegInfo.read(ByteArrayInputStream(jpeg(BufferedImage.TYPE_INT_RGB).copyOf(30))) }
    }
}
