/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.scan.JpegInfo
import com.l4150print.core.scan.PdfWriter
import com.l4150print.core.scan.Word
import org.apache.pdfbox.Loader
import org.apache.pdfbox.cos.COSName
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.font.PDCIDFontType2
import org.apache.pdfbox.pdmodel.font.PDType0Font
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.text.PDFTextStripper
import org.apache.pdfbox.text.TextPosition
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** The invisible text in scanned PDFs, read back with PDFBox, which shares no code with the app. */
class SearchableTextTest {
    /** Where a program finds a word on the page as it is shown, in points from the upper left corner. */
    private data class Found(val text: String, val left: Float, val right: Float, val base: Float)

    private val width = 400
    private val height = 600
    private val dpi = 200
    private val points = 72f / dpi

    /** Two lines on an upright page of 400 x 600 pixels at 200 dpi. */
    private val upright = listOf(
        Word("Searchable", 40f, 100f, 180f, 100f, 30f),
        Word("text", 190f, 100f, 250f, 101f, 30f, endsLine = true), // a pixel off, as measured corners are
        Word("below", 40f, 160f, 110f, 160f, 30f, endsLine = true),
    )

    private fun jpeg(width: Int, height: Int): ByteArray = ByteArrayOutputStream().also {
        ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY), "jpg", it)
    }.toByteArray()

    private fun pdf(write: PdfWriter.() -> Unit): ByteArray = ByteArrayOutputStream().also { PdfWriter(it).use(write) }.toByteArray()

    private fun PdfWriter.page(words: List<Word>, quarters: Int = 0, width: Int = this@SearchableTextTest.width, height: Int = this@SearchableTextTest.height) {
        val jpeg = jpeg(width, height)
        addJpeg(ByteArrayInputStream(jpeg), JpegInfo.read(ByteArrayInputStream(jpeg)), dpi, quarters, words)
    }

    private fun text(pdf: ByteArray, page: Int? = null): String = Loader.loadPDF(pdf).use { text(it, page) }

    private fun text(pdf: PDDocument, page: Int?) = PDFTextStripper().apply {
        page?.let { startPage = it; endPage = it }
    }.getText(pdf).replace("\r\n", "\n").trim()

    private fun find(pdf: ByteArray): List<Found> {
        val found = mutableListOf<Found>()
        Loader.loadPDF(pdf).use {
            object : PDFTextStripper() {
                override fun writeString(text: String, places: List<TextPosition>) {
                    // A line at a time. The spaces in it are characters of their own.
                    var rest = places
                    while (rest.isNotEmpty()) {
                        val word = rest.takeWhile { it.unicode.isNotBlank() }
                        if (word.isNotEmpty()) {
                            found += Found(word.joinToString("") { it.unicode }, word.first().x, word.last().run { x + width }, word.first().y)
                        }
                        rest = rest.drop(word.size + 1)
                    }
                }
            }.getText(it)
        }
        return found
    }

    @Test fun wordsAreFoundWhereTheyAreOnThePage() {
        for (quarters in 0..3) {
            // The scan lies on its side or upside down, and the page is turned until it is upright.
            val (w, h) = if (quarters % 2 == 0) width to height else height to width
            val stored = upright.map { it.original(quarters, w, h, 1f) }
            val pdf = pdf { page(stored, quarters, w, h) }
            assertEquals("turned $quarters", "Searchable text\nbelow", text(pdf))
            val found = find(pdf)
            assertEquals(listOf("Searchable", "text", "below"), found.map { it.text })
            for ((word, place) in upright zip found) {
                assertEquals("left of $word turned $quarters", word.x0 * points, place.left, 0.3f)
                assertEquals("right of $word turned $quarters", word.x1 * points, place.right, 0.3f)
                val low = word.y0 * points
                assertTrue("$word turned $quarters stands at ${place.base}", place.base in low - word.height * points * 0.3f..low)
            }
        }
    }

    @Test fun arabicIsReadFromRightToLeft() {
        // From left to right as they stand on the paper: "in the book 25 page".
        val seen = listOf("ةحفص", "25", "باتكلا", "يف")
        val pdf = pdf { page(seen.mapIndexed { i, word -> Word(word, 40f + i * 80, 100f, 100f + i * 80, 100f, 30f, i == seen.lastIndex) }) }
        assertEquals("في الكتاب 25 صفحة", text(pdf))
        val written = Loader.loadPDF(pdf).use { it.getPage(0).contents.readBytes().toString(Charsets.ISO_8859_1) }
        assertEquals("the three Arabic words are marked, not the number", 3, Regex("/ReversedChars BMC\n[^\n]+ Tj\nEMC\n").findAll(written).count())
    }

    @Test fun wordsOfASmallerTurnedPictureComeBackToTheirPlace() {
        // A word in the upper left of a stored picture of 1000 x 600, read at half the size.
        val word = Word("a", 100f, 80f, 200f, 80f, 40f)
        val places = listOf(
            Word("a", 50f, 40f, 100f, 40f, 20f),
            Word("a", 300 - 40f, 50f, 300 - 40f, 100f, 20f),
            Word("a", 500 - 50f, 300 - 40f, 500 - 100f, 300 - 40f, 20f),
            Word("a", 40f, 500 - 50f, 40f, 500 - 100f, 20f),
        )
        for (quarters in 0..3) assertEquals(word, places[quarters].original(quarters, 500, 300, 2f))
        assertEquals(places[1], places[1].original(4, 500, 300, 1f))
    }

    @Test fun croppedAndReorderedPagesKeepTheirOwnText() {
        fun word(text: String) = listOf(Word(text, 20f, 60f, 120f, 60f, 30f, endsLine = true))
        val pdf = pdf {
            page(word("third"), width = 200, height = 100) // cropped to a small part
            addMono(200, 100, dpi, 0, word("mono")) { _, row -> row.fill(-1) }
            page(emptyList())
            page(word("first"), quarters = 2)
        }
        assertEquals(listOf("third", "mono", "", "first"), (1..4).map { text(pdf, it) })
        val (third, mono) = find(pdf)
        assertEquals(20 * points, third.left, 0.3f)
        assertEquals(120 * points, mono.right, 0.3f)
        Loader.loadPDF(pdf).use { assertEquals(200 * points, it.getPage(0).mediaBox.width, 0.01f) }
    }

    @Test fun anyCharacterCanBeSaved() {
        val texts = listOf("∑x²≤√π", "αβγδΩ", "ﬁnd", "Ünïcödé", "\"(\\)<>\"", "😀", "e\u0301", "∫₀^∞", "中文")
        val words = texts.mapIndexed { i, it -> Word(it, 20f, 40f + 40 * i, 220f, 40f + 40 * i, 28f, endsLine = true) }
        val lines = text(pdf { page(words) }).lines()
        // PDFBox takes ligatures apart and puts accents on their letters.
        assertEquals(texts.map { it.replace("ﬁ", "fi").replace("e\u0301", "é") }, lines.map { it.replace("ﬁ", "fi").replace("e\u0301", "é") })
    }

    @Test fun manyCharactersFitIntoTheFont() {
        val characters = (0x21..0x24FF).filter { Character.isLetterOrDigit(it) && Character.getDirectionality(it) == Character.DIRECTIONALITY_LEFT_TO_RIGHT }
        val words = characters.chunked(50).mapIndexed { i, part ->
            Word(part.joinToString("") { Character.toString(it) }, 10f, 20f + 8 * i, 390f, 20f + 8 * i, 7f, endsLine = true)
        }
        val height = 40 + 8 * words.size
        val text = text(pdf { page(words, height = height) })
        assertTrue(characters.size > 1000)
        for (character in listOf('A', 'z', 'Ж', 'ω')) assertTrue("$character", character in text)
    }

    @Test fun uselessWordsAreLeftOut() {
        val words = listOf(
            Word("", 10f, 40f, 60f, 40f, 20f), Word(" \u0000\n", 10f, 40f, 60f, 40f, 20f), Word("\uD83D", 10f, 40f, 60f, 40f, 20f),
            Word("flat", 10f, 40f, 60f, 40f, 0f), Word("narrow", 10f, 40f, 10f, 40f, 20f),
        )
        assertArrayEquals(pdf { page(emptyList()) }, pdf { page(words) })
        assertEquals("a", text(pdf { page(words + Word("a\u0007", 10f, 40f, 60f, 40f, 20f)) }))
    }

    @Test fun withoutWordsTheFileIsAsBefore() {
        val pdf = String(pdf { page(emptyList(), quarters = 1) }, Charsets.ISO_8859_1)
        assertTrue("q 144.00 0 0 216.00 0 0 cm /I Do Q" in pdf)
        assertFalse("/Font" in pdf)
        assertTrue("/Resources << /XObject << /I 3 0 R >> >> /Contents 5 0 R" in pdf)
        assertTrue("0 7\n" in pdf.substringAfter("xref\n")) // no more objects than the six of a page and the file
    }

    @Test fun theTextCannotBeSeen() {
        fun picture(words: List<Word>) = Loader.loadPDF(pdf { page(words) }).use { PDFRenderer(it).renderImageWithDPI(0, 100f) }
        val plain = picture(emptyList())
        val searchable = picture(upright)
        assertArrayEquals(
            plain.getRGB(0, 0, plain.width, plain.height, null, 0, plain.width),
            searchable.getRGB(0, 0, plain.width, plain.height, null, 0, plain.width),
        )
    }

    @Test fun theFontIsCompleteAndSharedByAllPages() = Loader.loadPDF(pdf { repeat(3) { page(upright) } }).use { pdf ->
        val fonts = pdf.pages.map { it.resources.getFont(COSName.getPDFName("F")) as PDType0Font }
        assertEquals(1, fonts.map { it.cosObject }.toSet().size)
        val font = fonts[0].descendantFont as PDCIDFontType2
        assertTrue(font.isEmbedded)
        assertFalse(font.isDamaged)
        val letters = upright.flatMap { it.text.toList() }.toSet().size + 1 // and the space
        for (number in 1..letters) {
            assertEquals(1, font.codeToGID(number))
            assertEquals(500f, font.getWidth(number), 0f)
        }
        val shape = font.trueTypeFont.glyph.getGlyph(1).boundingBox
        assertEquals(listOf(0f, -200f, 500f, 800f), listOf(shape.lowerLeftX, shape.lowerLeftY, shape.upperRightX, shape.upperRightY))
        assertEquals(800, font.trueTypeFont.horizontalHeader.ascender.toInt())
        assertEquals(500, font.trueTypeFont.getAdvanceWidth(1))
    }
}
