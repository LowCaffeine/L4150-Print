package com.l4150print.core

import com.l4150print.core.pages.DoubleSided
import org.junit.Assert.assertEquals
import org.junit.Test

class DoubleSidedTest {
    @Test fun evenNumberOfPages() {
        val job = DoubleSided.of((1..6).toList(), 1)
        assertEquals(listOf(1, 3, 5), job.fronts)
        assertEquals(listOf<Int?>(2, 4, 6), job.backs)
    }

    @Test fun oddNumberOfPagesEndsWithAnEmptyBack() {
        val job = DoubleSided.of((1..5).toList(), 1)
        assertEquals(listOf(1, 3, 5), job.fronts)
        assertEquals(listOf(2, 4, null), job.backs)
    }

    @Test fun copiesBeginOnANewSheet() {
        val job = DoubleSided.of(listOf(1, 2, 3), 2)
        assertEquals(listOf(1, 3, 1, 3), job.fronts)
        assertEquals(listOf(2, null, 2, null), job.backs)
    }

    @Test fun chosenPagesArePairedInTheirOrder() {
        val job = DoubleSided.of(listOf(1, 2, 3, 7), 1)
        assertEquals(listOf(1, 3), job.fronts)
        assertEquals(listOf<Int?>(2, 7), job.backs)
    }

    /** Follows the paper: face up in the output, turned over as a whole, fed from the top. */
    @Test fun everySheetGetsItsOwnBack() {
        for (pages in 2..9) for (copies in 1..3) {
            val job = DoubleSided.of((1..pages).toList(), copies)
            assertEquals("the whole stack goes through again", job.fronts.size, job.backs.size)
            job.fronts.zip(job.backs).forEach { (front, back) -> assertEquals((front + 1).takeIf { it <= pages }, back) }
        }
    }
}
