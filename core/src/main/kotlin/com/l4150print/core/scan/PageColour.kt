/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.scan

import kotlin.math.abs

/** What a page is saved as. */
enum class PageColour { COLOUR, GREY, MONO }

/**
 * Whether a scanned page has any colour on it. [pixels] is the page shrunk to roughly 75 dpi, which
 * averages out the coloured fringes scanners leave around black text. Colour is measured against the
 * page's own paper, because scans of white paper have a slight tint. A few coloured pixels are dust.
 */
fun hasColour(pixels: IntArray): Boolean {
    if (pixels.isEmpty()) return false
    val blue = IntArray(512)
    val red = IntArray(512)
    for (p in pixels) {
        blue[blueness(p) + 255]++
        red[redness(p) + 255]++
    }
    val paperBlue = median(blue, pixels.size) - 255
    val paperRed = median(red, pixels.size) - 255
    val coloured = pixels.count { abs(blueness(it) - paperBlue) > TINT || abs(redness(it) - paperRed) > TINT }
    return coloured > pixels.size * DUST
}

/**
 * The brightness below which a pixel of a grey page becomes black, from the page's [histogram] of 256
 * steps. Splits ink from paper where the two differ most (Otsu's method), within limits, so that an
 * empty page stays white instead of showing the paper's grain.
 */
fun blackLimit(histogram: IntArray): Int {
    val total = histogram.sumOf { it.toLong() }
    val sum = histogram.withIndex().sumOf { (value, count) -> value.toLong() * count }
    var below = 0L
    var sumBelow = 0L
    var best = 0.0
    var first = 128
    var last = 128
    for (value in 0..254) {
        below += histogram[value]
        sumBelow += value.toLong() * histogram[value]
        val above = total - below
        if (below == 0L || above == 0L) continue
        val gap = sumBelow.toDouble() / below - (sum - sumBelow).toDouble() / above
        val spread = below.toDouble() * above * gap * gap
        if (spread > best) {
            best = spread
            first = value + 1
        }
        if (spread >= best) last = value + 1
    }
    return ((first + last) / 2).coerceIn(90, 190)
}

/** Brightness of a colour, 0 to 255. */
fun brightness(p: Int): Int = (299 * (p shr 16 and 255) + 587 * (p shr 8 and 255) + 114 * (p and 255)) / 1000

private fun blueness(p: Int) = (p and 255) - brightness(p)
private fun redness(p: Int) = (p shr 16 and 255) - brightness(p)

private fun median(counts: IntArray, total: Int): Int {
    var seen = 0
    for (i in counts.indices) {
        seen += counts[i]
        if (seen * 2L >= total) return i
    }
    return counts.lastIndex
}

private const val TINT = 28
private const val DUST = 0.0003
