/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.pages

/**
 * A double-sided job for a printer that prints one side only: all [fronts] first, then the user turns
 * the stack over and all [backs] follow in the same order. A null back is an empty side: that sheet
 * passes through the printer blank, so the whole stack ends up in the output in its order.
 */
class DoubleSided private constructor(val fronts: List<Int>, val backs: List<Int?>) {
    companion object {
        /** Sheet k carries the pages 2k-1 and 2k of [pages]; every copy begins on a new sheet. */
        fun of(pages: List<Int>, copies: Int): DoubleSided {
            val sheets = List(copies) { pages.chunked(2) }.flatten()
            return DoubleSided(sheets.map { it[0] }, sheets.map { it.getOrNull(1) })
        }
    }
}
