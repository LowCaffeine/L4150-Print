/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.pages.pagesInDocument
import org.junit.Assert.assertEquals
import org.junit.Test

class SystemPagesTest {
    @Test
    fun allPagesAsAndroidSendsThem() = assertEquals(listOf(1, 2, 3), pagesInDocument(listOf(0..Int.MAX_VALUE), 3))

    @Test
    fun chosenRanges() = assertEquals(listOf(2, 4, 5), pagesInDocument(listOf(1..1, 3..9), 5))

    @Test
    fun rangesBeyondAShortenedDocumentMeanAllOfIt() = assertEquals(listOf(1, 2), pagesInDocument(listOf(4..5), 2))
}
