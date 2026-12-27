/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import com.l4150print.core.scan.Crop
import com.l4150print.core.scan.JpegInfo
import com.l4150print.core.scan.PageColour
import com.l4150print.core.scan.PdfWriter
import com.l4150print.core.scan.Word
import com.l4150print.core.scan.blackLimit
import com.l4150print.core.scan.brightness
import com.l4150print.core.scan.hasColour
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlin.math.max

/** Draws scanned pages for the screen and writes them out. */
class ScanPictures {
    private data class Key(val page: ScanPage, val longSide: Int)

    private val pictures = object : LruCache<Key, Bitmap>(48 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap) = value.allocationByteCount / 1024
    }

    fun cached(page: ScanPage, longSide: Int): Bitmap? = pictures[Key(page, longSide)]

    /** The page as it will be saved, about [longSide] pixels long, or null if it cannot be read. */
    suspend fun picture(page: ScanPage, longSide: Int): Bitmap? = cached(page, longSide) ?: withContext(Dispatchers.Default) {
        try {
            val whole = decode(page.file, sample(page, longSide)) ?: return@withContext null
            val (left, top, right, bottom) = page.crop.pixels(whole.width, whole.height)
            finish(whole, Rect(left, top, right, bottom), page.colour, page.turns, limit(page))
                .also { pictures.put(Key(page, longSide), it) }
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** Whether the JPEG in [file] has colour in it. */
    fun hasColour(file: File, dpi: Int): Boolean {
        var sample = 1
        while (dpi / (sample * 2) >= COLOUR_DPI) sample *= 2
        val small = decode(file, sample) ?: throw IOException("The scan cannot be read")
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        return hasColour(pixels)
    }

    /**
     * The part of the page that is kept, for finding its text, and how many times smaller than the scan it is.
     * It has the scanner's own colours and is not turned yet.
     */
    fun forReading(page: ScanPage): Pair<Bitmap, Float> {
        var sample = 1
        while (page.dpi / (sample * 2) >= READING_DPI) sample *= 2
        val (left, top, right, bottom) = page.crop.pixels(page.width, page.height)
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val part = region(page.file) { it.decodeRegion(Rect(left, top, right, bottom), options) }
            ?: throw IOException("The scan cannot be read")
        return part to (right - left).toFloat() / part.width
    }

    /** Writes [pages] into one PDF. The [words] found on a page go invisibly over its picture. */
    fun writePdf(pages: List<ScanPage>, out: OutputStream, words: Map<ScanPage, List<Word>> = emptyMap()) = PdfWriter(out).use { pdf ->
        for (page in pages) {
            val text = words[page].orEmpty()
            val info = page.file.inputStream().buffered().use(JpegInfo::read)
            when {
                page.colour == PageColour.MONO -> addMono(pdf, page, text)
                unchanged(page, info) -> page.file.inputStream().use { pdf.addJpeg(it, info, page.dpi, page.turns, text) }
                else -> {
                    val temporary = File.createTempFile("page", null, page.file.parentFile)
                    try {
                        temporary.outputStream().use { compress(page, turns = 0, it) }
                        val new = temporary.inputStream().buffered().use(JpegInfo::read)
                        temporary.inputStream().use { pdf.addJpeg(it, new, page.dpi, page.turns, text) }
                    } finally {
                        temporary.delete()
                    }
                }
            }
        }
    }

    fun writeJpeg(page: ScanPage, out: OutputStream) {
        val info = page.file.inputStream().buffered().use(JpegInfo::read)
        if (page.turns == 0 && unchanged(page, info)) page.file.inputStream().use { it.copyTo(out) }
        else compress(page, page.turns, out)
    }

    /** Whether the scanner's JPEG can be used as it is, without losing quality once more. */
    private fun unchanged(page: ScanPage, info: JpegInfo) =
        page.crop.isWhole && (page.colour == PageColour.COLOUR || page.colour == PageColour.GREY && info.channels == 1)

    private fun compress(page: ScanPage, turns: Int, out: OutputStream) {
        val (left, top, right, bottom) = page.crop.pixels(page.width, page.height)
        val part = region(page.file) { it.decodeRegion(Rect(left, top, right, bottom), null) }
        val picture = finish(part, Rect(0, 0, part.width, part.height), page.colour, turns, limit(page))
        try {
            if (!picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) throw IOException("The page could not be written")
        } finally {
            picture.recycle()
        }
    }

    /** Black and white pages are packed in strips, which needs little memory at any resolution. */
    private fun addMono(pdf: PdfWriter, page: ScanPage, words: List<Word>) {
        val limit = limit(page)
        val (left, top, right, bottom) = page.crop.pixels(page.width, page.height)
        val width = right - left
        region(page.file) { decoder ->
            var strip = IntArray(0)
            pdf.addMono(width, bottom - top, page.dpi, page.turns, words) { y, row ->
                if (y % STRIP == 0) {
                    val part = decoder.decodeRegion(Rect(left, top + y, right, minOf(top + y + STRIP, bottom)), null)
                    if (strip.size < width * part.height) strip = IntArray(width * part.height)
                    part.getPixels(strip, 0, width, 0, 0, width, part.height)
                    part.recycle()
                }
                row.fill(0)
                val start = y % STRIP * width
                for (x in 0 until width) {
                    if (brightness(strip[start + x]) >= limit) row[x / 8] = (row[x / 8].toInt() or (0x80 shr x % 8)).toByte()
                }
            }
        }
    }

    /** The brightness that separates black from white, measured on a smaller picture of the whole page. */
    private fun limit(page: ScanPage): Int {
        if (page.colour != PageColour.MONO) return 0
        val small = decode(page.file, sample(page, 1600)) ?: throw IOException("The scan cannot be read")
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        val histogram = IntArray(256)
        pixels.forEach { histogram[brightness(it)]++ }
        return blackLimit(histogram)
    }

    /** Cuts [part] out of [source], applies the colour and turns it. Releases [source] if the result is another picture. */
    private fun finish(source: Bitmap, part: Rect, colour: PageColour, turns: Int, limit: Int): Bitmap {
        val whole = part.width() == source.width && part.height() == source.height
        if (colour == PageColour.COLOUR && turns == 0 && whole) return source
        val upright = turns % 2 == 0
        val result = Bitmap.createBitmap(
            if (upright) part.width() else part.height(), if (upright) part.height() else part.width(), Bitmap.Config.ARGB_8888,
        )
        val matrix = Matrix().apply {
            postTranslate(-part.left.toFloat(), -part.top.toFloat())
            postRotate(90f * turns)
            when (turns) {
                1 -> postTranslate(part.height().toFloat(), 0f)
                2 -> postTranslate(part.width().toFloat(), part.height().toFloat())
                3 -> postTranslate(0f, part.width().toFloat())
            }
        }
        val paint = Paint().apply {
            colorFilter = when (colour) {
                PageColour.COLOUR -> null
                PageColour.GREY -> GREY
                PageColour.MONO -> blackAndWhite(limit)
            }
        }
        Canvas(result).apply {
            drawColor(Color.WHITE)
            drawBitmap(source, matrix, paint)
        }
        source.recycle()
        return result
    }

    /** So steep that every brightness ends up as black or white. */
    private fun blackAndWhite(limit: Int): ColorMatrixColorFilter {
        val shift = -(limit - 0.5f) * 255
        val row = floatArrayOf(0.299f * 255, 0.587f * 255, 0.114f * 255, 0f, shift)
        return ColorMatrixColorFilter(ColorMatrix(row + row + row + floatArrayOf(0f, 0f, 0f, 1f, 0f)))
    }

    private fun sample(page: ScanPage, longSide: Int): Int {
        // A small part of the page still has to fill the screen.
        val shown = page.crop.run { max((right - left) * page.width, (bottom - top) * page.height) }
        var sample = 1
        while (shown / (sample * 2) >= longSide) sample *= 2
        return sample
    }

    private fun decode(file: File, sample: Int): Bitmap? =
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })

    private fun <T> region(file: File, block: (BitmapRegionDecoder) -> T): T {
        @Suppress("DEPRECATION") // the new form only exists from Android 12 on
        val decoder = if (Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(file.path) else BitmapRegionDecoder.newInstance(file.path, false)
        try {
            return block(decoder)
        } finally {
            decoder.recycle()
        }
    }

    private companion object {
        val GREY = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        const val COLOUR_DPI = 75

        /** Enough for small print. More takes memory and time, but finds no more text. */
        const val READING_DPI = 300
        const val QUALITY = 92
        const val STRIP = 512
    }
}
