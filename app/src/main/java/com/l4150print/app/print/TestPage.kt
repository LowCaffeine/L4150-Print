/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.print

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import com.l4150print.core.escpr.PageLayout

/**
 * A light-on-ink page that shows whether position, size, colour and detail are right: corner marks at
 * the printable edges, a 100 mm ruler, colour patches, two ramps, fine lines and small text.
 */
class TestPage(private val layout: PageLayout = PageLayout.A4) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint().apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 4f }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    private val rampLeft = mm(20f)
    private val rampRight = mm(120f)
    private val grey = LinearGradient(rampLeft, 0f, rampRight, 0f, Color.BLACK, Color.WHITE, Shader.TileMode.CLAMP)
    private val rainbow = LinearGradient(
        rampLeft, 0f, rampRight, 0f,
        intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA),
        null, Shader.TileMode.CLAMP,
    )

    fun draw(c: Canvas) {
        corners(c)
        write(c, "L4150 Print test page", 20f, 28f, 8f, bold = true)
        write(c, "Sent straight from the phone or tablet", 20f, 36f, 4f)

        write(c, "This line should measure 100 mm", 20f, 50f, 3.5f)
        c.drawLine(mm(20f), mm(56f), mm(120f), mm(56f), line)
        for (i in 0..10) {
            val x = mm(20f + i * 10)
            c.drawLine(x, mm(if (i % 5 == 0) 53f else 54.5f), x, mm(56f), line)
        }

        PATCHES.forEachIndexed { i, (name, colour) ->
            val left = 20f + i * 14.5f
            fill.color = colour
            c.drawRect(mm(left), mm(66f), mm(left + 12f), mm(78f), fill)
            write(c, name, left, 82f, 2.8f)
        }

        ramp(c, grey, 90f)
        ramp(c, rainbow, 102f)

        write(c, "Fine lines", 20f, 122f, 3.5f)
        for (width in 1..4) {
            line.strokeWidth = width.toFloat()
            for (i in 0 until 8) {
                val x = mm(20f + (width - 1) * 26f) + i * width * 4
                c.drawLine(x, mm(125f), x, mm(135f), line)
            }
        }
        line.strokeWidth = 4f

        var y = 146f
        for (points in listOf(6, 8, 10, 12)) {
            val size = points * 25.4f / 72
            write(c, "$points point: The quick brown fox jumps over the lazy dog 0123456789", 20f, y, size)
            y += size * 1.7f
        }
    }

    private fun corners(c: Canvas) {
        val w = layout.printWidth.toFloat()
        val h = layout.printHeight.toFloat()
        val size = mm(8f)
        for (x in listOf(2f, w - 2)) for (y in listOf(2f, h - 2)) {
            c.drawLine(x, y, if (x < w / 2) x + size else x - size, y, line)
            c.drawLine(x, y, x, if (y < h / 2) y + size else y - size, line)
        }
    }

    private fun ramp(c: Canvas, shader: Shader, top: Float) {
        fill.color = Color.BLACK
        fill.shader = shader
        c.drawRect(rampLeft, mm(top), rampRight, mm(top + 8f), fill)
        fill.shader = null
    }

    private fun write(c: Canvas, s: String, x: Float, y: Float, sizeMm: Float, bold: Boolean = false) {
        text.textSize = mm(sizeMm)
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(s, mm(x), mm(y), text)
    }

    private fun mm(v: Float) = v * PageLayout.DPI / 25.4f

    private companion object {
        val PATCHES = listOf(
            "Cyan" to Color.CYAN, "Magenta" to Color.MAGENTA, "Yellow" to Color.YELLOW, "Black" to Color.BLACK,
            "Red" to Color.RED, "Green" to Color.GREEN, "Blue" to Color.BLUE,
        )
    }
}
