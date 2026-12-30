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
class DoubleSided<T : Any> private constructor(val fronts: List<T>, val backs: List<T?>) {
    companion object {
        /**
         * Sheet k carries the sides 2k-1 and 2k of [pages]; every copy begins on a new sheet. A side is a page
         * number, or the list of pages that share it.
         */
        fun <T : Any> of(pages: List<T>, copies: Int): DoubleSided<T> {
            val sheets = List(copies) { pages.chunked(2) }.flatten()
            return DoubleSided(sheets.map { it[0] }, sheets.map { it.getOrNull(1) })
        }
    }
}
