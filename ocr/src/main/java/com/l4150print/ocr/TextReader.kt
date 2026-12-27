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

/** Finds the words on a picture. The rest of the app knows no more than this about how it is done. */
interface TextReader {
    /**
     * Reads [picture] after turning it clockwise by [quarters] of a full turn. The words are measured on the
     * picture as it was handed over. Keep the picture until this returns, also when it is cancelled.
     */
    suspend fun read(picture: Bitmap, quarters: Int): List<Word>
}

/** The reader this app uses. It works on the device, without a connection. */
fun textReader(context: Context): TextReader = PaddleReader(context.applicationContext)
