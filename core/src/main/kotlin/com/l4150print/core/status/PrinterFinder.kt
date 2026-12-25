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
import java.net.SocketTimeoutException

class FoundPrinter(val address: String, val status: PrinterStatus)

/** Asks every address of the local network for its status and reports the ones that answer. Blocking. */
class PrinterFinder(
    private val port: Int = Snmp.PORT,
    private val roundMs: Long = 2_000,
    private val rounds: Int = 6,
    private val openSocket: () -> DatagramSocket = ::DatagramSocket,
) {
    /**
     * Asks in several rounds, since replies go missing and a resting printer can stay silent for some
     * seconds. [onFound] gets each printer once and returns whether to go on.
     */
    fun search(hosts: List<String>, onProgress: (Float) -> Unit = {}, onFound: (FoundPrinter) -> Boolean) {
        val question = Snmp.request(ID, PrinterStatus.OIDS)
        val waiting = hosts.toMutableSet()
        val reply = DatagramPacket(ByteArray(2048), 2048)
        val start = System.nanoTime()
        fun elapsed() = (System.nanoTime() - start) / 1_000_000L
        openSocket().use { socket ->
            for (round in 0 until rounds) {
                val batches = waiting.toList().chunked(BATCH).iterator()
                val end = (round + 1) * roundMs
                while (elapsed() < end) {
                    // Small batches: a phone's Wi-Fi drops packets that all come at once.
                    if (batches.hasNext()) batches.next().forEach { ask(socket, question, it) }
                    onProgress((elapsed().toFloat() / (rounds * roundMs)).coerceAtMost(1f))
                    val wait = if (batches.hasNext()) BATCH_MS else minOf(end - elapsed(), PROGRESS_MS)
                    if (wait <= 0) break
                    val until = elapsed() + wait
                    while (elapsed() < until) {
                        socket.soTimeout = (until - elapsed()).toInt().coerceAtLeast(1)
                        try {
                            reply.length = reply.data.size
                            socket.receive(reply)
                        } catch (_: SocketTimeoutException) {
                            break
                        } catch (_: IOException) {
                            continue // on Windows, an address without a listener reports here
                        }
                        val address = reply.address.hostAddress ?: continue
                        if (address !in waiting) continue
                        val status = Snmp.parse(reply.data, reply.length, ID)?.let(PrinterStatus::from) ?: continue
                        waiting -= address
                        if (!onFound(FoundPrinter(address, status))) return
                    }
                }
            }
        }
    }

    private fun ask(socket: DatagramSocket, question: ByteArray, host: String) = try {
        socket.send(DatagramPacket(question, question.size, InetAddress.getByName(host), port))
    } catch (_: IOException) {
        // Nobody at this address, or the queue is full. The next round asks again.
    }

    private companion object {
        const val ID = 0x1234
        const val BATCH = 16
        const val BATCH_MS = 30L
        const val PROGRESS_MS = 100L
    }
}

fun isIpv4(text: String): Boolean = text.split('.').let { parts ->
    parts.size == 4 && parts.all { p -> p.length in 1..3 && p.all { it in '0'..'9' } && p.toInt() <= 255 }
}

/**
 * All other addresses in the network of [own], or in the 510 nearest ones if it is larger than that:
 * home networks have 254, and asking tens of thousands would take too long.
 */
fun neighbours(own: String, prefix: Int): List<String> {
    val self = own.split('.').fold(0L) { all, part -> all shl 8 or part.toLong() }
    val size = 1L shl (32 - prefix.coerceIn(23, 32))
    val first = self / size * size
    return (first + 1 until first + size - 1).filter { it != self }
        .map { a -> listOf(24, 16, 8, 0).joinToString(".") { (a shr it and 0xFF).toString() } }
}
