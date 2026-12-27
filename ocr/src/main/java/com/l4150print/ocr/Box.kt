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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A piece of a line of text: a rectangle around ([x], [y]) whose [width] runs at [angle], clockwise from the right. */
internal data class Box(val x: Double, val y: Double, val width: Double, val height: Double, val angle: Double) {
    private val across = cos(angle)
    private val down = sin(angle)

    /** The place on the page that is [along] to the right of the box's left end and [below] its upper edge. */
    fun pageX(along: Double, below: Double) = x + (along - width / 2) * across - (below - height / 2) * down
    fun pageY(along: Double, below: Double) = y + (along - width / 2) * down + (below - height / 2) * across

    val left get() = corners(::pageX).min()
    val right get() = corners(::pageX).max()
    val top get() = corners(::pageY).min()
    val bottom get() = corners(::pageY).max()

    private fun corners(place: (Double, Double) -> Double) =
        listOf(place(0.0, 0.0), place(width, 0.0), place(0.0, height), place(width, height))

    fun grown(by: Double) = copy(width = width + 2 * by, height = height + 2 * by)

    fun scaled(byX: Double, byY: Double) = Box(x * byX, y * byY, width * byX, height * byY, angle)

    /** The piece of it between two places along the line. */
    fun part(from: Double, to: Double) = Box(pageX((from + to) / 2, height / 2), pageY((from + to) / 2, height / 2), to - from, height, angle)

    /** The same rectangle with its text running upwards or downwards instead. */
    fun sideways(turn: Double) = Box(x, y, height, width, angle + turn)

    companion object {
        /** The smallest rectangle around [points] (x and y in turn) whose sides run at [angle]. */
        fun around(points: DoubleArray, angle: Double): Box {
            val across = cos(angle)
            val down = sin(angle)
            var left = Double.MAX_VALUE
            var right = -Double.MAX_VALUE
            var top = Double.MAX_VALUE
            var bottom = -Double.MAX_VALUE
            for (i in points.indices step 2) {
                val along = points[i] * across + points[i + 1] * down
                val below = points[i + 1] * across - points[i] * down
                left = min(left, along)
                right = max(right, along)
                top = min(top, below)
                bottom = max(bottom, below)
            }
            val along = (left + right) / 2
            val below = (top + bottom) / 2
            return Box(along * across - below * down, along * down + below * across, right - left, bottom - top, angle)
        }

        /** The smallest rectangle around [points], at whatever angle between -45 and 45 degrees that is. */
        fun around(points: DoubleArray): Box {
            val hull = hull(points)
            var best = around(hull, 0.0)
            for (i in hull.indices step 2) {
                val next = (i + 2) % hull.size
                val x = hull[next] - hull[i]
                val y = hull[next + 1] - hull[i + 1]
                if (hypot(x, y) == 0.0) continue
                var angle = Math.atan2(y, x)
                while (angle > Math.PI / 4) angle -= Math.PI / 2
                while (angle <= -Math.PI / 4) angle += Math.PI / 2
                val box = around(hull, angle)
                if (box.width * box.height < best.width * best.height - 1e-6) best = box
            }
            return best
        }

        /** The corners of the convex shape around [points]. */
        fun hull(points: DoubleArray): DoubleArray {
            val order = (points.indices step 2).sortedWith(compareBy({ points[it] }, { points[it + 1] }))
            fun half(order: List<Int>): List<Int> {
                val chain = ArrayList<Int>()
                for (c in order) {
                    while (chain.size >= 2) {
                        val a = chain[chain.size - 2]
                        val b = chain[chain.size - 1]
                        val turn = (points[b] - points[a]) * (points[c + 1] - points[a + 1]) - (points[b + 1] - points[a + 1]) * (points[c] - points[a])
                        if (turn > 0) break
                        chain.removeAt(chain.size - 1)
                    }
                    chain += c
                }
                return chain.dropLast(1)
            }
            val corners = half(order) + half(order.reversed())
            if (corners.isEmpty()) return points.copyOf(2)
            return DoubleArray(corners.size * 2) { points[corners[it / 2] + it % 2] }
        }
    }
}
