/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.print

import androidx.annotation.StringRes
import com.l4150print.app.R
import com.l4150print.core.status.Condition

/** Short name of a condition. [Condition.PRINTING] is only shown for jobs from other devices. */
@get:StringRes
val Condition.title: Int
    get() = when (this) {
        Condition.READY -> R.string.state_ready
        Condition.PRINTING -> R.string.state_busy
        Condition.PREPARING -> R.string.state_preparing
        Condition.OUT_OF_PAPER -> R.string.state_no_paper
        Condition.PAPER_JAM -> R.string.state_jam
        Condition.COVER_OPEN -> R.string.state_cover
        Condition.OUT_OF_INK -> R.string.state_no_ink
        Condition.ATTENTION -> R.string.state_attention
        Condition.STUCK -> R.string.state_stuck
        Condition.OFFLINE -> R.string.state_offline
    }

/** What to do about a condition when none of our jobs is running. */
@get:StringRes
val Condition.explanation: Int
    get() = when (this) {
        Condition.READY, Condition.PREPARING -> R.string.state_ready
        Condition.PRINTING -> R.string.busy
        Condition.OUT_OF_PAPER -> R.string.no_paper
        Condition.PAPER_JAM -> R.string.jam
        Condition.COVER_OPEN -> R.string.cover
        Condition.OUT_OF_INK -> R.string.no_ink
        Condition.ATTENTION -> R.string.attention
        Condition.STUCK -> R.string.stuck
        Condition.OFFLINE -> R.string.offline
    }

/** The same during our own job, which the printer keeps and carries on with. */
@get:StringRes
val Condition.explanationInJob: Int
    get() = if (this == Condition.OUT_OF_PAPER) R.string.no_paper_job else explanation
