/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.scan

import kotlin.math.hypot

/**
 * A word on a picture, in pixels from the upper left corner. The word stands on the line from [x0], [y0]
 * to [x1], [y1] and reaches [height] up from there, so it can run in any direction.
 */
data class Word(
    /** The letters from left to right as they stand on the paper, also those of Arabic. PDFs hold text like that. */
    val text: String,
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
    val height: Float,
    /** Whether the next word is on another line. */
    val endsLine: Boolean = false,
) {
    val width get() = hypot(x1 - x0, y1 - y0)

    /**
     * The same word on the picture it was read from, when that was made [scale] times smaller and then turned
     * clockwise by [quarters] for reading. [width] and [height] are those of the smaller picture before the turn.
     */
    fun original(quarters: Int, width: Int, height: Int, scale: Float): Word {
        fun x(x: Float, y: Float) = scale * when (quarters.mod(4)) {
            0 -> x
            1 -> y
            2 -> width - x
            else -> width - y
        }
        fun y(x: Float, y: Float) = scale * when (quarters.mod(4)) {
            0 -> y
            1 -> height - x
            2 -> height - y
            else -> x
        }
        return copy(x0 = x(x0, y0), y0 = y(x0, y0), x1 = x(x1, y1), y1 = y(x1, y1), height = this.height * scale)
    }
}
