/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.scan

import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Writes a PDF with one picture per page, straight to [out], so the size of the file does not matter
 * for memory. Pictures keep their JPEG data, which avoids a second loss of quality.
 */
class PdfWriter(out: OutputStream) : AutoCloseable {
    private val out = Counting(out)
    private val offsets = mutableListOf<Long>() // of object 1, 2, 3 ...
    private val pages = mutableListOf<Int>()

    init {
        // The second line marks the file as binary for programs that look at it.
        this.out.write("%PDF-1.4\n%".toByteArray() + byteArrayOf(-30, -29, -49, -45) + "\n".toByteArray())
        repeat(2) { offsets += 0L } // catalogue and page list, written at the end
    }

    /** Adds a page the size of the picture at [dpi]. [quarterTurns] turns it clockwise. */
    fun addJpeg(jpeg: InputStream, info: JpegInfo, dpi: Int, quarterTurns: Int = 0) {
        val space = when (info.channels) {
            1 -> "/DeviceGray"
            3 -> "/DeviceRGB"
            else -> throw IllegalArgumentException("${info.channels} colour channels")
        }
        addPage(info.width, info.height, dpi, quarterTurns, "/ColorSpace $space /BitsPerComponent 8 /Filter /DCTDecode") {
            jpeg.copyTo(it)
        }
    }

    /** Adds a black and white page. [row] fills one packed row at a time, with a 1 for white. */
    fun addMono(width: Int, height: Int, dpi: Int, quarterTurns: Int = 0, row: (Int, ByteArray) -> Unit) =
        addPage(width, height, dpi, quarterTurns, "/ColorSpace /DeviceGray /BitsPerComponent 1 /Filter /FlateDecode") { target ->
            val deflater = Deflater(Deflater.BEST_COMPRESSION)
            try {
                val packed = DeflaterOutputStream(target, deflater)
                val bytes = ByteArray((width + 7) / 8)
                for (y in 0 until height) {
                    row(y, bytes)
                    packed.write(bytes)
                }
                packed.finish()
            } finally {
                deflater.end()
            }
        }

    /** Writes the end of the file. Without this it is no PDF. */
    override fun close() {
        out.use {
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

    private fun addPage(width: Int, height: Int, dpi: Int, quarterTurns: Int, format: String, data: (OutputStream) -> Unit) {
        val image = begin()
        val length = image + 1
        text("<< /Type /XObject /Subtype /Image /Width $width /Height $height $format /Length $length 0 R >>\nstream\n")
        val start = out.count
        data(out)
        val size = out.count - start
        text("\nendstream\nendobj\n")
        begin(length)
        text("$size\nendobj\n")

        val content = "q ${points(width, dpi)} 0 0 ${points(height, dpi)} 0 0 cm /I Do Q"
        val contents = begin()
        text("<< /Length ${content.length} >>\nstream\n$content\nendstream\nendobj\n")
        val page = begin()
        text(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${points(width, dpi)} ${points(height, dpi)}] " +
                "/Rotate ${quarterTurns.mod(4) * 90} /Resources << /XObject << /I $image 0 R >> >> /Contents $contents 0 R >>\nendobj\n",
        )
        pages += page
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
}
