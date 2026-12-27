/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.scan.ReadingQueue
import com.l4150print.core.scan.Word
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class ReadingQueueTest {
    /** Like a scanned page: an edit makes it another value with the same id. */
    private data class Page(val id: Int, val turns: Int = 0)

    private val scope = CoroutineScope(Dispatchers.Default)
    private val started = CopyOnWriteArrayList<Page>()

    @After fun stop() = scope.cancel()

    private fun words(page: Page) = listOf(Word("${page.id}/${page.turns}", 0f, 0f, 1f, 0f, 1f))

    private fun ReadingQueue<Page>.wait(done: (Map<Page, List<Word>?>) -> Boolean) = runBlocking { withTimeout(5000) { results.first(done) } }

    @Test fun tenPagesAreReadOneAtATimeAndInOrder() {
        val atOnce = AtomicInteger()
        val most = AtomicInteger()
        val queue = ReadingQueue<Page>(scope) {
            most.accumulateAndGet(atOnce.incrementAndGet(), ::maxOf)
            started += it
            delay(5)
            atOnce.decrementAndGet()
            words(it)
        }
        val pages = List(10) { Page(it) }
        queue.set(pages) // all at once, as when Finish follows immediately
        val results = queue.wait { it.size == 10 }
        assertEquals(pages, started)
        assertEquals(1, most.get())
        for (page in pages) assertEquals(words(page), results[page])
    }

    @Test fun pagesAddedLaterAndMovedOnesAreNotReadTwice() {
        val queue = ReadingQueue<Page>(scope) { started += it; words(it) }
        queue.set(listOf(Page(1)))
        queue.wait { it.size == 1 }
        queue.set(listOf(Page(1), Page(2)))
        queue.wait { it.size == 2 }
        queue.set(listOf(Page(2), Page(1)))
        queue.set(listOf(Page(3), Page(2), Page(1)))
        queue.wait { it.size == 3 }
        assertEquals(listOf(Page(1), Page(2), Page(3)), started)
    }

    @Test fun whatWasReadOfAnEditedPageIsDropped() {
        val queue = ReadingQueue<Page>(scope) { started += it; words(it) }
        queue.set(listOf(Page(1), Page(2)))
        queue.wait { it.size == 2 }
        queue.set(listOf(Page(1, turns = 1), Page(2)))
        assertFalse(Page(1) in queue.results.value)
        val results = queue.wait { it.size == 2 }
        assertEquals(words(Page(1, turns = 1)), results[Page(1, turns = 1)])
        assertEquals(3, started.size)
    }

    @Test fun aPageDeletedOrEditedWhileItIsReadLeavesNothing() {
        val gate = CompletableDeferred<Unit>()
        val begun = CompletableDeferred<Unit>()
        val queue = ReadingQueue<Page>(scope) {
            started += it
            if (it == Page(1)) { begun.complete(Unit); gate.await() }
            words(it)
        }
        queue.set(listOf(Page(1), Page(2), Page(3)))
        runBlocking { withTimeout(5000) { begun.await() } }
        queue.set(listOf(Page(1, turns = 1), Page(3)))
        gate.complete(Unit)
        val results = queue.wait { it.size == 2 }
        assertEquals(setOf(Page(1, turns = 1), Page(3)), results.keys)
        assertFalse("page 2 was deleted before its turn", Page(2) in started)
    }

    @Test fun switchingOffStopsAndSwitchingOnStartsAgain() {
        val queue = ReadingQueue<Page>(scope) { started += it; words(it) }
        queue.set(listOf(Page(1)))
        queue.wait { it.size == 1 }
        queue.set(emptyList())
        assertTrue(queue.results.value.isEmpty())
        queue.set(listOf(Page(1)))
        queue.wait { it.size == 1 }
        assertEquals(2, started.size)
    }

    @Test fun aFailureIsNotedAndTheRestGoesOn() {
        var broken = true
        val queue = ReadingQueue<Page>(scope) {
            if (it.id == 1 && broken) throw IllegalStateException()
            if (it.id == 2 && broken) throw OutOfMemoryError()
            if (it.id == 3 && broken) throw UnsatisfiedLinkError()
            words(it)
        }
        queue.set(List(5) { Page(it) })
        val results = queue.wait { it.size == 5 }
        for (id in 1..3) assertNull(results[Page(id)])
        assertEquals(words(Page(4)), results[Page(4)])
        broken = false
        queue.retry()
        assertEquals(words(Page(2)), queue.wait { it.size == 5 }[Page(2)])
    }

    @Test fun aReaderThatHangsDoesNotHoldUpTheRest() {
        val queue = ReadingQueue<Page>(scope, limitMs = 50) { if (it.id == 0) awaitCancellation() else words(it) }
        queue.set(listOf(Page(0), Page(1)))
        val results = queue.wait { it.size == 2 }
        assertNull(results[Page(0)])
        assertEquals(words(Page(1)), results[Page(1)])
    }
}
