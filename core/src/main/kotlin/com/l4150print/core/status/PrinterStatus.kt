/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.status

import java.util.Locale

/** What the printer is doing, in the order in which problems matter. */
enum class Condition(val problem: Boolean = false) {
    READY, PRINTING,

    /** Neither idle nor printing, without an error: warming up, or "other". */
    PREPARING,
    PAPER_JAM(true), COVER_OPEN(true), OUT_OF_PAPER(true), OUT_OF_INK(true), ATTENTION(true),

    /** Nothing has moved for a while during a job, although the printer reports no error. */
    STUCK(true),
    OFFLINE(true),
}

/**
 * One answer from the printer. [pageCount] is the total it ever printed; blank pages are not counted.
 * [mac] tells this printer from any other, whatever its address is.
 */
data class PrinterStatus(
    val device: Int,
    val printer: Int,
    val errors: Int,
    val pageCount: Long?,
    val name: String? = null,
    val mac: String? = null,
) {
    val isL4150: Boolean get() = name?.contains("L4150") == true

    val condition: Condition
        // The flags come before the device status: 5 ("down") is also what a printer without paper reports.
        get() = when {
            errors and JAMMED != 0 -> Condition.PAPER_JAM
            errors and DOOR_OPEN != 0 -> Condition.COVER_OPEN
            errors and NO_PAPER != 0 -> Condition.OUT_OF_PAPER
            errors and NO_TONER != 0 -> Condition.OUT_OF_INK
            errors and OTHER_BLOCKING != 0 || device == DEVICE_DOWN -> Condition.ATTENTION
            printer == IDLE -> Condition.READY
            printer == PRINTING -> Condition.PRINTING
            else -> Condition.PREPARING
        }

    /** The raw values, for reporting states that have not been seen before. */
    val code: String get() = "%d-%d-%04X".format(Locale.ROOT, device, printer, errors)

    companion object {
        private const val DEVICE_DOWN = 5
        private const val IDLE = 3
        private const val PRINTING = 4

        // hrPrinterDetectedErrorState in RFC 2790: bit 0 is the highest bit of the first byte. Held
        // here as two bytes. Only NO_PAPER with OFFLINE has been seen on the L4150; the rest is untested.
        private const val NO_PAPER = 0x4000
        private const val NO_TONER = 0x1000
        private const val DOOR_OPEN = 0x0800
        private const val JAMMED = 0x0400
        private const val OFFLINE = 0x0200
        private const val SERVICE_REQUESTED = 0x0100
        private const val INPUT_TRAY_MISSING = 0x0080
        private const val OUTPUT_TRAY_MISSING = 0x0040
        private const val MARKER_SUPPLY_MISSING = 0x0020
        private const val OUTPUT_FULL = 0x0008
        private const val OTHER_BLOCKING = OFFLINE or SERVICE_REQUESTED or INPUT_TRAY_MISSING or
            OUTPUT_TRAY_MISSING or MARKER_SUPPLY_MISSING or OUTPUT_FULL

        private const val DEVICE_OID = "1.3.6.1.2.1.25.3.2.1.5.1"
        private const val PRINTER_OID = "1.3.6.1.2.1.25.3.5.1.1.1"
        private const val ERRORS_OID = "1.3.6.1.2.1.25.3.5.1.2.1"
        private const val COUNTER_OID = "1.3.6.1.2.1.43.10.2.1.4.1.1"
        private const val NAME_OID = "1.3.6.1.2.1.25.3.2.1.3.1"
        private const val MAC_OID = "1.3.6.1.2.1.2.2.1.6.1"
        val OIDS = listOf(DEVICE_OID, PRINTER_OID, ERRORS_OID, COUNTER_OID, NAME_OID, MAC_OID)

        fun from(values: Map<String, Snmp.Value>): PrinterStatus? {
            fun number(oid: String) = (values[oid] as? Snmp.Value.Number)?.value
            fun bytes(oid: String) = (values[oid] as? Snmp.Value.Bytes)?.value
            val errors = bytes(ERRORS_OID) ?: return null
            return PrinterStatus(
                device = number(DEVICE_OID)?.toInt() ?: return null,
                printer = number(PRINTER_OID)?.toInt() ?: return null,
                errors = (errors.getOrElse(0) { 0 }.toInt() and 0xFF shl 8) or (errors.getOrElse(1) { 0 }.toInt() and 0xFF),
                pageCount = number(COUNTER_OID),
                name = bytes(NAME_OID)?.toString(Charsets.ISO_8859_1)?.trim(),
                mac = bytes(MAC_OID)?.takeIf { it.size == 6 }?.joinToString(":") { "%02X".format(Locale.ROOT, it) },
            )
        }
    }
}
