/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.scan.JpegInfo
import com.l4150print.core.scan.ScanArea
import com.l4150print.core.scan.ScanClient
import com.l4150print.core.scan.ScanMode
import com.l4150print.core.scan.ScannerBusyException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.net.SocketFactory

/**
 * Scans the glass of a real L4150. Only runs with L4150_IP set, for example 192.168.1.20. Uses no paper
 * or ink, and keeps no picture. L4150_SCANS is a list such as "GREY 200, COLOUR 400, CANCEL 600".
 */
class RealScannerTest {
    @Test fun scans() {
        val ip = System.getenv("L4150_IP")
        assumeTrue(ip != null)
        for (entry in (System.getenv("L4150_SCANS") ?: "GREY 200").split(",").map { it.trim().split(" ") }) {
            val area = ScanArea.a4(entry[1].toInt())
            val out = ByteArrayOutputStream()
            val start = System.nanoTime()
            fun seconds() = "%.1f s".format((System.nanoTime() - start) / 1e9)
            var first: String? = null
            val arrivals = StringBuilder()
            var asked = 0
            var last = 0L
            fun scan() = ScanClient(SocketFactory.getDefault(), ip).scan(
                area, if (entry[0] == "GREY") ScanMode.GREY else ScanMode.COLOUR, out,
                cancelled = { entry[0] == "CANCEL" && out.size() > 0 },
            ) {
                asked++
                if (it > 0 && first == null) first = seconds()
                if (it != last) arrivals.append("${seconds()} +${it - last} ($asked) ")
                last = it
            }
            var done: Boolean? = null
            while (done == null) {
                try {
                    done = scan()
                } catch (e: ScannerBusyException) {
                    println("  busy after ${seconds()}: ${e.answer}")
                    if (System.nanoTime() - start > 40e9) throw e
                    Thread.sleep(1000)
                }
            }
            println("$entry: first data after $first, over after ${seconds()}, ${out.size()} bytes")
            if (entry[0] == "CANCEL") { assertFalse(done!!); continue }
            val info = JpegInfo.read(ByteArrayInputStream(out.toByteArray()))
            val bytes = out.toByteArray()
            val end = (bytes.size - 2 downTo 0).first { bytes[it] == 0xFF.toByte() && bytes[it + 1] == 0xD9.toByte() } + 2
            val image = ImageIO.read(ByteArrayInputStream(bytes))
            // A picture that was cut off has one flat colour at the bottom.
            val lastRows = (image.height - 40 until image.height).flatMap { y -> (0 until image.width step 7).map { x -> image.getRGB(x, y) } }
            println("  $info, asked for ${area.width} x ${area.height}, ends at $end, colours in the last rows: ${lastRows.distinct().size}")
            println("  arrival: $arrivals")
            assertEquals(area.width to area.height, info.width to info.height)
        }
    }
}
