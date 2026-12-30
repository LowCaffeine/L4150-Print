/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.core.escpr

import java.io.ByteArrayOutputStream

/*
 * Source of the two commands: Gutenprint's escputil, src/escputil/escputil.c,
 * https://sourceforge.net/p/gimp-print/source/ci/master/tree/src/escputil/escputil.c (read in December 2026).
 *  - do_head_clean, line 2009: do_remote_cmd("CH", 2, 0, 0)
 *  - do_nozzle_check, lines 2024 and 2025: "NC" 2, 0, 0x10 and then "NC" 2, 0, 0 (after "VI", a query, line 2023)
 *  - do_print_cmd, line 478: both end with a form feed, "\f\033\000\033\000"
 *  - exit_packet_mode_old, line 273, and lines 286 to 287: newer printers get the packet mode exit first
 * A second source, https://github.com/Ircama/epson_escp2/blob/main/epson_escp2/epson_encode.py, sends
 * "NC" 0, 0 alone (check_nozzles), "CH" 0, 0 (clean_nozzles, all nozzles) and closes with "JE".
 *
 * Only the plain "NC" 0, 0 is sent here, so that a printer that knows both forms cannot print two sheets.
 * Neither command has been tried on the L4150 yet. tools/nozzle-check.ps1 sends the same bytes as
 * [nozzleCheckJob].
 */

/** Prints the nozzle check pattern on one sheet. */
fun nozzleCheckJob(): ByteArray = maintenanceJob("NC")

/** Cleans all nozzles of the print head. Uses ink. */
fun headCleaningJob(): ByteArray = maintenanceJob("CH")

/** One remote command in the same frame as a print job: see [EscprEncoder.startJob] and [EscprEncoder.endJob]. */
private fun maintenanceJob(name: String): ByteArray = with(EscprEncoder.Companion) {
    ByteArrayOutputStream().apply {
        write(EXIT_PACKET_MODE)
        write(INIT_PRINTER)
        write(ENTER_REMOTE_MODE)
        remote(name, 0, 0)
        write(EXIT_REMOTE_MODE)
        write(FORM_FEED)
        write(INIT_PRINTER)
        write(ENTER_REMOTE_MODE)
        remote("JE", 0)
        write(EXIT_REMOTE_MODE)
    }.toByteArray()
}

private const val FORM_FEED = 0x0C
