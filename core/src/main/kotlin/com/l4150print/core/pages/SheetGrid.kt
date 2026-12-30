/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.pages

/**
 * How several pages share one side of a sheet: 2 side by side, or 4 in two rows of two. Pages go from
 * left to right, then from top to bottom, as seen on the sheet held the way [landscape] says.
 */
data class SheetGrid(val perSheet: Int, val landscape: Boolean) {
    /**
     * Where a page of [width] by [height] goes in [cell] (from 0): as large as fits, centred, never cropped
     * and never turned by itself. [areaWidth] and [areaHeight] are the printable area of the paper, which
     * is upright; offsets are in the sheet as it is read, so for a landscape sheet its width is [areaHeight].
     */
    fun onSheet(cell: Int, width: Int, height: Int, areaWidth: Int, areaHeight: Int): PageFit {
        require(width > 0 && height > 0) { "Empty page" }
        val columns = if (perSheet > 1) 2 else 1
        val rows = if (perSheet > 2) 2 else 1
        val cellWidth = ((if (landscape) areaHeight else areaWidth) - (columns - 1) * GAP) / columns.toFloat()
        val cellHeight = ((if (landscape) areaWidth else areaHeight) - (rows - 1) * GAP) / rows.toFloat()
        val scale = minOf(cellWidth / width, cellHeight / height)
        return PageFit(
            scale,
            cell % columns * (cellWidth + GAP) + (cellWidth - width * scale) / 2,
            cell / columns * (cellHeight + GAP) + (cellHeight - height * scale) / 2,
            turned = false,
        )
    }

    /** The same place on the paper. A landscape sheet is turned a quarter clockwise, like a landscape page. */
    fun onPaper(cell: Int, width: Int, height: Int, areaWidth: Int, areaHeight: Int): PageFit {
        val fit = onSheet(cell, width, height, areaWidth, areaHeight)
        // Offsets of a turned fit count from the paper's right edge and from its top.
        return if (landscape) PageFit(fit.scale, fit.offsetY, fit.offsetX, turned = true) else fit
    }

    companion object {
        /** Between two pages on a sheet, in printer pixels: 5 mm. */
        const val GAP = 72

        val SINGLE = SheetGrid(1, false)

        /** The sheet for [pages]: two go side by side; four stand upright unless most pages are wider than tall. */
        fun of(perSheet: Int, pages: List<Int>, isWide: (Int) -> Boolean) =
            SheetGrid(perSheet, perSheet == 2 || perSheet == 4 && pages.count(isWide) * 2 > pages.size)
    }
}
