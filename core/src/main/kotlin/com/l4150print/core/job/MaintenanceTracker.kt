/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.job

import com.l4150print.core.status.Condition
import com.l4150print.core.status.PrinterStatus

enum class MaintenanceEnd {
    FINISHED,

    /** The printer stopped answering, so nobody knows whether it finished. */
    LOST,

    /** It is still not at rest after a very long time. */
    TIMED_OUT,
}

/**
 * Follows a nozzle check or head cleaning. The printer only reports whether it is busy, so the task is
 * over once it has been busy and then rests. [graceMs] is how long it may take to become busy at all;
 * after that a printer that stayed at rest counts as done. Times are in milliseconds from any fixed point.
 */
class MaintenanceTracker(private val sentAt: Long, private val startCount: Long?, private val graceMs: Long) {
    private var busySeen = false
    private var readySince: Long? = null
    private var offlineSince: Long? = null

    /** Takes in a status reading, with [answer] null if there was no reply. Returns how the task ended, if it did. */
    fun status(condition: Condition?, answer: PrinterStatus?, nowMs: Long): MaintenanceEnd? {
        if (condition == Condition.OFFLINE) {
            val since = offlineSince ?: nowMs.also { offlineSince = it }
            if (nowMs - since >= GIVE_UP_MS) return MaintenanceEnd.LOST
        } else {
            offlineSince = null
        }
        if (nowMs - sentAt >= LIMIT_MS) return MaintenanceEnd.TIMED_OUT
        if (answer == null) return null // a lost reply says nothing either way

        val count = answer.pageCount
        if (startCount != null && count != null && count > startCount) busySeen = true
        if (answer.condition != Condition.READY) {
            busySeen = true
            readySince = null
            return null
        }
        val since = readySince ?: nowMs.also { readySince = it }
        val over = if (busySeen) nowMs - since >= SETTLE_MS else nowMs - sentAt >= graceMs
        return if (over) MaintenanceEnd.FINISHED else null
    }

    private companion object {
        const val SETTLE_MS = 8_000L
        const val GIVE_UP_MS = 120_000L
        const val LIMIT_MS = 600_000L
    }
}
