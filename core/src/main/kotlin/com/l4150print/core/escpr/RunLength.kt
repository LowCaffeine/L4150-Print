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

/** Result of encoding one row: [size] bytes of the output buffer, compressed or copied as is. */
internal class EncodedRow(val size: Int, val compressed: Boolean)

/**
 * The driver's RunLengthEncode(). A count byte of 0x80 or more repeats the next pixel (257 - count)
 * times; a smaller one is followed by (count + 1) literal pixels. If the result would be larger than
 * the input, the row is copied uncompressed instead.
 *
 * [dst] must hold at least [pixels] * 3 bytes.
 */
internal fun encodeRow(src: ByteArray, pixels: Int, dst: ByteArray): EncodedRow {
    val limit = pixels * BYTES_PER_PIXEL
    var pixel = 0
    var out = 0
    while (pixel < pixels) {
        if (pixel + 1 < pixels && samePixel(src, pixel, pixel + 1)) {
            var run = 2
            while (pixel + run < pixels && run < MAX_RUN && samePixel(src, pixel + run - 1, pixel + run)) run++
            if (out + 1 + BYTES_PER_PIXEL > limit) return copyRow(src, limit, dst)
            dst[out++] = (257 - run).toByte()
            System.arraycopy(src, pixel * BYTES_PER_PIXEL, dst, out, BYTES_PER_PIXEL)
            out += BYTES_PER_PIXEL
            pixel += run
        } else {
            var count = 1
            while (pixel + count + 1 < pixels && count < MAX_LITERAL &&
                !samePixel(src, pixel + count, pixel + count + 1)
            ) count++
            val bytes = count * BYTES_PER_PIXEL
            if (out + 1 + bytes > limit) return copyRow(src, limit, dst)
            dst[out++] = (count - 1).toByte()
            System.arraycopy(src, pixel * BYTES_PER_PIXEL, dst, out, bytes)
            out += bytes
            pixel += count
        }
    }
    return EncodedRow(out, compressed = true)
}

private fun copyRow(src: ByteArray, size: Int, dst: ByteArray): EncodedRow {
    System.arraycopy(src, 0, dst, 0, size)
    return EncodedRow(size, compressed = false)
}

private fun samePixel(b: ByteArray, first: Int, second: Int): Boolean {
    val i = first * BYTES_PER_PIXEL
    val j = second * BYTES_PER_PIXEL
    return b[i] == b[j] && b[i + 1] == b[j + 1] && b[i + 2] == b[j + 2]
}

internal const val BYTES_PER_PIXEL = 3
private const val MAX_RUN = 0x81
private const val MAX_LITERAL = 0x80
