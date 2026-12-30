/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.scan.CardScan
import com.l4150print.core.scan.JpegInfo
import com.l4150print.core.scan.PdfWriter
import com.l4150print.core.scan.ScanArea
import com.l4150print.core.scan.ScanClient
import com.l4150print.core.scan.ScanMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class CardScanTest {
    @Test
    fun theAreaHoldsACardThatIsOffAndCrooked() {
        val area = CardScan.area
        assertEquals(0, area.width % 8)
        assertTrue(area.width * 25.4 / area.dpi in 95.0..96.0)
        assertTrue(area.height * 25.4 / area.dpi in 64.0..65.0)
    }

    @Test
    fun theNormalScanIsStillAskedForFromTheOrigin() {
        assertTrue(ScanClient.settings(ScanArea.a4(300), ScanMode.COLOUR).endsWith("#ACQi0000000i0000000i0002480i0003507"))
        assertTrue(ScanClient.settings(CardScan.area, ScanMode.COLOUR).endsWith("#ACQi0000000i0000000i0001128i0000760"))
    }

    @Test
    fun theSidesAreCentredAtAThirdAndTwoThirds() {
        val (left, front) = CardScan.place(0, 1128, 760)
        val (_, back) = CardScan.place(1, 1128, 760)
        assertEquals(210.0 / 2, left * 25.4 + 1128 * 25.4 / 300 / 2, 0.001)
        assertEquals(297.0 / 3, front * 25.4 + 760 * 25.4 / 300 / 2, 0.001)
        assertEquals(297.0 * 2 / 3, back * 25.4 + 760 * 25.4 / 300 / 2, 0.001)
        assertTrue(front * 25.4 + 760 * 25.4 / 300 < back * 25.4) // they do not overlap
    }

    @Test
    fun theA4PageHasThePicturesAtRealSize() {
        val bytes = ByteArrayOutputStream()
        val info = JpegInfo(1128, 760, 3)
        val picture = { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
        PdfWriter(bytes).use { pdf ->
            pdf.addA4(listOf(0, 1).map { PdfWriter.Placed(picture, info, 300, CardScan.place(it, 1128, 760).first, CardScan.place(it, 1128, 760).second) })
        }
        val text = bytes.toString("ISO-8859-1")
        assertTrue("/MediaBox [0 0 595.28 841.89]" in text)
        // 1128 and 760 pixels at 300 dpi are 270.72 x 182.40 points.
        assertTrue("q 270.720 0 0 182.400 162.278 470.060 cm /I0 Do Q" in text)
        assertTrue("q 270.720 0 0 182.400 162.278 189.430 cm /I1 Do Q" in text)
        assertTrue("/Count 1 " in text)
    }
}
