/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.scan

import android.util.Log
import com.l4150print.app.SettingsStore
import com.l4150print.core.scan.ReadingQueue
import com.l4150print.core.scan.Word
import com.l4150print.ocr.TextReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/** The pages to save, with the words of those that could be read. */
class ReadPages(val pages: List<ScanPage>, val words: Map<ScanPage, List<Word>>, val unread: Int)

/** Page [page] of [count] is being read. */
data class Reading(val page: Int, val count: Int)

/** Reads the text of the scanned pages in the background, as long as they are to become a searchable PDF. */
class PageReading(
    private val store: ScanStore,
    private val settings: SettingsStore,
    private val pictures: ScanPictures,
    private val reader: TextReader,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = ReadingQueue(scope, read = ::read)

    init {
        scope.launch {
            combine(store.pages, settings.settings) { pages, settings -> if (settings.readsText) pages else emptyList() }
                .distinctUntilChanged().collect(queue::set)
        }
    }

    /** Waits until all pages are read, and says through [waiting] how far it is. Edits made meanwhile count. */
    suspend fun finish(waiting: (Reading) -> Unit): ReadPages {
        queue.retry()
        return combine(store.pages, settings.settings, queue.results) { pages, settings, results ->
            if (settings.readsText) pages to results else pages to null
        }.onEach { (pages, results) ->
            val done = pages.count { results == null || it in results }
            if (done < pages.size) waiting(Reading(done + 1, pages.size))
        }.first { (pages, results) -> results == null || pages.all { it in results } }.let { (pages, results) ->
            val words = pages.mapNotNull { page -> results?.get(page)?.let { page to it } }.toMap()
            ReadPages(pages, words, if (results == null) 0 else pages.size - words.size)
        }
    }

    private suspend fun read(page: ScanPage): List<Word> = try {
        val (picture, scale) = pictures.forReading(page)
        reader.read(picture, page.turns).map { it.original(0, picture.width, picture.height, scale) }.also { picture.recycle() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Log.w("PageReading", "The text of a page could not be read", e)
        throw e
    }
}
