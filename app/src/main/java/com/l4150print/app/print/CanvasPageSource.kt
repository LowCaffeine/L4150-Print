/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.print

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.l4150print.core.escpr.BAND_ROWS
import com.l4150print.core.escpr.PageLayout
import com.l4150print.core.escpr.PageSource

/** Turns anything that draws on a full-page canvas into pixels, one band at a time. */
class CanvasPageSource(
    private val layout: PageLayout = PageLayout.A4,
    private val draw: (Canvas) -> Unit,
) : PageSource {
    private val bitmap = Bitmap.createBitmap(layout.printWidth, BAND_ROWS, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)

    override fun readBand(top: Int, rows: Int, argb: IntArray) {
        bitmap.eraseColor(Color.WHITE)
        canvas.save()
        canvas.translate(0f, -top.toFloat())
        draw(canvas)
        canvas.restore()
        bitmap.getPixels(argb, 0, layout.printWidth, 0, 0, layout.printWidth, rows)
    }
}
