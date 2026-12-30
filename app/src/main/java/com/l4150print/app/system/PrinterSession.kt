/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.system

import android.print.PrintAttributes
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import com.l4150print.app.PrintApp
import com.l4150print.app.R
import com.l4150print.app.print.PrintState
import com.l4150print.app.printer.SavedPrinter
import com.l4150print.core.escpr.PageLayout
import com.l4150print.core.status.Condition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/**
 * Offers the remembered printer, and only that one, to Android's print screen. Looking at the printer
 * happens in the background, so it is listed at once.
 */
class PrinterSession(private val service: PrintService) : PrinterDiscoverySession() {
    private val app = service.application as PrintApp
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private var listing: Job? = null
    private var tracking: Job? = null
    private var status = PrinterInfo.STATUS_IDLE

    override fun onStartPrinterDiscovery(priorityList: List<PrinterId>) {
        listing?.cancel()
        listing = scope.launch {
            // The settings decide the default colour.
            combine(app.printers.saved, app.settings.settings.map { it.mono }) { printer, mono -> printer to mono }
                .collect { (printer, mono) -> list(printer, mono) }
        }
    }

    override fun onStopPrinterDiscovery() {
        listing?.cancel()
    }

    override fun onValidatePrinters(printerIds: List<PrinterId>) = Unit

    override fun onStartPrinterStateTracking(printerId: PrinterId) {
        tracking?.cancel()
        tracking = scope.launch {
            // The reading is null until the printer has answered; it counts as ready until then.
            combine(app.controller.watch().onStart { emit(null) }, app.controller.state) { reading, state ->
                when {
                    state is PrintState.Printing -> PrinterInfo.STATUS_BUSY
                    reading?.condition == Condition.OFFLINE -> PrinterInfo.STATUS_UNAVAILABLE
                    reading?.condition == Condition.PRINTING -> PrinterInfo.STATUS_BUSY
                    else -> PrinterInfo.STATUS_IDLE
                }
            }.collect {
                status = it
                list(app.printers.saved.value, app.settings.settings.value.mono)
            }
        }
    }

    override fun onStopPrinterStateTracking(printerId: PrinterId) {
        tracking?.cancel()
        status = PrinterInfo.STATUS_IDLE
    }

    override fun onDestroy() = scope.cancel()

    private fun list(printer: SavedPrinter?, mono: Boolean) {
        if (isDestroyed) return
        val id = printer?.let { service.generatePrinterId(it.mac.ifEmpty { it.ip }) }
        val gone = printers.map { it.id }.filter { it != id }
        if (gone.isNotEmpty()) removePrinters(gone)
        if (printer == null || id == null) return
        val info = PrinterInfo.Builder(id, service.getString(R.string.system_printer_name), status)
            .setDescription(printer.ip)
            .setCapabilities(capabilities(id, mono))
            .build()
        addPrinters(listOf(info))
    }

    private fun capabilities(id: PrinterId, mono: Boolean): PrinterCapabilitiesInfo {
        val page = PageLayout.A4
        // Android counts margins in thousandths of an inch. Rounded up, so nothing lands outside them.
        fun mils(pixels: Int) = (pixels * 1000 + PageLayout.DPI - 1) / PageLayout.DPI
        return PrinterCapabilitiesInfo.Builder(id)
            .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
            .addResolution(PrintAttributes.Resolution("360", "360 dpi", PageLayout.DPI, PageLayout.DPI), true)
            .setColorModes(
                PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME,
                if (mono) PrintAttributes.COLOR_MODE_MONOCHROME else PrintAttributes.COLOR_MODE_COLOR,
            )
            .setMinMargins(
                PrintAttributes.Margins(
                    mils(page.leftMargin),
                    mils(page.topMargin),
                    mils(page.paperWidth - page.leftMargin - page.printWidth),
                    mils(page.paperHeight - page.topMargin - page.printHeight),
                ),
            )
            .build()
    }
}
