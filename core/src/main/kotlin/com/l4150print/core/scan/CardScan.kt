/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.scan

/** Scanning both sides of an ID card, and where they go on the A4 copy. */
object CardScan {
    const val DPI = 300

    /**
     * The corner of the glass that is scanned: from the scanner's own origin, a card and some room for it
     * to lie crooked or off. Its long side runs along the short side of the glass. Not yet tried on a real
     * L4150: if the card turns out to lie elsewhere, move the area here (x and y, in pixels).
     */
    val area = ScanArea(DPI, width = pixels(95.0), height = pixels(64.0), x = 0, y = 0)

    private const val A4_WIDTH = 210 / 25.4 // inches
    private const val A4_HEIGHT = 297 / 25.4

    /**
     * Where a scan of [width] x [height] pixels goes, as inches from the upper left corner of an A4 page:
     * centred, with the front around the first third of the page and the back around the second.
     * [side] is 0 for the front and 1 for the back.
     */
    fun place(side: Int, width: Int, height: Int): Pair<Double, Double> =
        (A4_WIDTH - width.toDouble() / DPI) / 2 to A4_HEIGHT * (side + 1) / 3 - height.toDouble() / DPI / 2

    /** At least [mm], as a multiple of 8. */
    private fun pixels(mm: Double) = Math.ceil(mm / 25.4 * DPI / 8).toInt() * 8
}
