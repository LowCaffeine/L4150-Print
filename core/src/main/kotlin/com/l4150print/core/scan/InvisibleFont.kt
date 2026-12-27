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
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The font of the invisible text in a PDF. All characters share one shape without any area, so it can hold any
 * character without a real font for it. Every character that is used gets the next free number, and a table
 * in the PDF says what the numbers mean.
 */
internal class InvisibleFont {
    private val numbers = LinkedHashMap<Int, Int>() // from Unicode to the number in this font

    /** How a PDF page writes [words] over a picture of [height] pixels, or an empty text without usable words. */
    fun layer(words: List<Word>, height: Int, dpi: Int): String {
        val scale = 72.0 / dpi
        val text = StringBuilder()
        words.forEachIndexed { i, word ->
            val characters = characters(word.text)
            if (characters.isEmpty() || !(word.width > 0 && word.height > 0)) return@forEachIndexed
            val size = word.height * scale
            var angle = Math.atan2(-(word.y1 - word.y0).toDouble(), (word.x1 - word.x0).toDouble())
            // The ends of a straight word can be a pixel apart. Programs find lines better without such small angles.
            val straight = Math.rint(angle / QUARTER) * QUARTER
            if (abs(angle - straight) < STRAIGHT) angle = straight
            val across = cos(angle)
            val up = sin(angle)
            // From the middle, so that straightening moves both ends alike. The text stands a bit above the lower edge.
            val x = (word.x0 + word.x1) / 2 * scale - across * word.width / 2 * scale - up * size * DESCENT / UNITS
            val y = (height - (word.y0 + word.y1) / 2) * scale - up * word.width / 2 * scale + across * size * DESCENT / UNITS
            text.append("/F ${number(size)} Tf ${number(across, 4)} ${number(up, 4)} ${number(-up, 4)} ${number(across, 4)} ${number(x)} ${number(y)} Tm ")
            // The mark PDF has for letters that are read from right to left but written from left to right, as browsers set it.
            val reversed = reversed(characters)
            if (reversed) text.append("/ReversedChars BMC\n")
            show(text, characters, word.width * scale, size)
            if (reversed) text.append("EMC\n")
            // The space fills the gap, so that marking a line leaves no holes.
            val next = words.getOrNull(i + 1)
            if (!word.endsLine && next != null) {
                val gap = hypot(next.x0 - word.x1, next.y0 - word.y1) * scale
                show(text, listOf(' '.code), gap.coerceIn(size * 0.1, size * 10), size)
            }
        }
        return if (text.isEmpty()) "" else "BT 3 Tr ${text}ET" // 3 is invisible
    }

    private fun show(target: StringBuilder, characters: List<Int>, width: Double, size: Double) {
        target.append(number(100 * width / (characters.size * size * WIDTH / UNITS))).append(" Tz <")
        for (character in characters) {
            target.append("%04X".format(Locale.ROOT, numbers.getOrPut(character) { numbers.size + 1 }))
        }
        target.append("> Tj\n")
    }

    /** Whether a word is read from right to left as a whole. Numbers and Latin letters in it are not. */
    private fun reversed(characters: List<Int>): Boolean {
        val directions = characters.map { Character.getDirectionality(it) }
        return directions.any { it == Character.DIRECTIONALITY_RIGHT_TO_LEFT || it == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } &&
            directions.none {
                it == Character.DIRECTIONALITY_LEFT_TO_RIGHT || it == Character.DIRECTIONALITY_EUROPEAN_NUMBER || it == Character.DIRECTIONALITY_ARABIC_NUMBER
            }
    }

    /** Unicode characters of [text] without what means nothing by itself, such as half of a pair. */
    private fun characters(text: String): List<Int> = text.codePoints().toArray().filter {
        val type = Character.getType(it).toByte()
        type != Character.CONTROL && type != Character.SURROGATE && type != Character.UNASSIGNED && !Character.isWhitespace(it) &&
            (it in numbers || numbers.size < LAST)
    }

    /** The table with the meaning of every number, in the form PDF asks for. */
    fun toUnicode(): ByteArray = buildString {
        append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
        append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n")
        append("/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n")
        append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n")
        for (part in numbers.entries.chunked(100)) { // more are not allowed at once
            append("${part.size} beginbfchar\n")
            for ((character, number) in part) {
                val utf16 = Character.toChars(character).joinToString("") { "%04X".format(Locale.ROOT, it.code) }
                append("<%04X> <$utf16>\n".format(Locale.ROOT, number))
            }
            append("endbfchar\n")
        }
        append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n")
    }.toByteArray(Charsets.US_ASCII)

    /** The shape in the font for every number: always the same one. Number 0 stands for a missing character. */
    fun shapes(): ByteArray = table(2 * (numbers.size + 1)) { repeat(numbers.size) { putShort(2 * (it + 1), 1) } }

    /**
     * A TrueType font with the shape twice, because the first one has to be for missing characters. The shape is a
     * line from one corner of a character to the opposite one and back. PDFium marks found text as high as the shape
     * is, and a shape without area cannot be painted even by a program that ignores that the text is invisible.
     */
    fun trueType(): ByteArray {
        val tables = sortedMapOf(
            "glyf" to table(2 * SHAPE) {
                repeat(2) {
                    putShort(1).putShort(0).putShort((-DESCENT).toShort()).putShort(WIDTH.toShort()).putShort((UNITS - DESCENT).toShort())
                    putShort(1).putShort(0).put(1).put(1) // the last of two points, no instructions, both points on the line
                    putShort(0).putShort(WIDTH.toShort()).putShort((-DESCENT).toShort()).putShort(UNITS.toShort())
                }
            },
            "head" to table(54) {
                putInt(0x00010000).putInt(0x00010000).putInt(0).putInt(0x5F0F3CF5)
                putShort(0).putShort(UNITS.toShort()).putLong(0).putLong(0)
                putShort(0).putShort((-DESCENT).toShort()).putShort(WIDTH.toShort()).putShort((UNITS - DESCENT).toShort())
                putShort(0).putShort(8).putShort(2).putShort(0).putShort(0)
            },
            "hhea" to table(36) {
                putInt(0x00010000).putShort((UNITS - DESCENT).toShort()).putShort((-DESCENT).toShort()).putShort(0)
                putShort(WIDTH.toShort()).putShort(0).putShort(0).putShort(0).putShort(1)
                position(34)
                putShort(1) // all characters have the width given first in hmtx
            },
            "hmtx" to table(6) { putShort(WIDTH.toShort()) },
            "loca" to table(6) { repeat(3) { putShort((it * SHAPE / 2).toShort()) } },
            "maxp" to table(32) { putInt(0x00010000).putShort(2).putShort(2).putShort(1).position(14).putShort(2) },
        )
        val out = ByteArrayOutputStream()
        val power = Integer.highestOneBit(tables.size)
        out.write(
            table(12) {
                putInt(0x00010000).putShort(tables.size.toShort()).putShort((power * 16).toShort())
                putShort(Integer.numberOfTrailingZeros(power).toShort()).putShort(((tables.size - power) * 16).toShort())
            },
        )
        var at = 12 + 16 * tables.size
        for ((name, data) in tables) {
            out.write(name.toByteArray(Charsets.US_ASCII))
            out.write(table(12) { putInt(sum(data)).putInt(at).putInt(data.size) })
            at += padded(data.size)
        }
        for (data in tables.values) out.write(data.copyOf(padded(data.size)))
        val font = out.toByteArray()
        val head = 12 + 16 * tables.size + padded(tables.getValue("glyf").size)
        ByteBuffer.wrap(font).putInt(head + 8, 0xB1B0AFBA.toInt() - sum(font))
        return font
    }

    private fun table(size: Int, fill: ByteBuffer.() -> Unit): ByteArray = ByteBuffer.allocate(size).apply(fill).array()

    private fun padded(size: Int) = (size + 3) / 4 * 4

    private fun sum(data: ByteArray): Int {
        val words = ByteBuffer.wrap(data.copyOf(padded(data.size)))
        var sum = 0
        while (words.hasRemaining()) sum += words.getInt()
        return sum
    }

    private fun number(value: Double, digits: Int = 2) = "%.${digits}f".format(Locale.ROOT, value)

    companion object {
        const val UNITS = 1000
        const val WIDTH = 500

        /** How far the letters reach below the line they stand on. */
        const val DESCENT = 200
        private const val LAST = 0xFFFE
        private const val SHAPE = 24 // bytes
        private const val QUARTER = Math.PI / 2
        private const val STRAIGHT = 0.02 // about one degree
    }
}
