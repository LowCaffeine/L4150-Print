/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.escpr

/** A page of pixels, read in bands from top to bottom so a whole page is never held in memory. */
interface PageSource {
    /** Fills [argb] with [rows] full-width rows starting at row [top], drawn on white. */
    fun readBand(top: Int, rows: Int, argb: IntArray)
}

/** One or more whole commands, the sheet they belong to (from 1), and the share of the job sent with them. */
class JobChunk(val bytes: ByteArray, val sheet: Int, val fraction: Float, val pageEnd: PageEnd? = null)

/** Whether a page that was just completed had anything on it. The printer does not count blank ones. */
enum class PageEnd { PRINTED, BLANK }

/**
 * Encodes a job lazily: rows are only drawn and encoded as the sender asks for them. If a page cannot
 * be drawn, the page and job are still closed properly before the error is thrown. The same happens as
 * soon as [cancelled] returns true; it is asked before every command. With [finishPage] a page that has
 * begun is still sent to its end, so a cancel never leaves a part-printed sheet.
 *
 * [beforeSheet] runs before each sheet and may wait, to keep pages that can still be cancelled out of
 * the printer.
 */
fun encodeJob(
    sheets: List<PageSource>,
    colour: ColourMode,
    quality: Quality,
    layout: PageLayout = PageLayout.A4,
    cancelled: () -> Boolean = { false },
    finishPage: () -> Boolean = { false },
    beforeSheet: () -> Unit = {},
): Sequence<JobChunk> = sequence {
    if (cancelled()) return@sequence
    val encoder = EscprEncoder(colour, quality, layout)
    val band = IntArray(layout.printWidth * BAND_ROWS)
    yield(JobChunk(encoder.startJob(), 1, 0f))
    sheets.forEachIndexed { index, source ->
        val sheet = index + 1
        val before = index.toFloat() / sheets.size
        beforeSheet()
        if (cancelled()) {
            yield(JobChunk(encoder.endJob(), sheet, before))
            return@sequence
        }
        var end = PageEnd.BLANK
        yield(JobChunk(encoder.startPage(sheets.size - sheet), sheet, before))
        for (top in 0 until layout.printHeight step BAND_ROWS) {
            val rows = minOf(BAND_ROWS, layout.printHeight - top)
            try {
                source.readBand(top, rows, band)
            } catch (e: Exception) {
                yield(JobChunk(encoder.endPage() + encoder.endJob(), sheet, before))
                throw PageNotDrawnException(sheet, e)
            }
            for (r in 0 until rows) {
                val y = top + r
                if (cancelled() && !finishPage()) {
                    yield(JobChunk(encoder.endPage() + encoder.endJob(), sheet, before))
                    return@sequence
                }
                encoder.row(y, band, r * layout.printWidth)?.let {
                    end = PageEnd.PRINTED
                    yield(JobChunk(it, sheet, (index + (y + 1f) / layout.printHeight) / sheets.size))
                }
            }
        }
        yield(JobChunk(encoder.endPage(), sheet, sheet.toFloat() / sheets.size, end))
    }
    yield(JobChunk(encoder.endJob(), sheets.size, 1f))
}

class PageNotDrawnException(val sheet: Int, cause: Exception) : Exception("Sheet $sheet could not be drawn", cause)

/** A PDF page is drawn once per band, so bands are large enough to need few passes (about 6 MB each). */
const val BAND_ROWS = 512
