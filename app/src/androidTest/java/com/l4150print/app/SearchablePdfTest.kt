/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.l4150print.app.scan.ScanPage
import com.l4150print.app.scan.ScanPictures
import com.l4150print.core.scan.Crop
import com.l4150print.core.scan.PageColour
import com.l4150print.core.scan.Word
import com.l4150print.ocr.textReader
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID
import kotlin.math.abs

/**
 * Reads drawn pages with the real text reader, writes them into a PDF and searches that with Android's own
 * PDF functions, which exist from Android 15 on. Needs a device or an emulator, but no scanner.
 */
@SdkSuppress(minSdkVersion = 35)
class SearchablePdfTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "searchable").apply { mkdirs() }
    private val pictures = ScanPictures()
    private val reader = textReader(context)

    /** Words that differ enough to be told apart, with their place on the upright page in points. */
    private val words = listOf(
        "harbour" to (60f to 100f), "lantern" to (300f to 100f), "meadow" to (480f to 100f),
        "quarry" to (60f to 420f), "timber" to (300f to 421f), "velvet" to (480f to 420f),
        "orchard" to (60f to 780f), "pebble" to (300f to 780f), "saddle" to (480f to 780f),
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f; typeface = Typeface.SERIF; color = Color.rgb(35, 35, 38) }

    @After fun clean() {
        folder.deleteRecursively()
    }

    /** An A4 page as the scanner sees it, which has to be turned clockwise by [turns] quarters to be upright. */
    private fun scan(dpi: Int, turns: Int = 0, colour: PageColour = PageColour.GREY, draw: Canvas.() -> Unit = { words() }): ScanPage {
        val upright = Bitmap.createBitmap((595.2f * dpi / 72).toInt(), (841.8f * dpi / 72).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(upright).apply {
            drawColor(Color.rgb(243, 248, 250))
            scale(dpi / 72f, dpi / 72f)
            draw()
        }
        val stored = Bitmap.createBitmap(upright, 0, 0, upright.width, upright.height, Matrix().apply { postRotate(-90f * turns) }, true)
        val file = File(folder, "${UUID.randomUUID()}.jpg")
        file.outputStream().use { stored.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return ScanPage(file.name, file, stored.width, stored.height, dpi, colour, turns)
    }

    private fun Canvas.words() = words.forEach { (word, place) -> drawText(word, place.first, place.second, paint) }

    private fun read(page: ScanPage): List<Word> = runBlocking {
        val (picture, scale) = pictures.forReading(page)
        reader.read(picture, page.turns).map { it.original(0, picture.width, picture.height, scale) }
    }

    private fun <T> pdf(pages: List<ScanPage>, block: (PdfRenderer) -> T): T {
        val file = File(folder, "test.pdf")
        file.outputStream().use { pictures.writePdf(pages, it, pages.associateWith(::read)) }
        return PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use(block)
    }

    private fun PdfRenderer.find(page: Int, word: String): List<RectF> = openPage(page).use { it.searchText(word).flatMap { match -> match.bounds } }

    /** [left] and [top] are what was cut off, in points. */
    private fun PdfRenderer.checkPlaces(page: Int, label: String, left: Float = 0f, top: Float = 0f, expected: List<Pair<String, Pair<Float, Float>>> = words) {
        for ((word, place) in expected) {
            val found = find(page, word)
            assertEquals("$word, $label", 1, found.size)
            val x = place.first - left
            val y = place.second - top
            val end = x + paint.measureText(word)
            val at = found[0]
            assertTrue("$word, $label: $at instead of $x to $end", abs(at.left - x) < 3 && abs(at.right - end) < 3)
            assertTrue("$word, $label: $at does not cover the line at $y", at.top < y - 5 && at.top > y - 16 && at.bottom > y - 1.5f && at.bottom < y + 7)
        }
    }

    @Test fun wordsAreFoundInPlaceAt200And300Dpi() = pdf(listOf(scan(200), scan(300))) {
        it.checkPlaces(0, "200 dpi")
        it.checkPlaces(1, "300 dpi")
    }

    @Test fun highResolutionsAreReadToo() = pdf(listOf(scan(400), scan(600))) {
        it.checkPlaces(0, "400 dpi")
        it.checkPlaces(1, "600 dpi")
    }

    @Test fun turnedPagesAreFoundInPlace() = pdf((1..3).map { scan(300, turns = it) }) { pdf ->
        for (page in 0..2) pdf.checkPlaces(page, "turned ${page + 1}")
    }

    @Test fun croppedPagesAreFoundInPlaceAndHaveNoOtherWords() {
        // The left and right columns and the last line are cut off. The crop is stored for the scan as it is, before turning.
        val upright = Crop(0.4f, 0.05f, 0.75f, 0.6f)
        val pages = (0..3).map { turns -> scan(300, turns).let { it.copy(crop = upright.turned(-turns)) } } +
            scan(600, colour = PageColour.MONO).copy(crop = upright)
        pdf(pages) { pdf ->
            for (page in pages.indices) {
                pdf.checkPlaces(page, "cropped page $page", 0.4f * 595.2f, 0.05f * 841.8f, words.filter { it.first == "lantern" || it.first == "timber" })
                for (gone in listOf("harbour", "velvet", "pebble")) assertEquals(gone, 0, pdf.find(page, gone).size)
            }
        }
    }

    @Test fun reorderedPagesKeepTheirText() {
        val pages = listOf("first", "second", "third").map { word -> scan(200) { drawText(word, 60f, 100f, paint) } }
        pdf(listOf(pages[2], pages[0], pages[1])) { pdf ->
            for ((page, word) in listOf("third", "first", "second").withIndex()) {
                for (other in 0..2) assertEquals("$word on page $other", if (other == page) 1 else 0, pdf.find(other, word).size)
            }
        }
    }

    @Test fun arabicIsFoundInPlaceAlsoBetweenLatinWords() {
        val arabic = listOf("المدرسة" to (450f to 100f), "الكتاب" to (300f to 160f), "الرياضيات" to (80f to 220f))
        val turned = (0..1).map { turns ->
            scan(200, turns) {
                paint.textSize = 14f
                for ((word, place) in arabic) drawText(word, place.first, place.second, paint)
                drawText("السرعة تساوي 25 مترا حسب Newton في الكتاب", 200f, 300f, paint)
                drawText("The word كتاب means book", 60f, 360f, paint)
            }
        }
        pdf(turned) { pdf ->
            for (page in turned.indices) {
                pdf.checkPlaces(page, "Arabic", expected = listOf(arabic[0], arabic[2]))
                assertEquals("twice on page $page", 2, pdf.find(page, "الكتاب").size)
                for (word in listOf("السرعة تساوي", "25", "Newton", "كتاب means")) assertEquals("$word on page $page", 1, pdf.find(page, word).size)
            }
        }
    }

    @Test fun mathsGreekAndAnEmptyPageAreSaved() {
        val maths = scan(300) {
            paint.textSize = 18f
            listOf("α + β = γ, Σx² ≤ √π", "∫₀^∞ e^(−x²) dx = ½√π", "∇×E = −∂B/∂t", "Ελληνικά", "2H₂O ⇌ H₃O⁺ + OH⁻").forEachIndexed { i, it ->
                drawText(it, 60f, 100f + 40 * i, paint)
            }
            paint.textSize = 12f
            words()
        }
        pdf(listOf(maths, scan(200) {})) {
            assertEquals(2, it.pageCount)
            assertEquals(1, it.find(0, "orchard").size)
        }
    }
}
