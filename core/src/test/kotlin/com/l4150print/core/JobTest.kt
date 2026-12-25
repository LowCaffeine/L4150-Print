package com.l4150print.core

import com.l4150print.core.escpr.ColourMode
import com.l4150print.core.escpr.JobChunk
import com.l4150print.core.escpr.PageEnd
import com.l4150print.core.escpr.PageSource
import com.l4150print.core.escpr.Quality
import com.l4150print.core.escpr.encodeJob
import com.l4150print.core.job.JobEnd
import com.l4150print.core.job.JobTracker
import com.l4150print.core.net.RawPrintClient
import com.l4150print.core.status.Condition
import com.l4150print.core.status.PrinterStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory

class JobTest {
    /** Rows that barely compress, so a page is megabytes. */
    private val noisy = object : PageSource {
        override fun readBand(top: Int, rows: Int, argb: IntArray) {
            for (i in argb.indices) argb[i] = (i * 7919 + top) or (0xFF shl 24)
        }
    }

    private fun send(tracker: JobTracker, sheet: Int, sheets: Int, now: Long, end: PageEnd? = PageEnd.PRINTED) =
        tracker.sent(JobChunk(ByteArray(0), sheet, sheet.toFloat() / sheets, end), now)

    private fun JobTracker.reads(condition: Condition, count: Long, now: Long): JobEnd? {
        val answer = when (condition) {
            Condition.READY -> PrinterStatus(2, 3, 0, count)
            Condition.PRINTING -> PrinterStatus(2, 4, 0, count)
            Condition.OUT_OF_PAPER -> PrinterStatus(5, 1, 0x4200, count)
            else -> null
        }
        return status(condition, answer, now)
    }

    @Test fun progressFollowsThePaperNotTheData() {
        val job = JobTracker(4, 100)
        for (sheet in 1..4) send(job, sheet, 4, 10)
        job.allSent(20)
        assertNull(job.reads(Condition.PRINTING, 100, 1_000))
        assertEquals(1, job.progress().sheet)
        assertTrue(job.progress().percent < 25)
        assertNull(job.reads(Condition.PRINTING, 102, 9_000))
        assertEquals(3, job.progress().sheet)
        assertTrue(job.progress().percent in 50..74)
        assertNull("the last page is still coming out", job.reads(Condition.PRINTING, 104, 20_000))
        assertEquals(99, job.progress().percent)
        assertEquals(JobEnd.FINISHED, job.reads(Condition.READY, 104, 21_000))
    }

    @Test fun percentNeverGoesBack() {
        val job = JobTracker(2, null)
        send(job, 1, 2, 10)
        val before = job.progress().percent
        job.reads(Condition.PRINTING, 5, 100)
        assertTrue(job.progress().percent >= before)
    }

    @Test fun blankPagesDoNotHang() {
        val job = JobTracker(3, 100)
        send(job, 1, 3, 10)
        send(job, 2, 3, 20, PageEnd.BLANK)
        send(job, 3, 3, 30)
        job.allSent(40)
        assertNull(job.reads(Condition.PRINTING, 101, 5_000))
        assertEquals("page 1 is out, 2 is blank", 3, job.progress().sheet)
        assertNull("idle, but not yet for long", job.reads(Condition.READY, 102, 10_000))
        assertNull(job.reads(Condition.READY, 102, 14_000))
        assertEquals(JobEnd.FINISHED, job.reads(Condition.READY, 102, 18_000))
        assertFalse("blank pages are never counted", job.pagesMissing())
    }

    @Test fun onlyBlankPages() {
        val job = JobTracker(1, 100)
        send(job, 1, 1, 10, PageEnd.BLANK)
        job.allSent(20)
        assertNull(job.reads(Condition.READY, 100, 1_000))
        assertNull(job.reads(Condition.PRINTING, 100, 3_000))
        assertNull(job.reads(Condition.READY, 100, 6_000))
        assertEquals(JobEnd.FINISHED, job.reads(Condition.READY, 100, 14_000))
    }

    @Test fun idleBeforeEverythingIsSentIsNotTheEnd() {
        val job = JobTracker(2, 100)
        send(job, 1, 2, 10)
        assertNull(job.reads(Condition.READY, 101, 60_000))
        assertFalse(job.progress().allSent)
    }

    @Test fun waitsForPaperAsLongAsItTakes() {
        val job = JobTracker(1, 100)
        send(job, 1, 1, 10)
        job.allSent(20)
        for (t in 1_000L..3_600_000 step 60_000) assertNull(job.reads(Condition.OUT_OF_PAPER, 100, t))
        assertEquals(Condition.OUT_OF_PAPER, job.progress().condition)
        assertNull(job.reads(Condition.PRINTING, 100, 3_700_000))
        assertEquals(JobEnd.FINISHED, job.reads(Condition.READY, 101, 3_720_000))
    }

    @Test fun missedRepliesAreNotTheEnd() {
        val job = JobTracker(1, 100)
        send(job, 1, 1, 10)
        job.allSent(20)
        // The last known condition is repeated while replies are missing.
        for (t in 1_000L..7_000 step 1_000) assertNull(job.status(Condition.READY, null, t))
        assertNull(job.status(Condition.OFFLINE, null, 9_000))
        assertNull(job.status(Condition.OFFLINE, null, 100_000))
        assertEquals(JobEnd.LOST, job.status(Condition.OFFLINE, null, 130_000))
    }

    @Test fun offlineIsNotLostWhileDataStillFlows() {
        val job = JobTracker(9, 100)
        for (t in 0L..600_000 step 10_000) {
            send(job, 1, 9, t, end = null)
            assertNull(job.status(Condition.OFFLINE, null, t))
        }
    }

    @Test fun cancelledJobEndsWhenThePrinterRests() {
        val job = JobTracker(5, 100)
        send(job, 1, 5, 10)
        job.cancel()
        job.allSent(20)
        assertNull(job.reads(Condition.PRINTING, 100, 1_000))
        assertNull(job.reads(Condition.READY, 101, 5_000))
        assertEquals(JobEnd.CANCELLED, job.reads(Condition.READY, 101, 9_000))
    }

    @Test fun nextSheetWaitsForTheOneBefore() {
        val job = JobTracker(3, 100)
        assertTrue("the first one goes at once", job.mayStartSheet(0))
        send(job, 1, 3, 1_000)
        assertFalse(job.mayStartSheet(1_000))
        assertNull(job.reads(Condition.PRINTING, 100, 2_000))
        assertFalse(job.mayStartSheet(30_000))
        assertNull(job.reads(Condition.OUT_OF_PAPER, 100, 60_000))
        assertFalse("not while waiting for paper either", job.mayStartSheet(600_000))
        assertNull(job.reads(Condition.PRINTING, 101, 610_000))
        assertTrue(job.mayStartSheet(610_000))
    }

    @Test fun blankSheetsAndMissingCountersDoNotHoldTheJob() {
        val blank = JobTracker(3, 100)
        send(blank, 1, 3, 10, PageEnd.BLANK)
        assertTrue(blank.mayStartSheet(10))
        val unknown = JobTracker(3, null)
        send(unknown, 1, 3, 10)
        assertTrue(unknown.mayStartSheet(10))
        val stuck = JobTracker(3, 100) // the counter never moves although the printer rests
        send(stuck, 1, 3, 1_000)
        assertNull(stuck.reads(Condition.READY, 100, 1_500))
        assertFalse("may only be about to start", stuck.mayStartSheet(4_000))
        assertTrue(stuck.mayStartSheet(7_600))
        val offline = JobTracker(3, 100)
        send(offline, 1, 3, 10)
        assertNull(offline.status(Condition.OFFLINE, null, 9_000))
        assertTrue(offline.mayStartSheet(9_000))
    }

    private val jam = PrinterStatus(5, 1, 0x0600, 100)

    @Test fun aJamIsShownAlsoWhileCancelling() {
        val job = JobTracker(3, 100)
        send(job, 1, 3, 10)
        job.cancel()
        job.allSent(20)
        assertNull(job.status(jam.condition, jam, 5_000))
        assertEquals(Condition.PAPER_JAM, job.progress().condition)
        assertEquals("5-1-0600", job.progress().code)
        // Cleared by hand. The jammed page is never counted, and the cancel still ends.
        assertNull(job.reads(Condition.READY, 100, 90_000))
        assertEquals(JobEnd.CANCELLED, job.reads(Condition.READY, 100, 94_000))
    }

    @Test fun aJobGoesOnAfterAJamAlthoughThePageWasNotCounted() {
        val job = JobTracker(3, 100)
        send(job, 1, 3, 10)
        assertNull(job.status(jam.condition, jam, 5_000))
        assertFalse(job.mayStartSheet(60_000))
        assertNull(job.reads(Condition.READY, 100, 90_000))
        assertTrue(job.mayStartSheet(96_000))
        send(job, 2, 3, 96_000)
        assertNull(job.reads(Condition.PRINTING, 100, 97_000))
        assertFalse("the next page is counted again", job.mayStartSheet(97_000))
        assertNull(job.reads(Condition.PRINTING, 101, 110_000))
        assertTrue(job.mayStartSheet(110_000))
        send(job, 3, 3, 110_000)
        job.allSent(110_100)
        assertNull(job.reads(Condition.PRINTING, 101, 111_000))
        assertEquals(3, job.progress().sheet)
        assertEquals(JobEnd.FINISHED, job.reads(Condition.READY, 102, 125_000))
        assertTrue(job.pagesMissing())
    }

    @Test fun aJobGoesOnAfterAJamAlthoughThePrinterNeverSaysReady() {
        val job = JobTracker(2, 100)
        send(job, 1, 2, 10)
        assertNull(job.status(jam.condition, jam, 5_000))
        assertNull(job.reads(Condition.PRINTING, 100, 60_000))
        assertFalse("the page may still come out", job.mayStartSheet(100_000))
        assertTrue(job.mayStartSheet(105_000))
    }

    @Test fun aPrinterThatStopsWithoutSayingWhyIsNoticed() {
        val job = JobTracker(2, 100)
        send(job, 1, 2, 1_000)
        assertNull(job.reads(Condition.PRINTING, 100, 2_000))
        assertNull(job.reads(Condition.PRINTING, 100, 140_000))
        assertEquals(Condition.PRINTING, job.progress().condition)
        assertNull(job.reads(Condition.PRINTING, 100, 153_000))
        assertEquals(Condition.STUCK, job.progress().condition)
        assertNull(job.reads(Condition.PRINTING, 101, 154_000))
        assertEquals("moves again", Condition.PRINTING, job.progress().condition)
        // Neither idle nor printing, and no error either.
        val other = PrinterStatus(2, 1, 0, 101)
        assertNull(job.status(other.condition, other, 160_000))
        assertEquals(Condition.PREPARING, job.progress().condition)
        assertNull(job.status(other.condition, other, 176_000))
        assertEquals(Condition.STUCK, job.progress().condition)
    }

    @Test fun cancelAfterTheLastPageSaysSo() {
        val job = JobTracker(1, 100)
        send(job, 1, 1, 10)
        job.cancel()
        job.allSent(20)
        assertTrue(job.progress().pageSent)
        assertNull(job.reads(Condition.READY, 101, 5_000))
        assertEquals(JobEnd.CANCELLED_TOO_LATE, job.reads(Condition.READY, 101, 9_000))
    }

    @Test fun onlyAPageThatHasBegunCanBePartPrinted() {
        val job = JobTracker(300, 100)
        var open = 0
        encodeJob(List(2) { noisy }, ColourMode.COLOUR, Quality.NORMAL).forEach {
            // The same chunks as in a longer job, where the shares are small.
            job.sent(JobChunk(it.bytes, it.sheet, it.fraction * 2 / 300, it.pageEnd), 1)
            if (job.progress().pageOpen) open++
        }
        assertEquals("every row of both pages, but not their starts and ends", 2 * 4125, open)
    }

    // Cancel on the wire

    private fun bytesWhenCancelledAfter(commands: Int, finishPage: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        var sent = 0
        encodeJob(listOf(noisy, noisy), ColourMode.COLOUR, Quality.NORMAL, cancelled = { sent >= commands }, finishPage = { finishPage })
            .forEach { out.write(it.bytes); sent++ }
        return out.toByteArray()
    }

    @Test fun cancelInsideAPageClosesPageAndJob() {
        val job = ParsedJob.parse(bytesWhenCancelledAfter(1_000))
        assertEquals(998, job.names.count { it == "dsnd" })
        assertEquals(listOf("endp", "endj"), job.names.takeLast(2))
        assertEquals(1, job.names.count { it == "sttp" })
    }

    @Test fun cancelBetweenPagesClosesTheJobOnly() {
        val page = 4125 + 2 // start, rows, end
        val job = ParsedJob.parse(bytesWhenCancelledAfter(1 + page))
        assertEquals(listOf("endp", "endj"), job.names.takeLast(2))
        assertEquals(1, job.names.count { it == "endp" })
    }

    @Test fun cancelAtTheEndOfThePageKeepsThePageWhole() {
        val job = ParsedJob.parse(bytesWhenCancelledAfter(1_000, finishPage = true))
        assertEquals(4125, job.names.count { it == "dsnd" })
        assertEquals(listOf("endp", "endj"), job.names.takeLast(2))
        assertEquals("the second page never starts", 1, job.names.count { it == "sttp" })
    }

    @Test fun cancelBeforeTheStartSendsNothing() = assertEquals(0, bytesWhenCancelledAfter(0).size)

    /** The printer stops reading, as it does without paper; the cancel must still end the job properly. */
    @Test fun cancelWhileThePrinterTakesNoData() = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
        val paper = CountDownLatch(1)
        val received = CompletableFuture.supplyAsync {
            server.accept().use { s ->
                val all = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var n = s.getInputStream().read(buffer)
                paper.await()
                while (n >= 0) { all.write(buffer, 0, n); n = s.getInputStream().read(buffer) }
                all.toByteArray()
            }
        }
        val cancelled = AtomicBoolean()
        val sent = AtomicInteger()
        val sending = CompletableFuture.runAsync {
            client(server.localPort).send(encodeJob(List(3) { noisy }, ColourMode.COLOUR, Quality.NORMAL, cancelled = cancelled::get)) {
                sent.addAndGet(it.bytes.size)
            }
        }
        var before = -1
        while (sent.get() != before) { before = sent.get(); Thread.sleep(300) }
        cancelled.set(true)
        Thread.sleep(200)
        assertFalse("still waiting for the printer", sending.isDone)
        paper.countDown()
        sending.get(10, TimeUnit.SECONDS)
        val job = ParsedJob.parse(received.get(10, TimeUnit.SECONDS))
        assertEquals(listOf("endp", "endj"), job.names.takeLast(2))
        assertEquals(1, job.names.count { it == "sttp" })
    }

    @Test fun abandonEndsABlockedSend() = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
        val client = client(server.localPort)
        val sending = CompletableFuture.supplyAsync {
            assertThrows(IOException::class.java) { client.send(encodeJob(List(3) { noisy }, ColourMode.COLOUR, Quality.NORMAL)) }
        }
        server.accept().use {
            Thread.sleep(700)
            assertFalse(sending.isDone)
            client.abandon()
            sending.get(5, TimeUnit.SECONDS)
        }
        Unit
    }

    private fun client(port: Int) =
        RawPrintClient(SocketFactory.getDefault(), InetAddress.getLoopbackAddress().hostAddress, port, 2_000, 200)
}
