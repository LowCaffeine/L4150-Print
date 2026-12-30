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
 * The pages, from 1, to print of a document that Android's print screen handed over. [ranges] count from 0.
 * Android normally takes the unselected pages out of the document itself, so ranges that match nothing
 * in it mean everything.
 */
fun pagesInDocument(ranges: List<IntRange>, pageCount: Int): List<Int> =
    (1..pageCount).filter { page -> ranges.any { page - 1 in it } }.ifEmpty { (1..pageCount).toList() }
