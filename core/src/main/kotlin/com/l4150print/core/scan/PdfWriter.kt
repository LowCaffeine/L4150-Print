/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.scan

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Writes a PDF of pictures, straight to [out], so the size of the file does not matter
 * for memory. Pictures keep their JPEG data, which avoids a second loss of quality.
 *
 * Words given with a page lie invisibly over the picture, so that they can be searched and copied. They are
 * measured on the picture as it is stored, before the page is turned. Without words nothing is added.
 */
class PdfWriter(out: OutputStream) : AutoCloseable {
    private val out = Counting(out)
    private val offsets = mutableListOf<Long>() // of object 1, 2, 3 ...
    private val pages = mutableListOf<Int>()
    private val font = InvisibleFont()
    private var fontNumber: Int? = null // the object with the font, written at the end

    init {
        // The second line marks the file as binary for programs that look at it.
        this.out.write("%PDF-1.4\n%".toByteArray() + byteArrayOf(-30, -29, -49, -45) + "\n".toByteArray())
        repeat(2) { offsets += 0L } // catalogue and page list, written at the end
    }

    /** Adds a page the size of the picture at [dpi]. [quarterTurns] turns it clockwise. */
    fun addJpeg(jpeg: InputStream, info: JpegInfo, dpi: Int, quarterTurns: Int = 0, words: List<Word> = emptyList()) {
        addPage(info.width, info.height, dpi, quarterTurns, words, jpegFormat(info)) { jpeg.copyTo(it) }
    }

    private fun jpegFormat(info: JpegInfo): String {
        val space = when (info.channels) {
            1 -> "/DeviceGray"
            3 -> "/DeviceRGB"
            else -> throw IllegalArgumentException("${info.channels} colour channels")
        }
        return "/ColorSpace $space /BitsPerComponent 8 /Filter /DCTDecode"
    }

    private fun image(width: Int, height: Int, format: String, data: (OutputStream) -> Unit): Int {
        val image = begin()
        val length = image + 1
        text("<< /Type /XObject /Subtype /Image /Width $width /Height $height $format /Length $length 0 R >>\nstream\n")
        val start = out.count
        data(out)
        val size = out.count - start
        text("\nendstream\nendobj\n")
        begin(length)
        text("$size\nendobj\n")
        return image
    }

    /** Adds a black and white page. [row] fills one packed row at a time, with a 1 for white. */
    fun addMono(
        width: Int, height: Int, dpi: Int, quarterTurns: Int = 0, words: List<Word> = emptyList(), row: (Int, ByteArray) -> Unit,
    ) = addPage(width, height, dpi, quarterTurns, words, "/ColorSpace /DeviceGray /BitsPerComponent 1 /Filter /FlateDecode") { target ->
        deflate(target) { packed ->
            val bytes = ByteArray((width + 7) / 8)
            for (y in 0 until height) {
                row(y, bytes)
                packed.write(bytes)
            }
        }
    }

    /** A JPEG at [dpi] with its upper left corner [left], [top] inches from that of the paper. */
    class Placed(val jpeg: () -> InputStream, val info: JpegInfo, val dpi: Int, val left: Double, val top: Double)

    /** Adds an A4 page with [pictures] on it, each at its real size. */
    fun addA4(pictures: List<Placed>) {
        val images = pictures.map { picture ->
            val info = picture.info
            image(info.width, info.height, jpegFormat(info)) { target -> picture.jpeg().use { it.copyTo(target) } }
        }
        val content = pictures.mapIndexed { i, p ->
            val width = p.info.width * 72.0 / p.dpi
            val height = p.info.height * 72.0 / p.dpi
            "q %.3f 0 0 %.3f %.3f %.3f cm /I$i Do Q".format(Locale.ROOT, width, height, p.left * 72, A4_HEIGHT - p.top * 72 - height)
        }.joinToString("\n")
        val contents = begin().also { text("<< /Length ${content.length} >>\nstream\n$content\nendstream\nendobj\n") }
        val page = begin()
        text(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $A4_WIDTH $A4_HEIGHT] /Resources << /XObject << " +
                images.indices.joinToString(" ") { "/I$it ${images[it]} 0 R" } + " >> >> /Contents $contents 0 R >>\nendobj\n",
        )
        pages += page
    }

    /** Writes the end of the file. Without this it is no PDF. */
    override fun close() {
        out.use {
            fontNumber?.let(::writeFont)
            write(1, "<< /Type /Catalog /Pages 2 0 R >>")
            write(2, "<< /Type /Pages /Count ${pages.size} /Kids [${pages.joinToString(" ") { "$it 0 R" }}] >>")
            val table = out.count
            val entries = offsets.joinToString("") { "%010d 00000 n \n".format(Locale.ROOT, it) }
            text(
                "xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n$entries" +
                    "trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R >>\nstartxref\n$table\n%%EOF\n",
            )
        }
    }

    private fun addPage(width: Int, height: Int, dpi: Int, quarterTurns: Int, words: List<Word>, format: String, data: (OutputStream) -> Unit) {
        val image = image(width, height, format, data)
        val content = "q ${points(width, dpi)} 0 0 ${points(height, dpi)} 0 0 cm /I Do Q"
        val layer = font.layer(words, height, dpi)
        val fonts = if (layer.isEmpty()) "" else " /Font << /F ${fontNumber ?: reserve().also { fontNumber = it }} 0 R >>"
        val contents = if (layer.isEmpty()) {
            begin().also { text("<< /Length ${content.length} >>\nstream\n$content\nendstream\nendobj\n") }
        } else {
            packed("$content\n$layer".toByteArray(Charsets.US_ASCII))
        }
        val page = begin()
        text(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${points(width, dpi)} ${points(height, dpi)}] " +
                "/Rotate ${quarterTurns.mod(4) * 90} /Resources << /XObject << /I $image 0 R >>$fonts >> /Contents $contents 0 R >>\nendobj\n",
        )
        pages += page
    }

    private fun writeFont(number: Int) {
        val shapes = font.trueType()
        val file = packed(shapes, "/Length1 ${shapes.size} ")
        val meaning = packed(font.toUnicode())
        val map = packed(font.shapes())
        val above = InvisibleFont.UNITS - InvisibleFont.DESCENT
        val description = reserve()
        write(
            description,
            "<< /Type /FontDescriptor /FontName /$FONT /Flags 4 /FontBBox [0 -${InvisibleFont.DESCENT} ${InvisibleFont.WIDTH} $above] " +
                "/ItalicAngle 0 /Ascent $above /Descent -${InvisibleFont.DESCENT} /CapHeight $above /StemV 80 /FontFile2 $file 0 R >>",
        )
        val characters = reserve()
        write(
            characters,
            "<< /Type /Font /Subtype /CIDFontType2 /BaseFont /$FONT /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> " +
                "/FontDescriptor $description 0 R /DW ${InvisibleFont.WIDTH} /CIDToGIDMap $map 0 R >>",
        )
        write(
            number,
            "<< /Type /Font /Subtype /Type0 /BaseFont /$FONT /Encoding /Identity-H /DescendantFonts [$characters 0 R] /ToUnicode $meaning 0 R >>",
        )
    }

    /** Writes a compressed stream and returns its number. */
    private fun packed(data: ByteArray, entries: String = ""): Int {
        val bytes = ByteArrayOutputStream().also { target -> deflate(target) { it.write(data) } }.toByteArray()
        val number = begin()
        text("<< $entries/Length ${bytes.size} /Filter /FlateDecode >>\nstream\n")
        out.write(bytes)
        text("\nendstream\nendobj\n")
        return number
    }

    private fun deflate(target: OutputStream, write: (OutputStream) -> Unit) {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            DeflaterOutputStream(target, deflater).also(write).finish()
        } finally {
            deflater.end()
        }
    }

    /** The number of an object that is written later. */
    private fun reserve(): Int {
        offsets += 0L
        return offsets.size
    }

    private fun begin(number: Int = offsets.size + 1): Int {
        while (offsets.size < number) offsets += 0L
        offsets[number - 1] = out.count
        text("$number 0 obj\n")
        return number
    }

    private fun write(number: Int, body: String) {
        begin(number)
        text("$body\nendobj\n")
    }

    private fun text(text: String) = out.write(text.toByteArray(Charsets.US_ASCII))

    private fun points(pixels: Int, dpi: Int) = "%.2f".format(Locale.ROOT, pixels * 72.0 / dpi)

    private class Counting(private val target: OutputStream) : OutputStream() {
        var count = 0L
            private set

        override fun write(b: Int) {
            target.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            target.write(b, off, len)
            count += len
        }

        override fun flush() = target.flush()
        override fun close() = target.close()
    }

    private companion object {
        /** Six capitals mark a font that has only the characters used in the file. */
        const val FONT = "AAAAAA+Invisible"

        /** 210 x 297 mm in points. */
        const val A4_WIDTH = "595.28"
        const val A4_HEIGHT = 841.89
    }
}
