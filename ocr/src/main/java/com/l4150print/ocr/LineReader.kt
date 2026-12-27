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
import java.nio.FloatBuffer
import kotlin.math.max

/** A character, where its middle is, counted in columns of the [Strip] it was read from, and how sure the model is of it. */
internal class Letter(val text: String, val at: Double, val sure: Double = 1.0) {
    val isSpace get() = text == " "
}

/** The letters of a line from left to right as they are printed. */
internal class Line(val letters: List<Letter>) {
    val sure = if (letters.isEmpty()) 0.0 else letters.sumOf { it.sure } / letters.size
}

/** Reads a line of text with a recognition model of PaddleOCR. [characters] are those the model knows, in its order. */
internal class LineReader(private val environment: OrtEnvironment, private val session: OrtSession, characters: List<String>) {
    private val characters = characters + " " // the last one, which the list leaves out

    fun read(strip: Strip): Line {
        val shape = longArrayOf(1, 3, Strip.HEIGHT.toLong(), strip.width.toLong())
        return OnnxTensor.createTensor(environment, FloatBuffer.wrap(strip.forModel()), shape).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use { result ->
                val output = result[0] as OnnxTensor
                val (_, steps, classes) = output.info.shape
                check(classes.toInt() == characters.size + 1) { "The model has $classes classes for ${characters.size} characters" }
                val likely = FloatArray((steps * classes).toInt()).also(output.floatBuffer::get)
                decode(likely, steps.toInt(), classes.toInt(), strip.width.toDouble() / steps)
            }
        }
    }

    /**
     * The model gives for each step along the line how likely each character is, with class 0 for none. A character
     * goes on over several steps, and the same one twice in a row is kept apart by a step with none.
     */
    private fun decode(likely: FloatArray, steps: Int, classes: Int, stepWidth: Double): Line {
        val letters = ArrayList<Letter>()
        var before = 0
        var first = 0
        var peak = 0f
        fun finish(end: Int) {
            if (before == 0) return
            letters += Letter(characters[before - 1], (first + end) / 2.0 * stepWidth, peak.toDouble())
        }
        for (step in 0 until steps) {
            var best = 0
            for (i in 1 until classes) if (likely[step * classes + i] > likely[step * classes + best]) best = i
            val value = likely[step * classes + best]
            if (best != before) {
                finish(step)
                before = best
                first = step
                peak = value
            } else {
                peak = max(peak, value)
            }
        }
        finish(steps)
        return Line(letters)
    }
}
