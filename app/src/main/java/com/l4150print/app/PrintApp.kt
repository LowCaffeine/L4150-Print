/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app

import android.app.Application
import com.l4150print.app.document.DocumentStore
import com.l4150print.app.print.PrintController
import com.l4150print.app.print.PrintService
import com.l4150print.app.print.PrintState
import com.l4150print.app.printer.PrinterStore
import com.l4150print.app.scan.PageReading
import com.l4150print.app.scan.ScanController
import com.l4150print.app.scan.ScanPictures
import com.l4150print.app.scan.ScanStore
import com.l4150print.ocr.textReader

class PrintApp : Application() {
    val settings by lazy { SettingsStore(this) }
    val printers by lazy { PrinterStore(this) }
    val documents: DocumentStore by lazy { DocumentStore(this) { controller.waitingFile } }
    val controller: PrintController by lazy { PrintController(this, printers, settings, documents) }
    val scans by lazy { ScanStore(this) }
    val scanPictures by lazy { ScanPictures() }
    val reading by lazy { PageReading(scans, settings, scanPictures, textReader(this)) }
    val scanner by lazy {
        ScanController(this, printers, settings, scans, scanPictures) { controller.state.value is PrintState.Printing }
    }

    override fun onCreate() {
        super.onCreate()
        PrintService.createChannels(this)
        // Card pictures of an ID scan that the end of the process left behind.
        IdScanViewModel.folder(this).deleteRecursively()
    }
}
