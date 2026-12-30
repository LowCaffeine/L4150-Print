/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.escpr.PageLayout
import com.l4150print.core.pages.PageChoice
import com.l4150print.core.pages.PageFit
import com.l4150print.core.pages.PageRanges
import com.l4150print.core.pages.formatPageRanges
import com.l4150print.core.pages.parsePageRanges
import com.l4150print.core.pages.printOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSelectionTest {
    private fun valid(vararg p: Int) = PageRanges.Valid(p.toList())

    @Test fun acceptedForms() {
        assertEquals(valid(3, 4, 5, 6, 7, 8), parsePageRanges("3-8", 10))
        assertEquals(valid(2, 6, 9), parsePageRanges("2,6,9", 10))
        assertEquals(valid(1, 2, 3, 7), parsePageRanges("1-3,7", 7))
        assertEquals(valid(1, 2, 3, 7), parsePageRanges(" 7 , 1 – 3 ", 7))
        assertEquals("repeats are merged", valid(1, 2, 3), parsePageRanges("1-3,2,3-3", 3))
        assertEquals(valid(1), parsePageRanges("1", 1))
    }

    @Test fun rejectedForms() {
        assertEquals(PageRanges.Empty, parsePageRanges("  ", 5))
        for ((text, part) in listOf("1,,3" to "", "1," to "", "a" to "a", "1-" to "1-", "-3" to "-3", "1-2-3" to "1-2-3", "1 2" to "1 2", "1.5" to "1.5")) {
            assertEquals(text, PageRanges.NotUnderstood(part), parsePageRanges(text, 5))
        }
        assertEquals(PageRanges.NoSuchPage("0"), parsePageRanges("0-2", 5))
        assertEquals(PageRanges.NoSuchPage("6"), parsePageRanges("4-6", 5))
        assertEquals(PageRanges.NoSuchPage("99999999999"), parsePageRanges("99999999999", 5))
        assertEquals(PageRanges.Backwards("4-2"), parsePageRanges("1,4-2", 5))
    }

    @Test fun formattingAndParsingAgree() {
        assertEquals("1-3,7", formatPageRanges(listOf(7, 3, 1, 2)))
        assertEquals("", formatPageRanges(emptyList()))
        for (mask in 1 until (1 shl 8)) {
            val pages = (1..8).filter { mask shr (it - 1) and 1 == 1 }
            assertEquals(PageRanges.Valid(pages), parsePageRanges(formatPageRanges(pages), 8))
        }
    }

    @Test fun choices() {
        assertEquals(listOf(1, 3, 5), PageChoice.ODD.pages(5))
        assertEquals(listOf(2, 4), PageChoice.EVEN.pages(5))
        assertEquals(emptyList<Int>(), PageChoice.EVEN.pages(1))
        assertEquals(listOf(1, 2), PageChoice.ALL.pages(2))
        assertEquals(listOf(4), PageChoice.CUSTOM.pages(5, listOf(4)))
    }

    @Test fun copiesAreCollatedAndReversedWithinEachSet() {
        assertEquals(listOf(1, 2, 7, 1, 2, 7), printOrder(listOf(1, 2, 7), 2, reverse = false))
        assertEquals(listOf(7, 2, 1, 7, 2, 1), printOrder(listOf(1, 2, 7), 2, reverse = true))
    }
}

class PageFitTest {
    @Test fun pagesLargerThanThePaperAreFittedInsteadOfCut() {
        val a4 = PageLayout.A4
        for ((w, h) in listOf(612 to 792, 842 to 1191, 1191 to 842, 1920 to 1080)) { // Letter, A3, A3 on its side, a slide
            assertEquals(PageFit.of(w, h, a4.printWidth, a4.printHeight), PageFit.actual(w, h, a4))
        }
        for ((w, h) in listOf(596 to 842, 420 to 595)) assertEquals(5f, PageFit.actual(w, h, a4).scale, 0f) // A4 rounded up, A5
    }

    @Test fun a4KeepsItsRealSize() {
        val fit = PageFit.actual(595, 842, PageLayout.A4)
        assertEquals(5f, fit.scale, 0f) // 360 dpi / 72
        assertEquals(-41.5f, fit.offsetX, 0f) // the paper's edge is 42 pixels outside the printable area
        assertEquals(-42.5f, fit.offsetY, 0f)
        assertTrue(PageFit.actual(842, 595, PageLayout.A4).turned)
    }

    @Test fun a4FillsTheWidth() {
        val fit = PageFit.of(595, 842, 2892, 4125)
        assertFalse(fit.turned)
        assertEquals(2892f / 595, fit.scale, 1e-4f)
        assertEquals(0f, fit.offsetX, 0.01f)
        assertTrue(fit.offsetY > 0)
    }

    @Test fun landscapeIsTurnedAndNothingIsCropped() {
        for ((w, h) in listOf(842 to 595, 4000 to 3000, 612 to 792, 100 to 2000, 2000 to 100, 500 to 500)) {
            val fit = PageFit.of(w, h, 2892, 4125)
            assertEquals(w > h, fit.turned)
            val shownW = (if (fit.turned) h else w) * fit.scale
            val shownH = (if (fit.turned) w else h) * fit.scale
            assertEquals(2892f, shownW + 2 * fit.offsetX, 0.5f)
            assertEquals(4125f, shownH + 2 * fit.offsetY, 0.5f)
            assertTrue(fit.offsetX >= -0.01f && fit.offsetY >= -0.01f)
        }
    }
}
