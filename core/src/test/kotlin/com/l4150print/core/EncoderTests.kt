/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.escpr.ColourMode
import com.l4150print.core.escpr.EscprEncoder
import com.l4150print.core.escpr.PageLayout
import com.l4150print.core.escpr.PageNotDrawnException
import com.l4150print.core.escpr.PageSource
import com.l4150print.core.escpr.Quality
import com.l4150print.core.escpr.encodeJob
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.random.Random

/**
 * Compares the encoder with print files made by Epson's driver (1.7.17, L4150 profile) that printed
 * correctly. Each file is decoded to pixels, encoded again and must come out byte for byte the same.
 */
class EncoderVsDriverTest {
    @Test fun threeNumberedPagesMono() = sameAsDriver("cancel-numbers", resource("cancel-numbers.prn"))
    @Test fun colourTestPage() = sameAsDriver("colour-page", gz("colour-page.prn.gz"))
    @Test fun monoTestPage() = sameAsDriver("mono-page", gz("mono-page.prn.gz"))

    @Test fun extraDriverFiles() {
        val dir = System.getenv("ESCPR_PRN_DIR")
        assumeTrue("Set ESCPR_PRN_DIR to compare more files", dir != null)
        val files = File(dir!!).listFiles { f -> f.extension == "prn" }!!
        assumeTrue(files.isNotEmpty())
        files.forEach { sameAsDriver(it.name, it.readBytes()) }
    }

    private fun sameAsDriver(name: String, driver: ByteArray) {
        val job = ParsedJob.parse(driver)
        val white = IntArray(2892) { -1 }
        val pages = job.pages.map { page ->
            object : PageSource {
                override fun readBand(top: Int, rows: Int, argb: IntArray) {
                    for (r in 0 until rows) System.arraycopy(page.rows[top + r] ?: white, 0, argb, r * 2892, 2892)
                }
            }
        }
        val out = ByteArrayOutputStream()
        encodeJob(
            pages,
            ColourMode.entries[job.colourCode],
            Quality.entries[job.qualityCode],
        ).forEach { out.write(it.bytes) }
        val ours = out.toByteArray()
        val diff = driver.indices.firstOrNull { it >= ours.size || ours[it] != driver[it] }
        assertNull("$name differs from the driver at byte $diff", diff)
        assertEquals(driver.size, ours.size)
        println("$name: ${ours.size} bytes, ${job.pages.size} page(s), identical")
    }

    private fun resource(name: String) = javaClass.getResourceAsStream("/driver-output/$name")!!.use { it.readBytes() }
    private fun gz(name: String) = GZIPInputStream(javaClass.getResourceAsStream("/driver-output/$name")!!).use { it.readBytes() }
}

class EscprEncoderTest {
    private val width = PageLayout.A4.printWidth

    @Test fun whiteRowsAreLeftOut() {
        assertNull(EscprEncoder(ColourMode.COLOUR, Quality.NORMAL).row(0, IntArray(width) { -1 }))
    }

    @Test fun nearlyWhiteRowIsSent() {
        val row = IntArray(width) { -1 }.also { it[width - 1] = 0xFFFFFFFE.toInt() }
        assertNotNull(EscprEncoder(ColourMode.COLOUR, Quality.NORMAL).row(0, row))
    }

    /** None of the driver files has an uncompressed row, so this rule is checked against the source only. */
    @Test fun rowsThatWouldGrowAreSentUncompressed() {
        val random = Random(1)
        val row = IntArray(width) { random.nextInt() or (0xFF shl 24) }
        val cmd = EscprEncoder(ColourMode.COLOUR, Quality.NORMAL).row(258, row)!!
        assertEquals(17 + width * 3, cmd.size)
        assertEquals(1, cmd[12].toInt())
        assertEquals(2, cmd[13].toInt())
        assertEquals(0, cmd[14].toInt())
        assertArrayEquals(
            IntArray(width) { row[it] and 0xFFFFFF },
            IntArray(width) { x -> (0..2).fold(0) { v, i -> (v shl 8) or (cmd[17 + x * 3 + i].toInt() and 0xFF) } },
        )
    }

    @Test fun randomRowsDecodeToTheSamePixels() {
        val random = Random(2)
        val palette = intArrayOf(-1, 0xFF000000.toInt(), 0xFF1D5ED4.toInt())
        val rows = List(200) {
            val row = IntArray(width)
            var x = 0
            while (x < width) {
                val run = if (random.nextBoolean()) 1 else random.nextInt(1, 400)
                val c = palette[random.nextInt(3)]
                repeat(minOf(run, width - x)) { row[x++] = c }
            }
            row
        }
        val encoder = EscprEncoder(ColourMode.COLOUR, Quality.NORMAL)
        val out = ByteArrayOutputStream()
        out.write(encoder.startJob())
        out.write(encoder.startPage(0))
        rows.forEachIndexed { y, row -> encoder.row(y, row)?.let(out::write) }
        out.write(encoder.endPage())
        out.write(encoder.endJob())
        val page = ParsedJob.parse(out.toByteArray()).pages.single()
        rows.forEachIndexed { y, row -> assertArrayEquals("row $y", row, page.rows.getValue(y)) }
    }

    @Test fun monoTurnsColoursGrey() {
        val row = IntArray(width) { 0xFFFF0000.toInt() }
        val cmd = EscprEncoder(ColourMode.MONO, Quality.NORMAL).row(0, row)!!
        assertEquals(listOf(76, 76, 76), (18..20).map { cmd[it].toInt() and 0xFF })
    }

    @Test fun pagesLeftStopsAtOneByte() {
        val encoder = EscprEncoder(ColourMode.COLOUR, Quality.NORMAL)
        assertEquals(255, encoder.startPage(400).last().toInt() and 0xFF)
        assertEquals(3, encoder.startPage(3).last().toInt())
    }

    private fun plain(colour: Int) = object : PageSource {
        override fun readBand(top: Int, rows: Int, argb: IntArray) = argb.fill(colour)
    }

    @Test fun sheetsKeepTheirOrderAndBlankSheetsAreSent() {
        val black = 0xFF000000.toInt()
        val chunks = encodeJob(listOf(plain(black), plain(-1), plain(black)), ColourMode.COLOUR, Quality.DRAFT).toList()
        val job = ParsedJob.parse(chunks.map { it.bytes }.reduce(ByteArray::plus))
        assertEquals(listOf(2, 1, 0), job.pages.map { it.pagesLeft })
        assertEquals(listOf(4125, 0, 4125), job.pages.map { it.rows.size })
        assertEquals(0, job.qualityCode)
        assertEquals(chunks.map { it.fraction }.sorted(), chunks.map { it.fraction })
        assertEquals(listOf(1, 2, 3), chunks.map { it.sheet }.distinct())
        assertEquals(1f, chunks.last().fraction)
    }

    @Test fun aPageThatCannotBeDrawnStillClosesTheJob() {
        val broken = object : PageSource {
            override fun readBand(top: Int, rows: Int, argb: IntArray) = if (top == 0) argb.fill(0) else error("damaged")
        }
        val out = ByteArrayOutputStream()
        val e = assertThrows(PageNotDrawnException::class.java) {
            encodeJob(listOf(plain(-1), broken, plain(-1)), ColourMode.COLOUR, Quality.NORMAL).forEach { out.write(it.bytes) }
        }
        assertEquals(2, e.sheet)
        val names = ParsedJob.parse(out.toByteArray()).names
        assertEquals(listOf("endp", "endj"), names.takeLast(2))
        assertEquals(2, names.count { it == "sttp" })
        assertEquals(2, names.count { it == "endp" })
        assertArrayEquals(EscprEncoder(ColourMode.COLOUR, Quality.NORMAL).endJob(), out.toByteArray().takeLast(34).toByteArray())
    }
}
