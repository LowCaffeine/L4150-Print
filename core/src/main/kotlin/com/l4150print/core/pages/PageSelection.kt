/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.pages

sealed interface PageRanges {
    /** Page numbers from 1, in order and without repeats. */
    data class Valid(val pages: List<Int>) : PageRanges
    data object Empty : PageRanges
    data class NotUnderstood(val part: String) : PageRanges
    data class NoSuchPage(val page: String) : PageRanges
    data class Backwards(val part: String) : PageRanges
}

private val PART = Regex("""(\d+)(?:\s*[-–—]\s*(\d+))?""")

/** Reads text such as "3-8", "2,6,9" or "1-3,7" for a document of [pageCount] pages. */
fun parsePageRanges(text: String, pageCount: Int): PageRanges {
    if (text.isBlank()) return PageRanges.Empty
    val pages = sortedSetOf<Int>()
    for (part in text.split(',').map(String::trim)) {
        val match = PART.matchEntire(part) ?: return PageRanges.NotUnderstood(part)
        val first = match.groupValues[1]
        val last = match.groupValues[2].ifEmpty { first }
        for (n in listOf(first, last)) {
            if ((n.toIntOrNull() ?: Int.MAX_VALUE) !in 1..pageCount) return PageRanges.NoSuchPage(n)
        }
        if (last.toInt() < first.toInt()) return PageRanges.Backwards(part)
        pages += first.toInt()..last.toInt()
    }
    return PageRanges.Valid(pages.toList())
}

/** The shortest text for a set of pages: 1, 2, 3 and 7 become "1-3,7". */
fun formatPageRanges(pages: Collection<Int>): String {
    val runs = mutableListOf<IntRange>()
    for (page in pages.toSortedSet()) {
        val run = runs.lastOrNull()
        if (run != null && run.last == page - 1) runs[runs.lastIndex] = run.first..page else runs += page..page
    }
    return runs.joinToString(",") { if (it.first == it.last) "${it.first}" else "${it.first}-${it.last}" }
}

enum class PageChoice {
    ALL, ODD, EVEN, CUSTOM;

    fun pages(pageCount: Int, custom: List<Int> = emptyList()): List<Int> = when (this) {
        ALL -> (1..pageCount).toList()
        ODD -> (1..pageCount step 2).toList()
        EVEN -> (2..pageCount step 2).toList()
        CUSTOM -> custom
    }
}

/** The sheets to print, in order. Copies are collated: the whole set, then the whole set again. */
fun printOrder(pages: List<Int>, copies: Int, reverse: Boolean): List<Int> {
    val set = if (reverse) pages.reversed() else pages
    return List(copies) { set }.flatten()
}
