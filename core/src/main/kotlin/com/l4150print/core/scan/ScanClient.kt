/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.scan

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.SocketFactory

const val SCAN_PORT = 1865

/** What the scanner sends. It has a 1-bit mode too, but that one cannot be sent as JPEG. */
enum class ScanMode(internal val code: String) { COLOUR("C024"), GREY("M008") }

/**
 * A part of the glass, in pixels at [dpi], starting [x] and [y] from the scanner's origin. The width is a
 * multiple of 8, as in the tested scripts.
 */
data class ScanArea(val dpi: Int, val width: Int, val height: Int, val x: Int = 0, val y: Int = 0) {
    companion object {
        fun a4(dpi: Int) = ScanArea(dpi, (8.27 * dpi / 8).toInt() * 8, (11.69 * dpi).toInt())
    }
}

/** No connection, so nothing was scanned. */
class ScannerUnreachableException(cause: IOException) : IOException("No connection to the scanner", cause)

/** In use by another device or a print, or still moving back after the last scan. [answer] is for the tests. */
class ScannerBusyException(val answer: String) : IOException("The scanner is in use: $answer")

/** The scan was stopped with a button on the printer. */
class ScanStoppedException : IOException("Stopped at the printer")

/** The scanner answered with something other than success. [reply] is what it said. */
class ScannerException(val reply: String) : IOException("The scanner answered: $reply")

/**
 * Scans the glass over the network with ESC/I-2, the scanner's own language. Written from what the
 * user's scripts proved on the L4150; no code of the SANE driver they follow is used here. Blocking.
 */
class ScanClient(
    private val sockets: SocketFactory,
    private val host: String,
    private val port: Int = SCAN_PORT,
    private val connectTimeoutMs: Int = 5_000,
    private val answerTimeoutMs: Int = 15_000,
    private val scanTimeoutMs: Int = 60_000,
    private val pauseMs: Long = 100,
) {
    /**
     * Scans one page and writes it as JPEG to [out]. Returns false if [cancelled] said yes meanwhile;
     * the scanner is then stopped and released properly. [onReceived] gets the number of bytes so far.
     */
    fun scan(
        area: ScanArea,
        mode: ScanMode,
        out: OutputStream,
        cancelled: () -> Boolean = { false },
        onReceived: (Long) -> Unit = {},
    ): Boolean = connect().use { socket ->
        val link = Link(socket)
        socket.soTimeout = answerTimeoutMs
        link.readPacket() // greeting
        link.sendPacket(LOCK, LOCK_BODY)
        link.readPacket().firstOrNull().let { if (it != ACK) throw ScannerBusyException("not reserved, $it") }
        var scanning = false
        try {
            link.exchange(SCAN_MODE, 1).firstOrNull().let { if (it != ACK) throw ScannerBusyException("no scan mode, $it") }
            if (cancelled()) return false
            link.settings(settings(area, mode))
            link.command("TRDT")
            scanning = true
            socket.soTimeout = scanTimeoutMs // the lamp may have to warm up first
            return link.receive(out, cancelled, onReceived).also { scanning = !it }
        } catch (e: ScanStoppedException) {
            scanning = false
            throw e
        } finally {
            // Whatever happened, the scanner must not stay reserved. If it is gone, there is nothing to release.
            try {
                socket.soTimeout = answerTimeoutMs
                if (scanning) link.command("CAN ")
                link.command("FIN ")
            } catch (_: IOException) {
            }
            try {
                link.sendPacket(UNLOCK, ByteArray(0))
                socket.soTimeout = LINGER_MS
                link.readPacket()
            } catch (_: IOException) {
            }
        }
    }

    /** Fetches the page until its end. Returns false if it was cancelled before that. */
    private fun Link.receive(out: OutputStream, cancelled: () -> Boolean, onReceived: (Long) -> Unit): Boolean {
        var received = 0L
        var lastData = System.nanoTime()
        while (true) {
            if (cancelled()) return false
            val reply = command("IMG ")
            out.write(reply.data)
            received += reply.data.size
            if (reply.data.isNotEmpty()) lastData = System.nanoTime()
            onReceived(received)
            when {
                reply.has("err") -> throw ScannerException(reply.head)
                reply.has("atnCAN") -> throw ScanStoppedException()
                reply.has("pen") -> return true
                (System.nanoTime() - lastData) / 1_000_000 > scanTimeoutMs -> throw ScannerException("no more data")
                reply.data.isEmpty() -> Thread.sleep(pauseMs)
            }
        }
    }

    private fun connect(): Socket {
        val socket = sockets.createSocket()
        try {
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            return socket
        } catch (e: IOException) {
            socket.close()
            throw ScannerUnreachableException(e)
        }
    }

    /** A 64-byte answer and the data it announced. */
    private class Reply(val head: String, val data: ByteArray) {
        fun has(token: String) = "#$token" in head
    }

    private class Link(socket: Socket) {
        private val input = socket.getInputStream()
        private val output = socket.getOutputStream()

        /** "IS", type, header length, size of the body, two spare bytes, then the body. */
        fun sendPacket(type: Int, body: ByteArray) {
            output.write(
                byteArrayOf('I'.code.toByte(), 'S'.code.toByte(), (type shr 8).toByte(), type.toByte(), 0, HEADER.toByte()) +
                    bigEndian(body.size) + byteArrayOf(0, 0) + body,
            )
            output.flush()
        }

        fun readPacket(): ByteArray {
            val header = input.readFully(HEADER)
            if (header[0] != 'I'.code.toByte() || header[1] != 'S'.code.toByte()) throw ScannerException("no packet")
            val size = (6..9).fold(0L) { sum, i -> sum * 256 + (header[i].toInt() and 255) }
            if (size > MAX_BLOCK) throw ScannerException("a block of $size bytes")
            return input.readFully(size.toInt())
        }

        /** Hands [data] to the scanner itself. [reply] is the length of the answer to wait for. */
        fun exchange(data: ByteArray, reply: Int): ByteArray {
            sendPacket(PASS_ON, bigEndian(data.size) + bigEndian(reply) + data)
            return readPacket()
        }

        fun command(name: String): Reply {
            val head = exchange("${name}x0000000".toByteArray(Charsets.US_ASCII), HEAD)
            return answer(name, head)
        }

        /** Settings go in two steps: their length first, then the settings. */
        fun settings(text: String) {
            val bytes = text.toByteArray(Charsets.US_ASCII)
            exchange("PARAx%07X".format(java.util.Locale.ROOT, bytes.size).toByteArray(Charsets.US_ASCII), 0)
            val reply = answer("PARA", exchange(bytes, HEAD))
            if (!reply.has("parOK")) throw ScannerException(reply.head)
        }

        private fun answer(name: String, bytes: ByteArray): Reply {
            val head = String(bytes, Charsets.ISO_8859_1).trimEnd('\u0000', ' ')
            if ("#nrdBUSY" in head) throw ScannerBusyException(head)
            if (!head.startsWith(name) || "FAIL" in head) throw ScannerException(head)
            val size = head.takeIf { it.length >= 12 }?.substring(5, 12)?.toIntOrNull(16) ?: throw ScannerException(head)
            if (size > MAX_BLOCK) throw ScannerException(head)
            return Reply(head, if (size == 0) ByteArray(0) else exchange(ByteArray(0), size))
        }
    }

    companion object {
        /** The settings the tests used. The three gamma, quality and block size values are fixed there too. */
        internal fun settings(area: ScanArea, mode: ScanMode) = with(area) {
            "#FB #COL${mode.code}#FMTJPG #JPGd090#GMMUG18" +
                "#RSMd%03d#RSSd%03d#BSZi1048576#ACQi%07di%07di%07di%07d".format(java.util.Locale.ROOT, dpi, dpi, x, y, width, height)
        }

        private const val HEADER = 12
        private const val HEAD = 64
        private const val PASS_ON = 0x2000
        private const val LOCK = 0x2100
        private const val UNLOCK = 0x2101
        private const val ACK: Byte = 6
        private const val MAX_BLOCK = 16L * 1024 * 1024
        private const val LINGER_MS = 1_000
        private val LOCK_BODY = byteArrayOf(1, 160.toByte(), 4, 0, 0, 1, 44) // the last two are 300 seconds
        private val SCAN_MODE = byteArrayOf(28, 88)

        private fun bigEndian(value: Int) = ByteArray(4) { (value ushr (24 - 8 * it)).toByte() }

        private fun InputStream.readFully(size: Int): ByteArray {
            val buffer = ByteArray(size)
            var n = 0
            while (n < size) {
                val read = read(buffer, n, size - n)
                if (read < 0) throw EOFException("The scanner closed the connection")
                n += read
            }
            return buffer
        }
    }
}
