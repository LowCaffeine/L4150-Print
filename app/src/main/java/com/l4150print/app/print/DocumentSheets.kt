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
import android.graphics.Color
import com.l4150print.app.document.PrintDocument
import com.l4150print.core.escpr.BAND_ROWS
import com.l4150print.core.escpr.PageLayout
import com.l4150print.core.escpr.PageSource

/** The sheets of a job, all drawn through one shared band bitmap. [pages] are page numbers from 1, or null for an empty side. */
fun documentSheets(
    document: PrintDocument,
    pages: List<Int?>,
    layout: PageLayout = PageLayout.A4,
): List<PageSource> {
    val bitmap = Bitmap.createBitmap(layout.printWidth, BAND_ROWS, Bitmap.Config.ARGB_8888)
    return pages.map { page ->
        if (page == null) EmptySide else object : PageSource {
            override fun readBand(top: Int, rows: Int, argb: IntArray) {
                document.drawBand(page - 1, top, bitmap, layout)
                bitmap.getPixels(argb, 0, layout.printWidth, 0, 0, layout.printWidth, rows)
            }
        }
    }
}

private object EmptySide : PageSource {
    override fun readBand(top: Int, rows: Int, argb: IntArray) = argb.fill(Color.WHITE)
}
