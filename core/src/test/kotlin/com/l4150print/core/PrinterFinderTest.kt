package com.l4150print.core

import com.l4150print.core.status.PrinterFinder
import com.l4150print.core.status.isIpv4
import com.l4150print.core.status.neighbours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread

class PrinterFinderTest {
    @Test fun neighboursOfAHomeNetwork() {
        val hosts = neighbours("192.168.1.40", 24)
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertFalse("192.168.1.40" in hosts)
    }

    @Test fun largeAndTinyNetworks() {
        assertEquals(509, neighbours("10.1.7.9", 8).size)
        assertTrue("10.1.6.1" in neighbours("10.1.7.9", 8))
        assertEquals(listOf("10.0.0.2"), neighbours("10.0.0.1", 30))
        assertEquals(emptyList<String>(), neighbours("10.0.0.1", 32))
        assertEquals("223.255.255.1", neighbours("223.255.255.9", 24).first())
    }

    @Test fun addresses() {
        for (good in listOf("192.168.1.20", "10.0.0.1")) assertTrue(good, isIpv4(good))
        for (bad in listOf("", "192.168.1", "192.168.1.256", "192.168.1.1.1", "printer", "1..2.3", "1.2.3.-4")) assertFalse(bad, isIpv4(bad))
    }

    /** Two printers among silent addresses. One loses the first question, as the L4150 does after a rest. */
    @Test fun findsPrintersThatAnswerLate() {
        val port = DatagramSocket(0, InetAddress.getByName("127.0.0.7")).use { it.localPort }
        val sockets = listOf("127.0.0.7" to 0, "127.0.0.9" to 1).map { (host, skip) ->
            DatagramSocket(port, InetAddress.getByName(host)).also { socket ->
                thread(isDaemon = true) {
                    var seen = 0
                    val packet = DatagramPacket(ByteArray(2048), 2048)
                    try {
                        while (true) {
                            packet.length = 2048
                            socket.receive(packet)
                            if (seen++ < skip) continue
                            val answer = answer(packet.data, packet.length)
                            socket.send(DatagramPacket(answer, answer.size, packet.address, packet.port))
                        }
                    } catch (_: java.io.IOException) {
                        // closed
                    }
                }
            }
        }
        val found = mutableListOf<String>()
        PrinterFinder(port, roundMs = 300, rounds = 3).search((2..20).map { "127.0.0.$it" }) { found += it.address; true }
        assertEquals(listOf("127.0.0.7", "127.0.0.9"), found.sorted())
        found.clear()
        PrinterFinder(port, roundMs = 300, rounds = 3).search((2..20).map { "127.0.0.$it" }) { found += it.address; false }
        assertEquals("stops when told to", 1, found.size)
        sockets.forEach { it.close() }
    }

    /** Turns a question into a reply with a number for every value, except bytes for the error flags. */
    private fun answer(question: ByteArray, length: Int): ByteArray {
        val hex = question.copyOf(length).joinToString("") { "%02x".format(it) }
        val oids = Regex("30..(06(..)(?:..)*?)0500").findAll(hex).map { it.groupValues[1] }.toList()
        fun wrap(tag: String, value: String): String {
            val n = value.length / 2
            return tag + (if (n < 128) "%02x".format(n) else "82%04x".format(n)) + value
        }
        val bindings = oids.joinToString("") { wrap("30", it + if (it.endsWith("190305010201")) "040100" else "020103") }
        val pdu = wrap("a2", "02021234" + "020100" + "020100" + wrap("30", bindings))
        return wrap("30", "020100" + "04067075626c6963" + pdu).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}
