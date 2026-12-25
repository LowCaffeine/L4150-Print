/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.net

import com.l4150print.core.escpr.JobChunk
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import javax.net.SocketFactory

const val RAW_PRINT_PORT = 9100

class PrinterUnreachableException(cause: IOException) : IOException("No connection to the printer", cause)

/** Raw printing over TCP. [sockets] decides which network is used. Blocking: call it off the main thread. */
class RawPrintClient(
    private val sockets: SocketFactory,
    private val host: String,
    private val port: Int = RAW_PRINT_PORT,
    private val connectTimeoutMs: Int = 5_000,
    private val lingerMs: Int = 2_000,
) {
    /** Opens and closes a connection without sending anything. */
    fun checkConnection() = connect().close()

    @Volatile private var open: Socket? = null

    /**
     * Drops the connection of a running [send], which then fails. Only for a printer that is gone:
     * a printer that is still there would be left with half a command.
     */
    fun abandon() {
        open?.close()
    }

    /**
     * Sends the whole job, one command at a time. Waits as long as the printer needs, for example for
     * paper. Returning means it was sent, not that it is on paper.
     */
    fun send(job: Sequence<JobChunk>, onSent: (JobChunk) -> Unit = {}) {
        connect().use { socket ->
            open = socket
            val out = socket.getOutputStream()
            for (chunk in job) {
                out.write(chunk.bytes)
                onSent(chunk)
            }
            out.flush()
            drain(socket)
        }
    }

    private fun connect(): Socket {
        val socket = sockets.createSocket()
        try {
            socket.sendBufferSize = SEND_BUFFER
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            return socket
        } catch (e: IOException) {
            socket.close()
            throw PrinterUnreachableException(e)
        }
    }

    /**
     * Waits a moment before closing, as the tested scripts did, and reads whatever the printer
     * replied. Closing with unread replies would reset the connection and could lose the job's end.
     */
    private fun drain(socket: Socket) {
        val end = System.nanoTime() + lingerMs * 1_000_000L
        val buffer = ByteArray(1024)
        while (true) {
            val left = (end - System.nanoTime()) / 1_000_000L
            if (left <= 0) return
            socket.soTimeout = left.toInt()
            try {
                if (socket.getInputStream().read(buffer) < 0) return
            } catch (_: SocketTimeoutException) {
                return
            }
        }
    }

    private companion object {
        const val SEND_BUFFER = 8 * 1024 // small, so little is queued on the phone
    }
}
