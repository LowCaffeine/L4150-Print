/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

/** Reads a print file back into pages, independently of the encoder, for comparisons. */
class ParsedJob(val names: List<String>, val pages: List<Page>, val colourCode: Int, val qualityCode: Int) {
    class Page(val pagesLeft: Int, val rows: Map<Int, IntArray>)

    companion object {
        fun parse(b: ByteArray, width: Int = 2892): ParsedJob {
            val marker = byteArrayOf(0x1B, 0x28, 0x52, 6, 0, 0) + "ESCPR".toByteArray()
            var p = (0..b.size - marker.size).first { s -> marker.indices.all { b[s + it] == marker[it] } } + marker.size
            val names = mutableListOf<String>()
            val pages = mutableListOf<Page>()
            var rows = mutableMapOf<Int, IntArray>()
            var left = -1
            var colour = -1
            var quality = -1
            while (names.lastOrNull() != "endj") {
                check(b[p] == 0x1B.toByte()) { "No command at $p" }
                val size = (0..3).sumOf { u(b, p + 2 + it) shl (8 * it) }
                val name = String(b, p + 6, 4, Charsets.US_ASCII)
                val d = p + 10
                names += name
                when (name) {
                    "setq" -> { quality = u(b, d + 1); colour = u(b, d + 2) }
                    "sttp" -> rows = mutableMapOf()
                    "setn" -> left = u(b, d)
                    "dsnd" -> {
                        val y = (u(b, d + 2) shl 8) or u(b, d + 3)
                        val n = (u(b, d + 5) shl 8) or u(b, d + 6)
                        check(n == size - 7) { "Bad data size in row $y" }
                        check(rows.put(y, pixels(b, d + 7, n, u(b, d + 4) == 1, width)) == null) { "Row $y sent twice" }
                    }
                    "endp" -> pages += Page(left, rows)
                }
                p = d + size
            }
            return ParsedJob(names, pages, colour, quality)
        }

        private fun pixels(b: ByteArray, start: Int, size: Int, compressed: Boolean, width: Int): IntArray {
            val out = IntArray(width)
            var x = 0
            var i = start
            fun rgb(at: Int) = (0xFF shl 24) or (u(b, at) shl 16) or (u(b, at + 1) shl 8) or u(b, at + 2)
            while (i < start + size) {
                val count = if (compressed) u(b, i++) else width - 1
                if (compressed && count >= 128) {
                    val c = rgb(i); i += 3
                    repeat(257 - count) { out[x++] = c }
                } else {
                    repeat(count + 1) { out[x++] = rgb(i); i += 3 }
                }
            }
            check(x == width && i == start + size) { "Row is $x pixels wide" }
            return out
        }

        private fun u(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    }
}
