/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.document

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import com.l4150print.core.escpr.PageLayout
import com.l4150print.core.pages.PageFit
import com.l4150print.core.pages.SheetGrid
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfPage
import io.legere.pdfiumandroid.PdfiumCore
import io.legere.pdfiumandroid.api.PdfPasswordException
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

class PasswordProtectedException : IOException("The PDF has a password")
class DamagedFileException(cause: Exception? = null) : IOException("The file cannot be read", cause)
class UnsupportedFileException : IOException("Neither a PDF nor a photo")

/** An opened PDF or photo. Safe to use from several threads, one call at a time. */
abstract class PrintDocument : AutoCloseable {
    abstract val pageCount: Int
    abstract val isPhoto: Boolean

    /** Width and height of a page (from 0), in any unit. */
    protected abstract fun size(index: Int): Pair<Int, Int>

    /** Draws a page onto [target]. [matrix] scales and moves the units of [size] to pixels; it never rotates. */
    protected abstract fun draw(index: Int, target: Bitmap, matrix: Matrix)

    /**
     * Draws the rows from [top] of the printable area, as they go to the printer, onto [target]. With
     * [actualSize] a PDF page keeps its real size instead of being fitted into the printable area.
     */
    @Synchronized
    fun drawBand(index: Int, top: Int, target: Bitmap, layout: PageLayout, actualSize: Boolean = false) {
        val (width, height) = size(index)
        val fit = if (actualSize) PageFit.actual(width, height, layout) else PageFit.of(width, height, layout.printWidth, layout.printHeight)
        drawFitted(index, fit, top, target)
    }

    private fun drawFitted(index: Int, fit: PageFit, top: Int, target: Bitmap) {
        if (!fit.turned) {
            target.eraseColor(Color.WHITE)
            draw(index, target, fit.matrix(fit.offsetX, fit.offsetY - top))
            return
        }
        // PDFium cannot draw rotated, so draw the matching upright strip and turn its pixels.
        val strip = strip?.takeIf { it.width == target.height && it.height == target.width }
            ?: Bitmap.createBitmap(target.height, target.width, Bitmap.Config.ARGB_8888).also { strip = it }
        strip.eraseColor(Color.WHITE)
        draw(index, strip, fit.matrix(fit.offsetY - top, fit.offsetX))
        val quarterTurn = Matrix().apply {
            postRotate(90f)
            postTranslate(target.width.toFloat(), 0f)
        }
        Canvas(target).drawBitmap(strip, quarterTurn, null)
    }

    private var strip: Bitmap? = null

    /** Like [drawBand], for the [pages] (from 0) that share one side as [grid] says. */
    @Synchronized
    fun drawGroupBand(pages: List<Int>, grid: SheetGrid, top: Int, target: Bitmap, layout: PageLayout) {
        target.eraseColor(Color.WHITE)
        pages.forEachIndexed { cell, index ->
            val (width, height) = size(index)
            val fit = grid.onPaper(cell, width, height, layout.printWidth, layout.printHeight)
            val w = (if (fit.turned) height else width) * fit.scale
            val h = (if (fit.turned) width else height) * fit.scale
            // A turned fit counts its offset from the right edge.
            val left = if (fit.turned) layout.printWidth - fit.offsetX - w else fit.offsetX
            val area = Rect(floor(left).toInt(), floor(fit.offsetY - top).toInt(), ceil(left + w).toInt(), ceil(fit.offsetY - top + h).toInt())
            if (area.intersect(0, 0, target.width, target.height)) {
                copy(part(target.width, target.height).also { drawFitted(index, fit, top, it) }, area, target)
            }
        }
    }

    private var part: Bitmap? = null

    /**
     * PDFium fills the whole bitmap that it draws on, so each page of a group is drawn on a bitmap of its own
     * first, and only its own [area] is copied over.
     */
    private fun part(width: Int, height: Int) = part?.takeIf { it.width == width && it.height == height }
        ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { part = it }

    private fun copy(from: Bitmap, area: Rect, to: Bitmap) = Canvas(to).drawBitmap(from, area, area, null)

    /** Whether a page (from 0) is wider than tall. False for a page that cannot be read. */
    @Synchronized
    fun isWide(index: Int): Boolean = try {
        size(index).let { it.first > it.second }
    } catch (_: RuntimeException) {
        false
    }

    /** Like [drawSheet], for the [pages] (from 0) that share one side as [grid] says. */
    @Synchronized
    fun drawGroupSheet(pages: List<Int>, grid: SheetGrid, longSide: Int, layout: PageLayout = PageLayout.A4): Bitmap {
        val scale = longSide.toFloat() / layout.paperHeight
        val shortSide = (layout.paperWidth * scale).roundToInt()
        val sheet = Bitmap.createBitmap(
            if (grid.landscape) longSide else shortSide,
            if (grid.landscape) shortSide else longSide,
            Bitmap.Config.ARGB_8888,
        )
        sheet.eraseColor(Color.WHITE)
        pages.forEachIndexed { cell, index ->
            val (width, height) = size(index)
            val fit = grid.onSheet(cell, width, height, layout.printWidth, layout.printHeight)
            val matrix = fit.matrix(fit.offsetX, fit.offsetY)
            matrix.postTranslate(layout.leftMargin.toFloat(), layout.topMargin.toFloat())
            matrix.postScale(scale, scale)
            val bounds = RectF(0f, 0f, width.toFloat(), height.toFloat()).also(matrix::mapRect)
            val area = Rect().also(bounds::roundOut)
            if (area.intersect(0, 0, sheet.width, sheet.height)) {
                copy(part(sheet.width, sheet.height).also { it.eraseColor(Color.WHITE); draw(index, it, matrix) }, area, sheet)
            }
        }
        return sheet
    }

    /**
     * A picture of the sheet with its margins, as it will print but the right way up: a page that is
     * turned for printing is shown as a landscape sheet.
     */
    @Synchronized
    fun drawSheet(index: Int, longSide: Int, layout: PageLayout = PageLayout.A4): Bitmap {
        val (width, height) = size(index)
        val landscape = width > height
        val scale = longSide.toFloat() / layout.paperHeight
        val shortSide = (layout.paperWidth * scale).roundToInt()
        val sheet = Bitmap.createBitmap(
            if (landscape) longSide else shortSide,
            if (landscape) shortSide else longSide,
            Bitmap.Config.ARGB_8888,
        )
        sheet.eraseColor(Color.WHITE)
        val fit = if (landscape) {
            PageFit.of(width, height, layout.printHeight, layout.printWidth)
        } else {
            PageFit.of(width, height, layout.printWidth, layout.printHeight)
        }
        val matrix = fit.matrix(fit.offsetX, fit.offsetY)
        matrix.postTranslate(layout.leftMargin.toFloat(), layout.topMargin.toFloat())
        matrix.postScale(scale, scale)
        draw(index, sheet, matrix)
        return sheet
    }

    private fun PageFit.matrix(x: Float, y: Float) = Matrix().apply {
        postScale(scale, scale)
        postTranslate(x, y)
    }

    companion object {
        /** Longest side of a photo in pixels: enough for a full A4 page, or for the screen. */
        const val PRINT_SIZE = 4125
        const val SCREEN_SIZE = 1600

        fun open(file: File, photoSize: Int): PrintDocument =
            if (file.isPdf()) PdfPages(file) else PhotoDocument(file, photoSize)

        private fun File.isPdf(): Boolean {
            val start = inputStream().use { input ->
                val buffer = ByteArray(1024)
                var n = 0
                while (n < buffer.size) {
                    val read = input.read(buffer, n, buffer.size - n)
                    if (read < 0) break
                    n += read
                }
                String(buffer, 0, n, Charsets.ISO_8859_1)
            }
            return "%PDF-" in start
        }
    }
}

/**
 * Uses the PDFium engine that ships with the app. Android's own PdfRenderer leaves out handwriting and
 * other notes. PDFium as packaged here leaves out form fields instead, so those come from [FormLayer].
 */
private class PdfPages(file: File) : PrintDocument() {
    private val pdf: PdfDocument
    private var page: PdfPage? = null
    private var pageIndex = -1

    init {
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        pdf = try {
            PdfiumCore().newDocument(descriptor) // closes the descriptor itself when it is closed
        } catch (e: Exception) {
            descriptor.close()
            throw if (e is PdfPasswordException) PasswordProtectedException() else DamagedFileException(e)
        }
        if (pdf.getPageCount() <= 0) {
            pdf.close()
            throw DamagedFileException()
        }
    }

    override val pageCount = pdf.getPageCount()
    override val isPhoto = false

    override fun size(index: Int): Pair<Int, Int> {
        val page = open(index)
        val size = page.getPageWidthPoint() to page.getPageHeightPoint()
        check(size.first > 0 && size.second > 0) { "Page $index cannot be read" }
        return size
    }

    private val forms = if (Build.VERSION.SDK_INT >= 35) FormLayer.open(file) else null

    override fun draw(index: Int, target: Bitmap, matrix: Matrix) {
        open(index).renderPageBitmap(
            target,
            matrix,
            RectF(0f, 0f, target.width.toFloat(), target.height.toFloat()),
            renderAnnot = true,
            canvasColor = Color.WHITE,
            pageBackgroundColor = Color.WHITE,
        )
        if (Build.VERSION.SDK_INT >= 35) forms?.drawOnto(index, target, matrix)
    }

    private fun open(index: Int): PdfPage {
        page?.let { if (pageIndex == index) return it }
        page?.close()
        page = null
        return (pdf.openPage(index) ?: error("Page $index cannot be opened")).also { page = it; pageIndex = index }
    }

    @Synchronized
    override fun close() {
        page?.close()
        page = null
        pdf.close()
        if (Build.VERSION.SDK_INT >= 35) forms?.close()
    }
}

/**
 * Adds filled-in form fields using Android's own renderer, which draws them from Android 15 on. It
 * draws the whole page again, so the two pictures are merged by keeping the darker of each pixel.
 */
@RequiresApi(35)
private class FormLayer(private val renderer: PdfRenderer) : AutoCloseable {
    private var layer: Bitmap? = null

    fun drawOnto(index: Int, target: Bitmap, matrix: Matrix) {
        val picture = layer?.takeIf { it.width == target.width && it.height == target.height }
            ?: Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888).also { layer = it }
        picture.eraseColor(Color.WHITE)
        renderer.openPage(index).use { it.render(picture, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT) }
        Canvas(target).drawBitmap(picture, 0f, 0f, DARKER)
    }

    override fun close() = renderer.close()

    companion object {
        private val DARKER = Paint().apply { blendMode = BlendMode.DARKEN }

        /** Null for the many files without form fields. */
        fun open(file: File): FormLayer? {
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (_: Exception) {
                descriptor.close()
                return null
            }
            if (renderer.pdfFormType != PdfRenderer.PDF_FORM_TYPE_NONE) return FormLayer(renderer)
            renderer.close()
            return null
        }
    }
}

private class PhotoDocument(file: File, maxSide: Int) : PrintDocument() {
    private val photo = decode(file, maxSide)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override val pageCount = 1
    override val isPhoto = true
    override fun size(index: Int) = photo.width to photo.height
    override fun draw(index: Int, target: Bitmap, matrix: Matrix) = Canvas(target).drawBitmap(photo, matrix, paint)

    @Synchronized
    override fun close() = photo.recycle()

    private fun decode(file: File, maxSide: Int): Bitmap = try {
        if (Build.VERSION.SDK_INT >= 28) decodeModern(file, maxSide) else decodeOld(file, maxSide)
    } catch (e: IOException) {
        throw UnsupportedFileException().apply { initCause(e) }
    }

    /** Applies the photo's rotation itself. */
    @RequiresApi(28)
    private fun decodeModern(file: File, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val longest = max(info.size.width, info.size.height)
            if (longest > maxSide) {
                val scale = maxSide.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1),
                )
            }
        }

    private fun decodeOld(file: File, maxSide: Int): Bitmap {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        val longest = max(options.outWidth, options.outHeight)
        if (longest <= 0) throw IOException("Not a picture")
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (longest / (options.inSampleSize * 2) >= maxSide) options.inSampleSize *= 2
        val raw = BitmapFactory.decodeFile(file.path, options) ?: throw IOException("Not a picture")
        val turn = exifMatrix(file)
        if (turn.isIdentity) return raw
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, turn, true).also { if (it !== raw) raw.recycle() }
    }

    private fun exifMatrix(file: File) = Matrix().apply {
        val orientation = try {
            ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
        }
    }
}
