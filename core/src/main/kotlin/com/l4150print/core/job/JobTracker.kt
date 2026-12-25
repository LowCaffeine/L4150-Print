/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.job

import com.l4150print.core.escpr.JobChunk
import com.l4150print.core.escpr.PageEnd
import com.l4150print.core.status.Condition
import com.l4150print.core.status.PrinterStatus

/**
 * [condition] is null until the printer's status is known, and [code] holds the values behind it.
 * [percent] stays below 100 until the job is over.
 */
data class JobProgress(
    val sheet: Int,
    val sheets: Int,
    val percent: Int,
    val allSent: Boolean = false,

    /** The printer already has all of the page it is printing, so that page can no longer be stopped. */
    val pageSent: Boolean = false,

    /** A page has begun and the printer does not have all of it yet, so a cancel can leave it part-printed. */
    val pageOpen: Boolean = false,
    val condition: Condition? = null,
    val code: String? = null,
)

enum class JobEnd {
    FINISHED, CANCELLED,

    /** Cancelled when the printer already had every page, so all of them came out. */
    CANCELLED_TOO_LATE,

    /** The printer stopped answering, so nobody knows how much came out. */
    LOST,
}

/**
 * Follows a job on paper by combining what was sent with the printer's status and page counter.
 * [startCount] is the counter before the job, if known. Times are in milliseconds from any fixed point.
 */
class JobTracker(private val sheets: Int, private val startCount: Long?) {
    private val sentPages = mutableListOf<PageEnd>()
    private var sentShare = 0f
    private var sendingSheet = 1
    private var pagesBegun = 0
    private var lastSentAt = 0L
    private var allSentAt: Long? = null
    private var pageCount: Long? = startCount
    private var idleSince: Long? = null
    private var readySince: Long? = null
    private var offlineSince: Long? = null
    private var cancelling = false
    private var condition: Condition? = null
    private var percent = 0
    private var code: String? = null
    private var movedAt: Long? = null
    private var stuck = false
    private var uncounted = 0L
    private var problemSinceSheet = false

    @Synchronized
    fun sent(chunk: JobChunk, nowMs: Long) {
        sentShare = maxOf(sentShare, chunk.fraction)
        sendingSheet = chunk.sheet
        lastSentAt = nowMs
        movedAt = nowMs
        // A sheet counts as begun with its first row; before that nothing of it can come out.
        if (chunk.fraction * sheets > chunk.sheet - 1 + HAIR) pagesBegun = maxOf(pagesBegun, chunk.sheet)
        chunk.pageEnd?.let {
            sentPages += it
            problemSinceSheet = false
        }
    }

    /** Everything was sent and the connection is closed, either at the job's end or after a cancel. */
    @Synchronized
    fun allSent(nowMs: Long) {
        allSentAt = nowMs
        idleSince = null // only readings from now on say anything about the end
    }

    @Synchronized
    fun cancel() {
        cancelling = true
    }

    /**
     * Whether to send the next sheet; ask until it says yes. The printer takes in several pages within
     * seconds and then prints them whatever happens, so each sheet waits until the counter shows the one
     * before it on paper.
     *
     * The counter can miss a page: one that jammed on the L4150 was never counted. So the job also goes
     * on when the printer rests, or when nothing has moved for long, and the missing page is remembered.
     */
    @Synchronized
    fun mayStartSheet(nowMs: Long): Boolean {
        val counted = counted() ?: return true
        val missing = sentPages.count { it == PageEnd.PRINTED } - counted
        if (missing <= 0 || condition == Condition.OFFLINE) return true
        val rests = readySince?.let { nowMs - maxOf(it, lastSentAt) >= REST_MS } == true
        val patience = if (problemSinceSheet) AFTER_PROBLEM_MS else STUCK_PRINTING_MS
        val still = condition == Condition.PRINTING && nowMs - (movedAt ?: nowMs) >= patience
        if (!rests && !still) return false
        uncounted += missing
        return true
    }

    /** Takes in a status reading, with [answer] null if there was no reply. Returns how the job ended, if it did. */
    @Synchronized
    fun status(condition: Condition?, answer: PrinterStatus?, nowMs: Long): JobEnd? {
        val countBefore = pageCount
        answer?.pageCount?.let { pageCount = maxOf(it, pageCount ?: it) }
        // Any news counts as movement: data taken, a page out, or another state.
        if (condition != this.condition || pageCount != countBefore) movedAt = nowMs
        this.condition = condition
        if (condition?.problem == true) problemSinceSheet = true
        answer?.let { code = it.code }
        val still = nowMs - (movedAt ?: nowMs)
        stuck = when (condition) {
            Condition.PRINTING -> still >= STUCK_PRINTING_MS
            Condition.PREPARING -> still >= STUCK_PREPARING_MS
            else -> false
        }

        if (condition == Condition.OFFLINE) {
            val since = offlineSince ?: nowMs.also { offlineSince = it }
            if (nowMs - maxOf(since, lastSentAt) >= GIVE_UP_MS) return JobEnd.LOST
        } else {
            offlineSince = null
        }

        if (condition != Condition.READY) readySince = null else if (answer != null && readySince == null) readySince = nowMs

        val sentAt = allSentAt ?: return null
        if (condition != Condition.READY) idleSince = null
        if (condition != Condition.READY || answer == null) return null
        val since = idleSince ?: nowMs.also { idleSince = it }
        val over = when {
            cancelling -> nowMs - since >= CANCEL_SETTLE_MS
            // Blank pages are not counted, and the counter may be missing: then a steady idle has to do.
            else -> (allCounted() && nowMs > sentAt) || nowMs - since >= SETTLE_MS
        }
        return when {
            !over -> null
            !cancelling -> JobEnd.FINISHED
            sentPages.size == sheets -> JobEnd.CANCELLED_TOO_LATE
            else -> JobEnd.CANCELLED
        }
    }

    @Synchronized
    fun progress(): JobProgress {
        val done = sheetsDone()
        val share = if (done == null) sentShare else {
            // Data runs ahead of the paper, so a page that was sent completely is not yet a finished page.
            val within = (sentShare * sheets - done).coerceIn(0f, 1f) * WITHIN_PAGE
            (done + within) / sheets
        }
        percent = maxOf(percent, (share * 100).toInt()).coerceAtMost(99)
        val sheet = if (done == null) sendingSheet else (done + 1).coerceAtMost(sheets)
        return JobProgress(sheet, sheets, percent, allSentAt != null, sentPages.size >= sheet, pagesBegun > sentPages.size, if (stuck) Condition.STUCK else condition, code)
    }

    /** Whether the printer counted fewer pages than were sent with something on them, as after a jam. */
    @Synchronized
    fun pagesMissing(): Boolean {
        val counted = counted() ?: return false
        return uncounted > 0 || counted < sentPages.count { it == PageEnd.PRINTED }
    }

    private fun counted(): Long? = startCount?.let { start -> pageCount?.minus(start)?.plus(uncounted) }

    private fun allCounted(): Boolean {
        val expected = sentPages.count { it == PageEnd.PRINTED }
        return expected == sheets && (counted() ?: -1) >= expected
    }

    /** How many sheets are on paper, or null without a counter. Blank sheets count as soon as they are next. */
    private fun sheetsDone(): Int? {
        var left = counted() ?: return null
        var done = 0
        for (page in sentPages) {
            if (page == PageEnd.PRINTED && left-- <= 0) break
            done++
        }
        return done
    }

    private companion object {
        const val WITHIN_PAGE = 0.95f
        const val HAIR = 1e-4f // less than one row, more than rounding
        const val SETTLE_MS = 8_000L
        const val REST_MS = 6_000L
        const val CANCEL_SETTLE_MS = 4_000L
        const val GIVE_UP_MS = 120_000L

        /** Longer than a full page should take, since the printer reports nothing within a page. */
        const val STUCK_PRINTING_MS = 150_000L
        const val AFTER_PROBLEM_MS = 45_000L
        const val STUCK_PREPARING_MS = 15_000L
    }
}
