/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.scan

import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/** Size and number of colour channels of a JPEG, read from its header. */
data class JpegInfo(val width: Int, val height: Int, val channels: Int) {
    companion object {
        /** Throws an [IOException] if this is not a complete JPEG header. */
        fun read(stream: InputStream): JpegInfo {
            val input = DataInputStream(stream)
            if (input.readUnsignedShort() != 0xFFD8) throw IOException("Not a JPEG")
            while (true) {
                if (input.readUnsignedByte() != 0xFF) throw IOException("Damaged JPEG")
                var marker = input.readUnsignedByte()
                while (marker == 0xFF) marker = input.readUnsignedByte()
                val length = input.readUnsignedShort() - 2
                // Start of frame, apart from the three markers in that range with another meaning.
                if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    input.readUnsignedByte() // bits per channel
                    val height = input.readUnsignedShort()
                    val width = input.readUnsignedShort()
                    val channels = input.readUnsignedByte()
                    if (width == 0 || height == 0) throw IOException("JPEG without a size")
                    return JpegInfo(width, height, channels)
                }
                if (marker == 0xDA || length < 0) throw IOException("Damaged JPEG")
                input.readFully(ByteArray(length))
            }
        }
    }
}

/**
 * Cuts off whatever follows the picture in [file]: the L4150 fills up its last block with left-over
 * bytes. Returns false if the picture has no end, so some of it is missing.
 */
fun trimJpeg(file: File): Boolean {
    val length = file.inputStream().buffered(64 * 1024).use(::jpegLength) ?: return false
    RandomAccessFile(file, "rw").use { it.setLength(length) }
    return true
}

/** The length up to and including the end marker, or null without one. Left-over bytes can hold another one. */
private fun jpegLength(stream: InputStream): Long? {
    var at = 0L
    fun next(): Int = stream.read().also { if (it >= 0) at++ else throw EOFException() }
    try {
        if (next() != 0xFF || next() != 0xD8) throw IOException("Not a JPEG")
        var inPicture = false
        while (true) {
            // Within the picture data, 0xFF is followed by 0 or a restart marker unless something else begins.
            var byte = next()
            if (byte != 0xFF) {
                if (inPicture) continue
                throw IOException("Damaged JPEG")
            }
            while (byte == 0xFF) byte = next()
            when (byte) {
                0, in 0xD0..0xD7 -> if (!inPicture) throw IOException("Damaged JPEG")
                0xD9 -> return at
                else -> {
                    repeat(next() * 256 + next() - 2) { next() }
                    inPicture = byte == 0xDA
                }
            }
        }
    } catch (_: EOFException) {
        return null
    }
}
