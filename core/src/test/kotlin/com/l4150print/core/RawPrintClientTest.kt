/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core

import com.l4150print.core.escpr.JobChunk
import com.l4150print.core.net.PrinterUnreachableException
import com.l4150print.core.net.RawPrintClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

class RawPrintClientTest {
    private val local = InetAddress.getLoopbackAddress()
    private val job = List(500) { i -> JobChunk(ByteArray(700) { (i + it).toByte() }, 1, (i + 1) / 500f) }

    /** A fake printer that replies while receiving, reads slowly, and collects everything sent. */
    private fun ServerSocket.receive(delayMs: Long = 0): CompletableFuture<ByteArray> = CompletableFuture.supplyAsync {
        accept().use { s ->
            s.getOutputStream().write(ByteArray(300))
            val all = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val n = s.getInputStream().read(buffer)
                if (n < 0) break
                all.write(buffer, 0, n)
                if (delayMs > 0) Thread.sleep(delayMs)
            }
            all.toByteArray()
        }
    }

    @Test fun wholeJobArrivesInOrder() = ServerSocket(0, 1, local).use { server ->
        val received = server.receive(delayMs = 5)
        val progress = mutableListOf<Float>()
        client(server.localPort).send(job.asSequence()) { progress += it.fraction }
        val expected = job.map { it.bytes }.reduce(ByteArray::plus)
        assertArrayEquals(expected, received.get(10, TimeUnit.SECONDS))
        assertEquals(1f, progress.last())
        assertEquals(progress.sorted(), progress)
    }

    @Test fun connectionCheckSendsNothing() = ServerSocket(0, 1, local).use { server ->
        val received = server.receive()
        client(server.localPort).checkConnection()
        assertEquals(0, runCatching { received.get(5, TimeUnit.SECONDS).size }.getOrDefault(0))
    }

    @Test fun closedPortIsReportedAsUnreachable() {
        val port = ServerSocket(0, 1, local).use { it.localPort }
        assertThrows(PrinterUnreachableException::class.java) { client(port).send(job.asSequence()) }
    }

    private fun client(port: Int) =
        RawPrintClient(SocketFactory.getDefault(), local.hostAddress, port, connectTimeoutMs = 2_000, lingerMs = 200)
}
