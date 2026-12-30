package com.l4150print.core

import com.l4150print.core.escpr.headCleaningJob
import com.l4150print.core.escpr.nozzleCheckJob
import com.l4150print.core.job.MaintenanceEnd
import com.l4150print.core.job.MaintenanceTracker
import com.l4150print.core.status.Condition
import com.l4150print.core.status.PrinterStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MaintenanceTest {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    private fun job(command: String) = "0000001b01" + "40454a4c20313238342e340a" + "40454a4c20202020200a" +
        "1b40" + "1b2852080000" + "52454d4f544531" + command + "02000000" + "1b000000" + "0c" +
        "1b40" + "1b2852080000" + "52454d4f544531" + "4a45010000" + "1b000000"

    @Test fun nozzleCheckBytes() = assertEquals(job("4e43"), hex(nozzleCheckJob()))

    @Test fun headCleaningBytes() = assertEquals(job("4348"), hex(headCleaningJob()))

    private val ready = PrinterStatus(2, 3, 0, 100)
    private val busy = PrinterStatus(2, 4, 0, 100)

    private fun MaintenanceTracker.at(seconds: Int, answer: PrinterStatus?, condition: Condition? = answer?.condition) =
        status(condition, answer, seconds * 1000L)

    @Test fun overOnceThePrinterRestsAfterBeingBusy() {
        val tracker = MaintenanceTracker(0, 100, 20_000)
        assertNull(tracker.at(1, ready))
        assertNull(tracker.at(3, busy))
        assertNull(tracker.at(30, ready))
        assertNull(tracker.at(34, null, Condition.READY))
        assertNull(tracker.at(37, ready))
        assertEquals(MaintenanceEnd.FINISHED, tracker.at(38, ready))
    }

    @Test fun aCountedPageIsBusyEnough() {
        val tracker = MaintenanceTracker(0, 99, 60_000)
        assertNull(tracker.at(1, ready))
        assertEquals(MaintenanceEnd.FINISHED, tracker.at(9, ready))
    }

    @Test fun aPrinterThatNeverGetsBusyGetsTheGraceTime() {
        val tracker = MaintenanceTracker(0, 100, 20_000)
        assertNull(tracker.at(1, ready))
        assertNull(tracker.at(19, ready))
        assertEquals(MaintenanceEnd.FINISHED, tracker.at(20, ready))
    }

    @Test fun silenceForLongIsGivenUp() {
        val tracker = MaintenanceTracker(0, 100, 20_000)
        assertNull(tracker.at(10, null, Condition.OFFLINE))
        assertNull(tracker.at(129, null, Condition.OFFLINE))
        assertEquals(MaintenanceEnd.LOST, tracker.at(130, null, Condition.OFFLINE))
    }

    @Test fun thereIsATimeLimit() {
        val tracker = MaintenanceTracker(0, 100, 20_000)
        assertNull(tracker.at(599, busy))
        assertEquals(MaintenanceEnd.TIMED_OUT, tracker.at(600, busy))
    }
}
