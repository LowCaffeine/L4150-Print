/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.ocr

import kotlin.math.max
import kotlin.math.min

/** A picture as 0xRRGGBB values, seen after a clockwise turn by [quarters] of a full turn. */
internal class Pixels(private val data: IntArray, private val dataWidth: Int, private val dataHeight: Int, quarters: Int = 0) {
    private val turn = quarters.mod(4)
    val width = if (turn % 2 == 0) dataWidth else dataHeight
    val height = if (turn % 2 == 0) dataHeight else dataWidth

    /** The colour at a place, or at the nearest place inside the picture. */
    fun at(x: Int, y: Int): Int {
        val column = min(max(x, 0), width - 1)
        val row = min(max(y, 0), height - 1)
        return when (turn) {
            0 -> data[row * dataWidth + column]
            1 -> data[(dataHeight - 1 - column) * dataWidth + row]
            2 -> data[(dataHeight - 1 - row) * dataWidth + dataWidth - 1 - column]
            else -> data[column * dataWidth + dataWidth - 1 - row]
        }
    }
}
