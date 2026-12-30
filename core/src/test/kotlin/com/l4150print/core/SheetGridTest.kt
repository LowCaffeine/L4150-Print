/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.pages.DoubleSided
import com.l4150print.core.pages.PageChoice
import com.l4150print.core.pages.SheetGrid
import com.l4150print.core.pages.printOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val WIDE = 2892
private const val TALL = 4125

class SheetGridTest {
    @Test fun theChoiceOfPagesComesBeforeGrouping() {
        val odd = PageChoice.ODD.pages(8).chunked(2)
        assertEquals(listOf(listOf(1, 3), listOf(5, 7)), odd)
        for ((pages, sheets) in mapOf(1 to 1, 3 to 2, 5 to 3, 8 to 4)) assertEquals(sheets, PageChoice.ALL.pages(pages).chunked(2).size)
        for ((pages, sheets) in mapOf(1 to 1, 3 to 1, 5 to 2, 8 to 2)) assertEquals(sheets, PageChoice.ALL.pages(pages).chunked(4).size)
    }

    @Test fun copiesReverseAndDoubleSidedWorkOnTheGroupedSides() {
        val sides = (1..5).toList().chunked(2)
        assertEquals(listOf(listOf(5), listOf(3, 4), listOf(1, 2)), printOrder(sides, 1, reverse = true))
        assertEquals(listOf(listOf(1, 2), listOf(3, 4), listOf(5), listOf(1, 2), listOf(3, 4), listOf(5)), printOrder(sides, 2, false))
        val job = DoubleSided.of(sides, 2)
        assertEquals(listOf(listOf(1, 2), listOf(5), listOf(1, 2), listOf(5)), job.fronts)
        assertEquals(listOf(listOf(3, 4), null, listOf(3, 4), null), job.backs)
    }

    @Test fun orientationOfTheSheet() {
        val wide = setOf(2, 3, 4)
        assertTrue("two always side by side", SheetGrid.of(2, listOf(1)) { false }.landscape)
        assertFalse(SheetGrid.of(4, listOf(1, 5, 6)) { it in wide }.landscape)
        assertFalse("half is not mostly", SheetGrid.of(4, listOf(1, 2)) { it in wide }.landscape)
        assertTrue(SheetGrid.of(4, listOf(1, 2, 3)) { it in wide }.landscape)
        assertEquals(SheetGrid.SINGLE, SheetGrid.of(1, listOf(2)) { true })
    }

    /** Every page keeps its shape inside its own cell, whatever its shape. */
    @Test fun pagesStayInTheirCellsAndKeepTheirShape() {
        for (grid in listOf(SheetGrid(2, true), SheetGrid(4, false), SheetGrid(4, true))) {
            val sheetWidth = if (grid.landscape) TALL else WIDE
            val sheetHeight = if (grid.landscape) WIDE else TALL
            for ((w, h) in listOf(595 to 842, 842 to 595, 100 to 2000, 2000 to 100, 500 to 500)) {
                val places = (0 until grid.perSheet).map { cell ->
                    val fit = grid.onSheet(cell, w, h, WIDE, TALL)
                    assertFalse(fit.turned)
                    listOf(fit.offsetX, fit.offsetY, fit.offsetX + w * fit.scale, fit.offsetY + h * fit.scale)
                }
                for ((left, top, right, bottom) in places) {
                    assertTrue(left >= -0.01f && top >= -0.01f && right <= sheetWidth + 0.01f && bottom <= sheetHeight + 0.01f)
                }
                for (i in places.indices) for (j in i + 1 until places.size) {
                    val (a, b) = places[i] to places[j]
                    val apart = maxOf(b[0] - a[2], a[0] - b[2], b[1] - a[3], a[1] - b[3])
                    assertTrue("a gap between cells", apart >= SheetGrid.GAP - 0.01f)
                }
            }
        }
    }

    @Test fun leftToRightThenTopToBottomAndCentred() {
        val grid = SheetGrid(4, false)
        val fits = (0..3).map { grid.onSheet(it, 500, 500, WIDE, TALL) }
        assertTrue(fits[1].offsetX > fits[0].offsetX && fits[1].offsetY == fits[0].offsetY)
        assertTrue(fits[2].offsetY > fits[0].offsetY && fits[2].offsetX == fits[0].offsetX)
        val cellWidth = (WIDE - SheetGrid.GAP) / 2f
        val cellHeight = (TALL - SheetGrid.GAP) / 2f
        assertEquals(0f, fits[0].offsetX, 0.01f)
        assertEquals((cellHeight - cellWidth) / 2, fits[0].offsetY, 0.01f)
    }

    @Test fun aLandscapeSheetIsTurnedClockwiseOnThePaper() {
        val grid = SheetGrid(2, true)
        for (cell in 0..1) {
            val read = grid.onSheet(cell, 595, 842, WIDE, TALL)
            val paper = grid.onPaper(cell, 595, 842, WIDE, TALL)
            assertTrue(paper.turned)
            assertEquals(read.scale, paper.scale, 0f)
            assertEquals("the left of the sheet is the top of the paper", read.offsetX, paper.offsetY, 0f)
            assertEquals("the top of the sheet is the right of the paper", read.offsetY, paper.offsetX, 0f)
        }
        assertEquals(SheetGrid(4, false).onSheet(3, 595, 842, WIDE, TALL), SheetGrid(4, false).onPaper(3, 595, 842, WIDE, TALL))
    }
}
