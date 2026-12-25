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
 * Where a page of any size goes in the printable area: as large as fits, centred, never cropped, and
 * turned a quarter clockwise when that suits its shape. Offsets are where the turned content starts.
 */
data class PageFit(val scale: Float, val offsetX: Float, val offsetY: Float, val turned: Boolean) {
    companion object {
        fun of(width: Int, height: Int, areaWidth: Int, areaHeight: Int): PageFit {
            require(width > 0 && height > 0) { "Empty page" }
            val turned = width != height && (width > height) != (areaWidth > areaHeight)
            val w = if (turned) height else width
            val h = if (turned) width else height
            val scale = minOf(areaWidth.toFloat() / w, areaHeight.toFloat() / h)
            return PageFit(scale, (areaWidth - w * scale) / 2, (areaHeight - h * scale) / 2, turned)
        }
    }
}
