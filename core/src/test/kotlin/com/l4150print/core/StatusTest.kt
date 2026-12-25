package com.l4150print.core

import com.l4150print.core.status.Condition
import com.l4150print.core.status.PrinterStatus
import com.l4150print.core.status.Snmp
import com.l4150print.core.status.StatusClient
import com.l4150print.core.status.StatusTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import kotlin.random.Random

class StatusTest {
    /** The L4150's own answer on 25 December 2026: idle, no errors, 8872 pages. */
    private val idleReply = ("306202010004067075626c6963a255020106020100020100304a3010060b2b060102011903020105010201023010060b" +
        "2b060102011903050101010201033010060b2b060102011903050102010401003012060c2b060102012b0a0201040101410222a8")
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun status(device: Int, printer: Int, errors: Int) = PrinterStatus(device, printer, errors, null).condition

    @Test fun realReplyIsUnderstood() {
        val status = Snmp.parse(idleReply, idleReply.size, 6)?.let(PrinterStatus::from)
        assertEquals(PrinterStatus(2, 3, 0, 8872), status)
        assertEquals(Condition.READY, status?.condition)
    }

    /** The form of the L4150's answer to all six questions, with an invented MAC address. */
    private val fullReply = ("30819d02010004067075626c6963a2818f0201060201000201003081833021060b2b0601020119030201030104124550534f" +
        "4e204c34313530205365726965733014060a2b0601020102020106010406" + "02005e10ab0f" + "3010060b2b0601020119030201050102" +
        "01023010060b2b060102011903050101010201033010060b2b060102011903050102010401003012060c2b060102012b0a0201040101410222b3")
        .chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test fun nameAndMacAreRead() {
        val status = Snmp.parse(fullReply, fullReply.size, 6)?.let(PrinterStatus::from)
        assertEquals(PrinterStatus(2, 3, 0, 8883, "EPSON L4150 Series", "02:00:5E:10:AB:0F"), status)
        assertEquals(true, status?.isL4150)
    }

    @Test fun requestBytes() = assertEquals(
        "302b02010004067075626c6963a01e0202010502010002010030123010060c2b060102012b0a02010401010500",
        Snmp.request(0x105, listOf("1.3.6.1.2.1.43.10.2.1.4.1.1")).joinToString("") { "%02x".format(it) },
    )

    @Test fun answersToOtherQuestionsAreIgnored() = assertNull(Snmp.parse(idleReply, idleReply.size, 7))

    @Test fun brokenRepliesNeverCrash() {
        for (n in idleReply.indices) assertNull(Snmp.parse(idleReply, n, 6))
        val random = Random(1)
        repeat(20_000) {
            val reply = idleReply.copyOf()
            repeat(random.nextInt(1, 5)) { reply[random.nextInt(reply.size)] = random.nextInt().toByte() }
            Snmp.parse(reply, reply.size, 6)?.let(PrinterStatus::from)
        }
    }

    @Test fun conditionsFromTheTestResults() {
        assertEquals(Condition.READY, status(2, 3, 0))
        assertEquals(Condition.PRINTING, status(2, 4, 0))
        assertEquals(Condition.OUT_OF_PAPER, status(2, 1, 0x4200))
        assertEquals(Condition.OUT_OF_PAPER, status(5, 1, 0x4200))
    }

    @Test fun otherFlagsFollowTheStandard() {
        assertEquals(Condition.COVER_OPEN, status(5, 1, 0x0A00))
        assertEquals(Condition.PAPER_JAM, status(5, 1, 0x0600))
        assertEquals(Condition.OUT_OF_INK, status(5, 1, 0x1200))
        assertEquals(Condition.ATTENTION, status(5, 1, 0))
        assertEquals(Condition.PREPARING, status(2, 5, 0))
        assertEquals("low paper and low ink are only warnings", Condition.READY, status(3, 3, 0xA000))
    }

    @Test fun offlineOnlyAfterSeveralMisses() {
        val tracker = StatusTracker()
        val idle = PrinterStatus(2, 3, 0, 1)
        assertNull("unknown at first", tracker.add(null, 0))
        assertEquals(Condition.READY, tracker.add(idle, 1_000))
        for (t in 2_000L..9_000 step 1_000) assertEquals(Condition.READY, tracker.add(null, t))
        assertEquals(Condition.OFFLINE, tracker.add(null, 10_000))
        assertEquals(Condition.READY, tracker.add(idle, 11_000))
        assertEquals("long gaps alone are not enough", Condition.READY, tracker.add(null, 60_000).also { tracker.add(null, 90_000) })
    }

    @Test fun clientAsksOverUdpAndSkipsStrayPackets() = DatagramSocket(0, InetAddress.getLoopbackAddress()).use { server ->
        thread(isDaemon = true) {
            val packet = DatagramPacket(ByteArray(2048), 2048)
            server.receive(packet)
            val request = packet.data.copyOf(packet.length)
            // The request id is the first integer inside the request part.
            val at = request.indexOfFirst { it == 0xA0.toByte() } + 2
            val id = (request[at + 2].toInt() shl 8) or request[at + 3].toInt()
            server.send(DatagramPacket(byteArrayOf(1, 2, 3), 3, packet.socketAddress))
            val reply = idleReply.copyOf()
            reply[reply.indexOfFirst { it == 0xA2.toByte() } + 4] = id.toByte()
            server.send(DatagramPacket(reply, reply.size, packet.socketAddress))
        }
        assertEquals(8872L, StatusClient(InetAddress.getLoopbackAddress(), server.localPort, 3_000).ask()?.pageCount)
    }

    @Test fun noAnswerIsNull() = DatagramSocket(0, InetAddress.getLoopbackAddress()).use { silent ->
        assertNull(StatusClient(InetAddress.getLoopbackAddress(), silent.localPort, 100).ask())
    }
}
