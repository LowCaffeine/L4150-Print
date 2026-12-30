/*
 * L4150 Print
 *
 * Ported to Kotlin from the Epson Inkjet Printer Driver (ESC/P-R) for Linux 1.7.17,
 * lib/epson-escpr-api.c and src/filter.c.
 * Copyright (C) Seiko Epson Corporation 2002-2019. Changed 2026: rewritten in Kotlin,
 * reduced to RGB rows on A4 plain paper.
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.escpr

import java.io.ByteArrayOutputStream

enum class ColourMode(internal val code: Int) { COLOUR(0), MONO(1) }

/**
 * Print quality on plain paper. Epson's L4150 profile offers only Standard and High for plain
 * paper; DRAFT exists in the driver code but has not been tested on this printer.
 */
enum class Quality(internal val code: Int) { DRAFT(0), NORMAL(1), HIGH(2) }

/** Paper size and margins in pixels at 360 dpi, the driver's resolution for every plain paper quality. */
data class PageLayout(
    val paperWidth: Int,
    val paperHeight: Int,
    val topMargin: Int,
    val leftMargin: Int,
    val printWidth: Int,
    val printHeight: Int,
) {
    companion object {
        const val DPI = 360

        /** A4 with 3 mm margins, as the driver sends it for the L4150. */
        val A4 = PageLayout(2976, 4209, 42, 42, 2892, 4125)
    }
}

/**
 * Builds the ESC/P-R commands of a print job. Each function returns whole commands, so a job can
 * always be stopped cleanly between two of them.
 */
class EscprEncoder(
    private val colour: ColourMode,
    private val quality: Quality,
    private val layout: PageLayout = PageLayout.A4,
) {
    private val rgb = ByteArray(layout.printWidth * BYTES_PER_PIXEL)
    private val encoded = ByteArray(layout.printWidth * BYTES_PER_PIXEL)

    /** Everything before the first page. */
    fun startJob(): ByteArray = ByteArrayOutputStream().apply {
        write(EXIT_PACKET_MODE)
        write(INIT_PRINTER)
        write(ENTER_REMOTE_MODE)
        remote("TI", 0, *be16(1900), 1, 1, 1, 1, 1) // the driver always sends this date
        remote("JS", 0, 0, 0, 0)
        remote("JH", 0, 0, 0, 0, 0, 0, *"ESCPRLib".map { it.code }.toIntArray())
        remote("HD", 0, 3, PLATFORM_LINUX)
        remote("PP", 0, 1, 0xFF) // paper source: automatic
        write(EXIT_REMOTE_MODE)
        write(ESCPR_MODE)
        command('q', "setq", 0 /* plain paper */, quality.code, colour.code, 0, 0, 0, 0 /* RGB */, 0, 0)
        command(
            'j', "setj",
            *be32(layout.paperWidth), *be32(layout.paperHeight),
            *be16(layout.topMargin), *be16(layout.leftMargin),
            *be32(layout.printWidth), *be32(layout.printHeight),
            0 /* 360 x 360 dpi */, 0 /* bidirectional */,
        )
    }.toByteArray()

    /** [pagesLeft] counts the pages after this one. The field is one byte, so it stays at 255 above that. */
    fun startPage(pagesLeft: Int): ByteArray = ByteArrayOutputStream().apply {
        command('p', "sttp")
        command('p', "setn", pagesLeft.coerceIn(0, 255))
    }.toByteArray()

    /**
     * One row of the page from ARGB pixels, starting at [offset]. Returns null for a white row, which
     * the driver leaves out. Transparent pixels must already be drawn on white.
     */
    fun row(y: Int, argb: IntArray, offset: Int = 0): ByteArray? {
        require(y in 0 until layout.printHeight) { "Row $y is outside the page" }
        var white = true
        var i = 0
        for (x in 0 until layout.printWidth) {
            val p = argb[offset + x]
            var r = p shr 16 and 0xFF
            var g = p shr 8 and 0xFF
            var b = p and 0xFF
            if (colour == ColourMode.MONO) {
                val grey = (299 * r + 587 * g + 114 * b + 500) / 1000
                r = grey; g = grey; b = grey
            }
            if (r and g and b != 0xFF) white = false
            rgb[i++] = r.toByte()
            rgb[i++] = g.toByte()
            rgb[i++] = b.toByte()
        }
        if (white) return null

        val data = encodeRow(rgb, layout.printWidth, encoded)
        val size = SEND_DATA_LENGTH + data.size
        val out = ByteArray(HEADER_LENGTH + size)
        writeHeader(out, 'd', "dsnd", size)
        // Bytes 10 and 11 are the x offset, always 0.
        out[12] = (y shr 8).toByte()
        out[13] = y.toByte()
        out[14] = if (data.compressed) 1 else 0
        out[15] = (data.size shr 8).toByte()
        out[16] = data.size.toByte()
        System.arraycopy(encoded, 0, out, HEADER_LENGTH + SEND_DATA_LENGTH, data.size)
        return out
    }

    /** The driver sends 0 ("no next page") after every page, also between pages. */
    fun endPage(): ByteArray = ByteArrayOutputStream().apply { command('p', "endp", 0) }.toByteArray()

    fun endJob(): ByteArray = ByteArrayOutputStream().apply {
        command('j', "endj")
        write(INIT_PRINTER)
        write(ENTER_REMOTE_MODE)
        remote("JE", 0)
        write(EXIT_REMOTE_MODE)
    }.toByteArray()

    internal companion object {
        const val HEADER_LENGTH = 10
        const val SEND_DATA_LENGTH = 7
        const val PLATFORM_LINUX = 4 // what the tested driver output declares

        val EXIT_PACKET_MODE = bytes(0, 0, 0, 0x1B, 1) + "@EJL 1284.4\n@EJL     \n".toByteArray(Charsets.US_ASCII)
        val INIT_PRINTER = bytes(0x1B, 0x40)
        val ENTER_REMOTE_MODE = bytes(0x1B, 0x28, 0x52, 8, 0, 0) + "REMOTE1".toByteArray(Charsets.US_ASCII)
        val EXIT_REMOTE_MODE = bytes(0x1B, 0, 0, 0)
        val ESCPR_MODE = bytes(0x1B, 0x28, 0x52, 6, 0, 0) + "ESCPR".toByteArray(Charsets.US_ASCII)

        fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

        fun be16(v: Int) = intArrayOf(v shr 8 and 0xFF, v and 0xFF)

        fun be32(v: Int) = intArrayOf(v ushr 24, v shr 16 and 0xFF, v shr 8 and 0xFF, v and 0xFF)

        /** Remote command: two letters, a 2-byte little-endian length, then the data. */
        fun ByteArrayOutputStream.remote(name: String, vararg data: Int) {
            write(name.toByteArray(Charsets.US_ASCII))
            write(data.size and 0xFF)
            write(data.size shr 8)
            write(bytes(*data))
        }

        fun ByteArrayOutputStream.command(cls: Char, name: String, vararg data: Int) {
            val out = ByteArray(HEADER_LENGTH + data.size)
            writeHeader(out, cls, name, data.size)
            for (i in data.indices) out[HEADER_LENGTH + i] = data[i].toByte()
            write(out)
        }

        /** ESC, class letter, 4-byte little-endian length, 4-letter name. */
        fun writeHeader(out: ByteArray, cls: Char, name: String, size: Int) {
            out[0] = 0x1B
            out[1] = cls.code.toByte()
            for (i in 0 until 4) out[2 + i] = (size ushr (8 * i)).toByte()
            for (i in 0 until 4) out[6 + i] = name[i].code.toByte()
        }
    }
}
