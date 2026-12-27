/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.ocr

import android.content.Context
import android.graphics.Bitmap
import com.l4150print.core.scan.Word
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.min

/** The open models of PaddleOCR for Latin and Arabic letters, which come with the app. ONNX Runtime does the computing. */
internal class PaddleReader(private val context: Context) : TextReader {
    private val reader by lazy {
        val threads = min(4, Runtime.getRuntime().availableProcessors())
        PageReader(file("lines.onnx"), Alphabet(file("letters.onnx"), list("letters.txt")), Alphabet(file("arabic.onnx"), list("arabic.txt")), threads)
    }

    override suspend fun read(picture: Bitmap, quarters: Int): List<Word> = withContext(Dispatchers.Default) {
        val pixels = IntArray(picture.width * picture.height)
        picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
        reader.read(Pixels(pixels, picture.width, picture.height, quarters)) { ensureActive() }
            .map { it.original(quarters, picture.width, picture.height, 1f) }
    }

    private fun file(name: String) = context.assets.open("ocr/$name").use { it.readBytes() }

    private fun list(name: String) = context.assets.open("ocr/$name").bufferedReader().use { it.readLines() }
}
