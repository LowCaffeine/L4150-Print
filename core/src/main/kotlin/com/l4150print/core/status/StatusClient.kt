/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.status

import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Asks the printer for its status over UDP. Prints nothing. Blocking: call it off the main thread. */
class StatusClient(
    private val host: InetAddress,
    private val port: Int = Snmp.PORT,
    private val timeoutMs: Int = 1_000,
    private val openSocket: () -> DatagramSocket = ::DatagramSocket,
) {
    private var id = 0

    /** One question; null if no usable answer came in time. */
    fun ask(): PrinterStatus? = try {
        openSocket().use { socket ->
            id = id % 0x7FFF + 1
            val question = Snmp.request(id, PrinterStatus.OIDS)
            socket.connect(host, port)
            socket.send(DatagramPacket(question, question.size))
            val reply = DatagramPacket(ByteArray(2048), 2048)
            val end = System.nanoTime() + timeoutMs * 1_000_000L
            var status: PrinterStatus? = null
            while (status == null) {
                val left = (end - System.nanoTime()) / 1_000_000L
                if (left <= 0) break
                socket.soTimeout = left.toInt()
                socket.receive(reply)
                status = Snmp.parse(reply.data, reply.length, id)?.let(PrinterStatus::from)
            }
            status
        }
    } catch (_: IOException) {
        null
    }
}

/**
 * Turns single answers into a steady picture. Replies go missing now and then, and a printer whose
 * Wi-Fi was resting stayed silent for about four seconds, so it counts as offline only after several
 * misses in a row over [offlineAfterMs].
 */
class StatusTracker(private val offlineAfterMs: Long = 8_000, private val offlineMisses: Int = 4) {
    var last: PrinterStatus? = null
        private set
    private var misses = 0
    private var firstMiss = 0L

    /** Null while it is still unknown. */
    var condition: Condition? = null
        private set

    fun add(answer: PrinterStatus?, nowMs: Long): Condition? {
        if (answer != null) {
            last = answer
            misses = 0
            condition = answer.condition
        } else {
            if (misses++ == 0) firstMiss = nowMs
            if (misses >= offlineMisses && nowMs - firstMiss >= offlineAfterMs) condition = Condition.OFFLINE
        }
        return condition
    }
}
