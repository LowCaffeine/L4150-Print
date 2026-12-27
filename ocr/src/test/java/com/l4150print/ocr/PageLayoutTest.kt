/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/** Everything around the models. The models themselves are tested on a device, see SearchablePdfTest in the app. */
class PageLayoutTest {
    private val paper = 0xF3F8FA
    private val black = 0x232326

    /** A strip of a page of [width] x 48 pixels with black bars between the given columns. */
    private fun strip(width: Int, vararg bars: IntRange, rows: IntRange = 12..35): Strip {
        val pixels = IntArray(width * 48) { if (it / width in rows && bars.any { bar -> it % width in bar }) black else paper }
        return Strip(Pixels(pixels, width, 48), Box(width / 2.0, 24.0, width.toDouble(), 48.0, 0.0))
    }

    private fun line(vararg letters: Pair<String, Int>, sure: Double = 1.0) = Line(letters.map { (text, at) -> Letter(text, at.toDouble(), sure) })

    @Test fun turnedPicturesAreSeenUpright() {
        // 1 2 3
        // 4 5 6
        val seen = (0..3).map { turn ->
            val pixels = Pixels(intArrayOf(1, 2, 3, 4, 5, 6), 3, 2, turn)
            (0 until pixels.height).joinToString("/") { y -> (0 until pixels.width).joinToString("") { x -> pixels.at(x, y).toString() } }
        }
        assertEquals(listOf("123/456", "41/52/63", "654/321", "36/25/14"), seen)
        assertEquals("the edge goes on outside", 6, Pixels(intArrayOf(1, 2, 3, 4, 5, 6), 3, 2).at(9, 9))
    }

    @Test fun skewedLinesAreMeasuredAlongTheirDirection() {
        val angle = 0.05
        val points = ArrayList<Double>()
        for (along in -100..100) for (below in -8..8 step 16) {
            points += 300 + along * cos(angle) - below * sin(angle)
            points += 200 + along * sin(angle) + below * cos(angle)
        }
        val box = Box.around(points.toDoubleArray())
        assertEquals(angle, box.angle, 1e-6)
        assertEquals(200.0, box.width, 1e-6)
        assertEquals(16.0, box.height, 1e-6)
        assertEquals(300.0, box.x, 1e-6)
        assertEquals(200.0, box.y, 1e-6)
    }

    @Test fun coresOfLinesBecomeBoxesOfTheirSize() {
        val width = 320
        val likely = FloatArray(width * 160)
        fun core(columns: IntRange, rows: IntRange, value: Float) = rows.forEach { y -> columns.forEach { x -> likely[y * width + x] = value } }
        core(40..239, 30..39, 0.9f)
        core(40..99, 90..99, 0.9f)
        core(150..249, 90..99, 0.3f) // found, but not sure enough
        val boxes = LineFinder.boxes(likely, width, 160)
        assertEquals(2, boxes.size)
        val line = boxes.minBy { it.y }
        assertEquals(140.0, line.x, 0.1)
        assertEquals(35.0, line.y, 0.1)
        assertTrue("${line.height}", line.height in 20.0..26.0)
        assertTrue("${line.width}", line.width in 210.0..216.0)
    }

    @Test fun columnsAreReadOneAfterTheOther() {
        fun box(left: Int, right: Int, y: Int) = Box((left + right) / 2.0, y.toDouble(), (right - left).toDouble(), 12.0, 0.0)
        val pieces = mapOf(
            "title" to box(50, 500, 40), "left 1" to box(50, 250, 80), "right 1" to box(300, 500, 80),
            "left 2" to box(50, 240, 100), "right 2" to box(300, 490, 100), "end" to box(50, 500, 140),
        )
        val names = listOf("right 2", "end", "left 1", "title", "right 1", "left 2")
        assertEquals(listOf("title", "left 1", "left 2", "right 1", "right 2", "end"), readingOrder(names, false) { pieces.getValue(it) })
        assertEquals(listOf("title", "right 1", "right 2", "left 1", "left 2", "end"), readingOrder(names, true) { pieces.getValue(it) })
    }

    @Test fun wordsEndWhereTheirLettersEnd() {
        val strip = strip(200, 10..19, 22..31, 60..69, 72..90)
        val words = words(strip, line("a" to 16, "b" to 25, " " to 45, "c" to 66, "d" to 80))
        assertEquals(listOf("ab", "cd"), words.map { it.text })
        assertEquals(listOf(10f, 60f), words.map { it.x0 })
        assertEquals(listOf(32f, 91f), words.map { it.x1 })
        assertEquals(listOf(false, true), words.map { it.endsLine })
        assertEquals(36f, words[0].y0, 0.01f)
        assertEquals(24f, words[0].height, 0.01f)
    }

    @Test fun spacesOfTheModelCountHoweverNarrow() {
        val strip = strip(300, 10..40, 60..90, 95..125, 145..175)
        val parts = split(strip, line("ا" to 25, " " to 50, "ب" to 75, " " to 92, "ت" to 110, " " to 135, "ث" to 160))
        assertEquals(listOf("ا", "ب", "ت", "ث"), parts.map { part -> part.letters.joinToString("") { it.text } })
    }

    @Test fun gapsBetweenArabicWordsCountWithoutASpace() {
        val strip = strip(300, 10..40, 60..90, 110..140, 160..190)
        val arabic = split(strip, line("ا" to 25, " " to 50, "ب" to 75, "ت" to 125, " " to 150, "ث" to 175))
        assertEquals(4, arabic.size)
        val digits = split(strip, line("1" to 25, " " to 50, "2" to 75, "3" to 125, " " to 150, "4" to 175))
        assertEquals("digits stand apart", listOf("1", "23", "4"), digits.map { part -> part.letters.joinToString("") { it.text } })
    }

    @Test fun wordsThatWereLeftOutAreDoubtful() {
        val strip = strip(300, 10..40, 60..130, 150..180)
        val parts = split(strip, line("ا" to 25, " " to 50, " " to 140, "ث" to 165))
        assertEquals(listOf(false, true, false), parts.map { it.doubtful(strip) })
        assertTrue("not sure", split(strip, line("x" to 25, sure = 0.4)).first().doubtful(strip))
    }
}
