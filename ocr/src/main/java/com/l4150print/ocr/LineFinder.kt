/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Finds the lines of text on a page with a detection model of PaddleOCR. The model says for every point how likely
 * it lies in the core of a line. The cores are kept apart, measured and grown to the size of the letters.
 */
internal class LineFinder(private val environment: OrtEnvironment, private val session: OrtSession, private val longSide: Int = LONG_SIDE) {
    fun find(page: Pixels): List<Box> {
        val scale = min(1.0, longSide.toDouble() / max(page.width, page.height))
        val width = multiple(page.width * scale)
        val height = multiple(page.height * scale)
        val likely = OnnxTensor.createTensor(environment, shrunk(page, width, height), longArrayOf(1, 3, height.toLong(), width.toLong())).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use { result ->
                val map = (result[0] as OnnxTensor).floatBuffer
                FloatArray(width * height).also(map::get)
            }
        }
        return boxes(likely, width, height).map { it.scaled(page.width.toDouble() / width, page.height.toDouble() / height) }
    }

    /** The model takes sides that can be divided by 32. */
    private fun multiple(side: Double) = max(1, (side / 32).roundToInt()) * 32

    /** The page at the size for the model: blue, green and red one after the other, around zero. */
    private fun shrunk(page: Pixels, width: Int, height: Int): FloatBuffer {
        val target = ByteBuffer.allocateDirect(width * height * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val area = width * height
        for (y in 0 until height) {
            val top = (y.toLong() * page.height / height).toInt()
            val bottom = max(top + 1, ((y + 1L) * page.height / height).toInt())
            for (x in 0 until width) {
                val left = (x.toLong() * page.width / width).toInt()
                val right = max(left + 1, ((x + 1L) * page.width / width).toInt())
                var red = 0
                var green = 0
                var blue = 0
                for (row in top until bottom) for (column in left until right) {
                    val colour = page.at(column, row)
                    red += colour shr 16 and 255
                    green += colour shr 8 and 255
                    blue += colour and 255
                }
                val count = (bottom - top) * (right - left) * 255f
                val at = y * width + x
                target.put(at, (blue / count - 0.485f) / 0.229f)
                target.put(area + at, (green / count - 0.456f) / 0.224f)
                target.put(2 * area + at, (red / count - 0.406f) / 0.225f)
            }
        }
        return target
    }

    internal companion object {
        const val LONG_SIDE = 1920
        private const val CORE = 0.2f
        private const val SURE = 0.45
        private const val GROWTH = 1.4
        private const val LONG = 3 // times as wide as high: long enough to tell the angle

        fun boxes(likely: FloatArray, width: Int, height: Int): List<Box> {
            val cores = cores(likely, width, height)
            val free = cores.map { Box.around(it) }
            // Short words do not show how the page lies on the glass, so they take the angle of the long lines.
            val angle = free.filter { it.width > LONG * it.height }.map { it.angle }.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
            return cores.zip(free).map { (points, box) -> if (box.width > LONG * box.height) box else Box.around(points, angle) }
                .filter { min(it.width, it.height) >= 2 && sure(it, likely, width, height) >= SURE }
                .map { it.grown(it.width * it.height * GROWTH / (2 * (it.width + it.height))) }
        }

        /** The corners of the convex shape around each group of connected points. */
        private fun cores(likely: FloatArray, width: Int, height: Int): List<DoubleArray> {
            val seen = BooleanArray(width * height)
            var open = IntArray(1024)
            val found = ArrayList<DoubleArray>()
            for (start in likely.indices) {
                if (seen[start] || likely[start] <= CORE) continue
                var count = 0
                open[count++] = start
                seen[start] = true
                val first = HashMap<Int, Int>() // the leftmost and the rightmost point of each row
                val last = HashMap<Int, Int>()
                while (count > 0) {
                    val at = open[--count]
                    val x = at % width
                    val y = at / width
                    first[y] = min(first[y] ?: x, x)
                    last[y] = max(last[y] ?: x, x)
                    for (row in max(y - 1, 0)..min(y + 1, height - 1)) for (column in max(x - 1, 0)..min(x + 1, width - 1)) {
                        val next = row * width + column
                        if (seen[next] || likely[next] <= CORE) continue
                        seen[next] = true
                        if (count == open.size) open = open.copyOf(2 * count)
                        open[count++] = next
                    }
                }
                val points = DoubleArray(first.size * 8)
                var i = 0
                for ((y, left) in first) for (edge in 0..1) {
                    points[i++] = left.toDouble()
                    points[i++] = (y + edge).toDouble()
                    points[i++] = last.getValue(y) + 1.0
                    points[i++] = (y + edge).toDouble()
                }
                found += Box.hull(points)
            }
            return found
        }

        /** How likely the box as a whole is text. */
        private fun sure(box: Box, likely: FloatArray, width: Int, height: Int): Double {
            var sum = 0.0
            var count = 0
            var below = 0.5
            while (below < box.height) {
                var along = 0.5
                while (along < box.width) {
                    val x = box.pageX(along, below).toInt()
                    val y = box.pageY(along, below).toInt()
                    if (x in 0 until width && y in 0 until height) {
                        sum += likely[y * width + x]
                        count++
                    }
                    along++
                }
                below++
            }
            return if (count == 0) 0.0 else sum / count
        }
    }
}
