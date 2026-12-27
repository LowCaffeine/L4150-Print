/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.scan

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads the text of pages in the background, one page at a time and in their order. A page [P] has to differ
 * from itself after an edit: the old one is then no longer among the pages, and what was read of it is dropped.
 */
class ReadingQueue<P : Any>(
    private val scope: CoroutineScope,
    private val limitMs: Long = 120_000,
    private val read: suspend (P) -> List<Word>,
) {
    private var pages = emptyList<P>()
    private var working = false
    private val _results = MutableStateFlow<Map<P, List<Word>?>>(emptyMap())

    /** The words of every page that is done, or null for a page that could not be read. */
    val results = _results.asStateFlow()

    /** Reads [pages] from now on, apart from those already done, and forgets all others. */
    @Synchronized
    fun set(pages: List<P>) {
        this.pages = pages
        val now = pages.toSet()
        _results.value = _results.value.filterKeys { it in now }
        start()
    }

    /** Tries the pages again that could not be read. */
    @Synchronized
    fun retry() {
        _results.value = _results.value.filterValues { it != null }
        start()
    }

    private fun start() {
        if (working || next() == null) return
        working = true
        scope.launch {
            while (true) {
                val page = take() ?: break
                val words = try {
                    withTimeoutOrNull(limitMs) { read(page) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) { // also too little memory, or a library that does not load
                    null
                }
                keep(page, words)
            }
        }
    }

    private fun next(): P? = pages.firstOrNull { it !in _results.value }

    @Synchronized
    private fun take(): P? = next().also { if (it == null) working = false }

    @Synchronized
    private fun keep(page: P, words: List<Word>?) {
        if (page in pages) _results.value += page to words
    }
}
