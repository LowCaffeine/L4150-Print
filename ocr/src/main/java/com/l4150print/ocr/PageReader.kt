/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.ocr

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtLoggingLevel
import ai.onnxruntime.OrtSession
import com.l4150print.core.scan.Word
import kotlin.math.max

/** What a [LineReader] needs: the model and the characters it knows. */
internal class Alphabet(val model: ByteArray, val characters: List<String>)

/**
 * Reads a whole page with three models of PaddleOCR: one finds the lines, one reads Latin letters and one Arabic.
 * It knows nothing of Android, so that it can be tested on the PC.
 */
internal class PageReader(finder: ByteArray, latin: Alphabet, arabic: Alphabet, threads: Int, longSide: Int = LineFinder.LONG_SIDE) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(threads)
        setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR)
        // Every line has another size, so memory kept for the next one would only pile up.
        setCPUArenaAllocator(false)
        setMemoryPatternOptimization(false)
    }
    private val sessions = listOf(finder, latin.model, arabic.model).map { environment.createSession(it, options) }
    private val finder = LineFinder(environment, sessions[0], longSide)
    private val latin = LineReader(environment, sessions[1], latin.characters)
    private val arabic = LineReader(environment, sessions[2], arabic.characters)

    /** The words on [page], line by line in the order they are read. [goOn] is asked before each line and can throw to stop. */
    fun read(page: Pixels, goOn: () -> Unit = {}): List<Word> {
        val lines = finder.find(page).mapNotNull { box ->
            goOn()
            if (box.height > TALL * box.width) upright(page, box) else best(page, Strip(page, box))
        }.filter { (_, line) -> line.sure >= SURE && line.letters.any { !it.isSpace } }
        val rightToLeft = lines.count { (_, line) -> line.rightToLeft } * 2 > lines.size
        return readingOrder(lines, rightToLeft) { (strip, _) -> strip.box }.flatMap { (strip, line) -> words(strip, line) }
    }

    /** A narrow box is a single letter, or a line that runs up or down the page. */
    private fun upright(page: Pixels, box: Box): Pair<Strip, Line>? =
        listOf(box, box.sideways(Math.PI / 2), box.sideways(-Math.PI / 2)).map { best(page, Strip(page, it)) }.maxByOrNull { it.second.sure }

    private fun best(page: Pixels, strip: Strip): Pair<Strip, Line> {
        val latin = latin.read(strip)
        if (latin.sure >= CERTAIN && split(strip, latin).none { it.doubtful(strip) }) return strip to latin
        val arabic = arabic.read(strip)
        val letters = arabic.letters.count { it.text.isArabic() && it.sure >= CLEAR }
        val main = if (letters * 2 > latin.letters.count { it.text[0].isLetterOrDigit() && it.sure >= CLEAR }) arabic else latin
        return strip to completed(page, strip, main)
    }

    /** Reads the parts of a line again by themselves that a model for another script left out or was not sure of. */
    private fun completed(page: Pixels, strip: Strip, line: Line): Line {
        val letters = ArrayList<Letter>()
        for (part in split(strip, line)) {
            if (letters.isNotEmpty()) letters += Letter(" ", part.from - 1)
            letters += (if (part.doubtful(strip)) alone(page, strip, part) else null) ?: part.letters
        }
        return Line(letters)
    }

    private fun alone(page: Pixels, strip: Strip, part: Part): List<Letter>? {
        val from = part.from - MARGIN
        val piece = Strip(page, strip.box.part(from * strip.scale, (part.to + MARGIN) * strip.scale))
        val best = listOf(latin, arabic).map { it.read(piece) }.maxBy { it.sure }
        return if (best.sure < max(CLEAR, Line(part.letters).sure)) null else best.letters.map { Letter(it.text, it.at + from, it.sure) }
    }

    override fun close() {
        sessions.forEach { it.close() }
        options.close()
    }

    companion object {
        private const val TALL = 1.5
        private const val SURE = 0.5
        private const val CERTAIN = 0.9
        private const val MARGIN = 4 // columns
    }
}

private val Line.rightToLeft get() = letters.count { it.text.isArabic() } * 2 > letters.count { it.text[0].isLetter() }

private const val CLEAR = 0.7 // how sure a model has to be of a letter

/** A piece of a line between two gaps, with what was read there. */
internal class Part(val from: Double, val to: Double, val letters: List<Letter>) {
    /** Whether letters are missing here, or the model was not sure of them. */
    fun doubtful(strip: Strip) = Line(letters.filter { !it.isSpace }).let { it.sure < CLEAR || strip.inked(from, to) > WIDE * it.letters.size }

    private companion object {
        const val WIDE = Strip.HEIGHT * 0.65
    }
}

/** Splits a line at the spaces the model found, and at other gaps that are about as wide. */
internal fun split(strip: Strip, line: Line): List<Part> {
    val spaces = groups(line.letters).zipWithNext { a, b -> strip.gap(a.last().at, b.first().at) }
    val usual = if (spaces.size < 2) Strip.HEIGHT / 5.0 else spaces.map { (from, to) -> to - from }.sorted()[spaces.size / 2]
    val pieces = spaces.fold(strip.pieces(max(usual * 0.7, Strip.HEIGHT / 10.0))) { pieces, (from, to) ->
        pieces.flatMap { piece -> if (from > piece.first && to < piece.second) listOf(piece.first to from, to to piece.second) else listOf(piece) }
    }
    val letters = line.letters.filter { !it.isSpace }.groupBy { letter -> pieces.indices.minBy { i -> max(pieces[i].first - letter.at, letter.at - pieces[i].second) } }
    val parts = ArrayList<Part>()
    for ((i, piece) in pieces.withIndex()) {
        val own = letters[i].orEmpty()
        val before = parts.lastOrNull()
        val (left, right) = before?.letters?.lastOrNull() to own.firstOrNull()
        // Digits stand further apart than letters, and Latin letters can be spaced out. There only the model tells.
        val together = left != null && right != null && line.letters.none { it.isSpace && it.at > left.at && it.at < right.at } &&
            !left.text.isArabic() && !right.text.isArabic()
        if (together) parts[parts.lastIndex] = Part(before!!.from, piece.second, before.letters + own) else parts += Part(piece.first, piece.second, own)
    }
    return parts
}

/** The words of a line, without what is between them. */
private fun groups(letters: List<Letter>): List<List<Letter>> {
    val groups = ArrayList<List<Letter>>()
    var open = ArrayList<Letter>()
    for (letter in letters + Letter(" ", 0.0)) {
        if (!letter.isSpace) {
            open += letter
        } else if (open.isNotEmpty()) {
            groups += open
            open = ArrayList()
        }
    }
    return groups
}

/** The words of a line from left to right, measured on the page. */
internal fun words(strip: Strip, line: Line): List<Word> {
    class Piece(val letters: List<Letter>, var left: Double = 0.0, var right: Double = 0.0)

    val pieces = groups(line.letters).map { Piece(it) }
    if (pieces.isEmpty()) return emptyList()
    pieces.first().left = strip.ends.first
    pieces.last().right = strip.ends.second
    for ((left, right) in pieces.zipWithNext()) {
        val (end, start) = strip.gap(left.letters.last().at, right.letters.first().at)
        left.right = end
        right.left = start
    }
    val (top, bottom) = strip.edges
    val box = strip.box
    val scale = strip.scale
    return pieces.mapIndexed { i, piece ->
        val right = max(piece.right, piece.left + 1)
        Word(
            piece.letters.joinToString("") { it.text },
            box.pageX(piece.left * scale, bottom * scale).toFloat(), box.pageY(piece.left * scale, bottom * scale).toFloat(),
            box.pageX(right * scale, bottom * scale).toFloat(), box.pageY(right * scale, bottom * scale).toFloat(),
            ((bottom - top) * scale).toFloat(),
            endsLine = i == pieces.lastIndex,
        )
    }
}

/** Whether there is a letter that is written from right to left. */
internal fun String.isArabic() = any { Character.getDirectionality(it) == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC }
