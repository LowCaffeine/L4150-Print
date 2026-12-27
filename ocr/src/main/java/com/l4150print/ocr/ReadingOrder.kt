/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.ocr

import kotlin.math.max
import kotlin.math.min

/**
 * Puts the pieces of text on a page in the order in which they are read: columns one after the other, and each
 * from top to bottom. The rules are those of Thomas Breuel ("High Performance Document Layout Analysis", 2003).
 */
internal fun <T> readingOrder(pieces: List<T>, rightToLeft: Boolean, box: (T) -> Box): List<T> {
    class Place(val piece: T, box: Box) {
        val left = if (rightToLeft) -box.right else box.left
        val right = if (rightToLeft) -box.left else box.right
        val middle = box.y
        val top = box.top
        val bottom = box.bottom

        fun over(other: Place) = min(right, other.right) - max(left, other.left) > 0
        fun beside(other: Place) = min(bottom, other.bottom) - max(top, other.top) > min(bottom - top, other.bottom - other.top) / 2
    }

    val places = pieces.map { Place(it, box(it)) }.sortedWith(compareBy({ it.middle }, { it.left }))
    fun before(a: Place, b: Place): Boolean = when {
        a.over(b) && !a.beside(b) -> a.middle < b.middle
        a.left + a.right >= b.left + b.right -> false
        a.beside(b) -> true
        // Another column, unless a line in between runs across both.
        else -> places.none { it.over(a) && it.over(b) && it !== a && it !== b && it.middle > min(a.middle, b.middle) && it.middle < max(a.middle, b.middle) }
    }

    val follows = places.map { b -> places.indices.filterTo(HashSet()) { places[it] !== b && before(places[it], b) } }
    val left = places.indices.toMutableList()
    val order = ArrayList<T>()
    while (left.isNotEmpty()) {
        // The rules can contradict each other on a disorderly page. Then the uppermost piece goes first.
        val next = left.firstOrNull { i -> follows[i].isEmpty() } ?: left.first()
        left.remove(next)
        for (rest in left) follows[rest].remove(next)
        order += places[next].piece
    }
    return order
}
