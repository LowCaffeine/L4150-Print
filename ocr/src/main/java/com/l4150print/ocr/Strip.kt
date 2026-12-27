/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.ocr

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The picture of one line, cut out along its [box] and brought to the height the models read. */
internal class Strip(page: Pixels, val box: Box) {
    /** Page pixels for each pixel of the strip. */
    val scale = box.height / HEIGHT
    private val used = max(1, (box.width / scale).roundToInt())

    /** Multiples of a fixed width, with the rest left empty. Then the models meet fewer different sizes. */
    val width = max(MINIMUM, ceil(used / STEP.toDouble()).toInt() * STEP)
    private val colours = IntArray(used * HEIGHT)

    init {
        // Several points for each pixel when it gets smaller, and a mixture of the nearest four when it gets larger.
        val points = scale.roundToInt().coerceIn(1, 4)
        for (y in 0 until HEIGHT) for (x in 0 until used) {
            var red = 0.0
            var green = 0.0
            var blue = 0.0
            for (j in 0 until points) for (i in 0 until points) {
                val along = (x + (i + 0.5) / points) * scale
                val below = (y + (j + 0.5) / points) * scale
                val px = box.pageX(along, below) - 0.5
                val py = box.pageY(along, below) - 0.5
                val left = floor(px).toInt()
                val top = floor(py).toInt()
                val fx = px - left
                val fy = py - top
                for (corner in 0..3) {
                    val share = (if (corner % 2 == 0) 1 - fx else fx) * (if (corner < 2) 1 - fy else fy)
                    val colour = page.at(left + corner % 2, top + corner / 2)
                    red += share * (colour shr 16 and 255)
                    green += share * (colour shr 8 and 255)
                    blue += share * (colour and 255)
                }
            }
            val count = points * points
            colours[y * used + x] = (red / count).roundToInt() shl 16 or ((green / count).roundToInt() shl 8) or (blue / count).roundToInt()
        }
    }

    /** Blue, green and red one after the other, from -1 to 1. */
    fun forModel(): FloatArray {
        val area = width * HEIGHT
        val values = FloatArray(3 * area)
        for (y in 0 until HEIGHT) for (x in 0 until used) {
            val colour = colours[y * used + x]
            val at = y * width + x
            values[at] = (colour and 255) / 127.5f - 1
            values[area + at] = (colour shr 8 and 255) / 127.5f - 1
            values[2 * area + at] = (colour shr 16 and 255) / 127.5f - 1
        }
        return values
    }

    private val ink: BooleanArray by lazy {
        val light = IntArray(colours.size) { colours[it].let { c -> (c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255) } }
        val paper = light.sorted()[light.size / 2] // most of a line is paper, whatever its colour
        val strongest = light.maxOf { abs(it - paper) }
        BooleanArray(light.size) { abs(light[it] - paper) * 3 > strongest }
    }

    /** Columns with a letter in them. The outermost rows can belong to the lines above and below. */
    private val columns by lazy { BooleanArray(used) { x -> (EDGE until HEIGHT - EDGE).any { ink[it * used + x] } } }

    /** The first and the last column with a letter, or the whole strip if there are none. */
    val ends: Pair<Double, Double> by lazy {
        val first = columns.indexOf(true)
        if (first < 0) 0.0 to used.toDouble() else first.toDouble() to columns.lastIndexOf(true) + 1.0
    }

    /** How many columns between two places have something printed in them. */
    fun inked(from: Double, to: Double) = (max(from.toInt(), 0) until min(to.toInt(), used)).count { columns[it] }

    /** The pieces of the line that have gaps of at least [gap] columns between them. */
    fun pieces(gap: Double): List<Pair<Double, Double>> {
        val pieces = ArrayList<Pair<Double, Double>>()
        for (x in 0 until used) if (columns[x]) {
            val before = pieces.lastOrNull()
            if (before == null || x - before.second >= gap) pieces += x.toDouble() to x + 1.0 else pieces[pieces.lastIndex] = before.first to x + 1.0
        }
        return pieces.ifEmpty { listOf(0.0 to used.toDouble()) }
    }

    /** The widest gap between two letters: where the left word ends and the right one begins. */
    fun gap(from: Double, to: Double): Pair<Double, Double> {
        var best = 0..-1
        var start = -1
        val last = min(to.toInt(), used - 1)
        for (x in max(from.toInt(), 0)..last + 1) {
            val free = x <= last && !columns[x]
            if (free && start < 0) start = x
            if (!free && start >= 0) {
                if (x - start > best.last - best.first + 1) best = start until x
                start = -1
            }
        }
        val middle = (from + to) / 2
        return if (best.isEmpty()) middle to middle else best.first.toDouble() to best.last + 1.0
    }

    /** The upper and the lower edge of the letters. */
    val edges: Pair<Double, Double> by lazy {
        val rows = (0 until HEIGHT).map { y -> (0 until used).count { ink[y * used + it] } }
        val enough = rows.max() * 0.08
        // From the middle outwards, so that the lines above and below do not count.
        var top = HEIGHT / 2
        while (top > 0 && rows[top - 1] > enough) top--
        var bottom = HEIGHT / 2
        while (bottom < HEIGHT && rows[bottom] > enough) bottom++
        if (bottom - top < HEIGHT / 4) HEIGHT * 0.15 to HEIGHT * 0.85 else top.toDouble() to bottom.toDouble()
    }

    companion object {
        const val HEIGHT = 48
        private const val STEP = 64
        private const val MINIMUM = 128
        private const val EDGE = 5
    }
}
