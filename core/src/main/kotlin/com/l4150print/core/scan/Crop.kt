/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.scan

import kotlin.math.roundToInt

/** The part of a page to keep, as shares of its width and height. */
data class Crop(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val isWhole get() = this == WHOLE

    /** The same part after the page has been turned clockwise by [quarters] of a full turn. */
    fun turned(quarters: Int): Crop = when (quarters.mod(4)) {
        0 -> this
        1 -> Crop(1 - bottom, left, 1 - top, right)
        2 -> Crop(1 - right, 1 - bottom, 1 - left, 1 - top)
        else -> Crop(top, 1 - right, bottom, 1 - left)
    }

    /** Left, top, right and bottom in pixels of a picture. At least one pixel in both directions. */
    fun pixels(width: Int, height: Int): IntArray {
        val x = (left * width).roundToInt().coerceIn(0, width - 1)
        val y = (top * height).roundToInt().coerceIn(0, height - 1)
        return intArrayOf(x, y, (right * width).roundToInt().coerceIn(x + 1, width), (bottom * height).roundToInt().coerceIn(y + 1, height))
    }

    companion object {
        val WHOLE = Crop(0f, 0f, 1f, 1f)
    }
}
