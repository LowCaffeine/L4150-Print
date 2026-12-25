/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.status

import java.io.ByteArrayOutputStream

/** The little of SNMP v1 this app needs: asking for values by their OID. */
object Snmp {
    const val PORT = 161
    private const val INTEGER = 0x02
    private const val OCTETS = 0x04
    private const val NULL = 0x05
    private const val OID = 0x06
    private const val SEQUENCE = 0x30
    private const val GET_REQUEST = 0xA0
    private const val GET_RESPONSE = 0xA2
    private val NUMBERS = setOf(INTEGER, 0x41, 0x42, 0x43) // integer, counter, gauge, time ticks

    sealed interface Value {
        data class Number(val value: Long) : Value
        class Bytes(val value: ByteArray) : Value
        data object Other : Value
    }

    fun request(id: Int, oids: List<String>, community: String = "public"): ByteArray {
        require(id in 0..0x7FFF)
        val bindings = oids.map { tlv(SEQUENCE, tlv(OID, encodeOid(it)) + tlv(NULL, byteArrayOf())) }
        val pdu = tlv(
            GET_REQUEST,
            tlv(INTEGER, byteArrayOf((id shr 8).toByte(), id.toByte())) + ZERO + ZERO +
                tlv(SEQUENCE, bindings.fold(byteArrayOf(), ByteArray::plus)),
        )
        return tlv(SEQUENCE, ZERO + tlv(OCTETS, community.toByteArray(Charsets.US_ASCII)) + pdu)
    }

    /** The values by OID, or null if this is not a complete, successful reply to request [id]. */
    fun parse(reply: ByteArray, length: Int, id: Int): Map<String, Value>? = try {
        val message = Reader(reply, 0, length).next(SEQUENCE)
        message.next(INTEGER) // version
        message.next(OCTETS) // community
        val pdu = message.next(GET_RESPONSE)
        val sameId = pdu.next(INTEGER).number() == id.toLong()
        val noError = pdu.next(INTEGER).number() == 0L
        pdu.next(INTEGER) // error index
        val bindings = pdu.next(SEQUENCE)
        if (!sameId || !noError) null else buildMap {
            while (bindings.hasNext()) {
                val binding = bindings.next(SEQUENCE)
                val oid = binding.next(OID).oid()
                val value = binding.next()
                put(
                    oid,
                    when (value.tag) {
                        in NUMBERS -> Value.Number(value.number())
                        OCTETS -> Value.Bytes(value.bytes())
                        else -> Value.Other
                    },
                )
            }
        }
    } catch (_: MalformedReply) {
        null
    }

    private class MalformedReply : Exception()

    /** Walks over the items in [from, end). Every read is checked, since the reply comes from the network. */
    private class Reader(private val data: ByteArray, private var at: Int, private val end: Int, val tag: Int = 0) {
        fun hasNext() = at < end

        fun next(expected: Int? = null): Reader {
            val tag = byte()
            if (expected != null && tag != expected) throw MalformedReply()
            var size = byte()
            if (size and 0x80 != 0) {
                val count = size and 0x7F
                if (count !in 1..3) throw MalformedReply()
                size = 0
                repeat(count) { size = size shl 8 or byte() }
            }
            if (size > end - at) throw MalformedReply()
            val item = Reader(data, at, at + size, tag)
            at += size
            return item
        }

        fun bytes(): ByteArray = data.copyOfRange(at, end)

        fun number(): Long {
            if (end - at !in 1..8) throw MalformedReply()
            // Counters are unsigned, everything else has a sign bit.
            var value = if (tag == INTEGER && data[at] < 0) -1L else 0L
            for (i in at until end) value = value shl 8 or (data[i].toLong() and 0xFF)
            return value
        }

        fun oid(): String {
            if (!hasNext()) throw MalformedReply()
            val first = byte()
            val out = StringBuilder("${first / 40}.${first % 40}")
            while (hasNext()) {
                var part = 0L
                do {
                    val b = byte()
                    part = part shl 7 or (b and 0x7F).toLong()
                } while (b and 0x80 != 0)
                out.append('.').append(part)
            }
            return out.toString()
        }

        private fun byte(): Int {
            if (at >= end) throw MalformedReply()
            return data[at++].toInt() and 0xFF
        }
    }

    private val ZERO = tlv(INTEGER, byteArrayOf(0))

    private fun tlv(tag: Int, value: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        write(tag)
        if (value.size >= 0x80) {
            write(0x82)
            write(value.size shr 8)
        }
        write(value.size)
        write(value)
    }.toByteArray()

    private fun encodeOid(oid: String): ByteArray {
        val parts = oid.split('.').map { it.toInt() }
        val out = mutableListOf((40 * parts[0] + parts[1]).toByte())
        for (part in parts.drop(2)) {
            var rest = part shr 7
            val bytes = mutableListOf((part and 0x7F).toByte())
            while (rest > 0) {
                bytes.add(0, (rest and 0x7F or 0x80).toByte())
                rest = rest shr 7
            }
            out += bytes
        }
        return out.toByteArray()
    }
}
