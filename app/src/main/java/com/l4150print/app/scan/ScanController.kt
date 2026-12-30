/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.scan

import android.app.Application
import android.net.Network
import android.os.SystemClock
import androidx.annotation.StringRes
import com.l4150print.app.R
import com.l4150print.app.ScanColour
import com.l4150print.app.SettingsStore
import com.l4150print.app.print.awake
import com.l4150print.app.print.onLocalNetwork
import com.l4150print.app.printer.PrinterStore
import com.l4150print.core.scan.CardScan
import com.l4150print.core.scan.JpegInfo
import com.l4150print.core.scan.PageColour
import com.l4150print.core.scan.ScanArea
import com.l4150print.core.scan.ScanClient
import com.l4150print.core.scan.ScanMode
import com.l4150print.core.scan.ScanStoppedException
import com.l4150print.core.scan.ScannerBusyException
import com.l4150print.core.scan.ScannerException
import com.l4150print.core.scan.ScannerUnreachableException
import com.l4150print.core.scan.trimJpeg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID

sealed interface ScanState {
    data object Idle : ScanState

    /**
     * [page] counts from 1. [replaces] is the id of the page that is being scanned again. [card] is set for one
     * side of an ID card, which is not one of the pages.
     */
    data class Scanning(
        val page: Int,
        val replaces: String?,
        val slow: Boolean,
        val receiving: Boolean = false,
        val cancelling: Boolean = false,
        val card: Boolean = false,
    ) : ScanState

    /** The pages scanned before are still there. [detail] is what the scanner said. */
    data class Failed(@param:StringRes val message: Int, val detail: String? = null) : ScanState
}

/** Scans one page at a time into the [store]. Lives as long as the app's process, which [ScanService] keeps alive meanwhile. */
class ScanController(
    private val app: Application,
    private val printers: PrinterStore,
    private val settings: SettingsStore,
    private val store: ScanStore,
    private val pictures: ScanPictures,
    private val printing: () -> Boolean,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    val state = _state.asStateFlow()

    val busy get() = _state.value is ScanState.Scanning
    private val cancelled get() = (_state.value as? ScanState.Scanning)?.cancelling == true

    /** Scans what is on the glass, as a new page or in the place of the page called [replaces]. */
    @Synchronized
    fun scan(replaces: String? = null) {
        if (!mayScan()) return
        val pages = store.pages.value
        val number = pages.indexOfFirst { it.id == replaces }.takeIf { it >= 0 } ?: pages.size
        val chosen = settings.settings.value
        start(ScanState.Scanning(number + 1, replaces, chosen.slowScan), store::newFile) { network, file ->
            run(network, file, chosen.scanDpi, chosen.scanColour, replaces)
        }
    }

    /**
     * Scans one side of an ID card into [file], in colour. It does not become a page. [onScanned] is called in
     * the background once the picture is complete; otherwise the file is deleted.
     */
    @Synchronized
    fun scanCard(file: File, onScanned: () -> Unit) {
        if (!mayScan()) return
        start(ScanState.Scanning(1, replaces = null, slow = false, card = true), { file }) { network, _ ->
            if (!receive(network, file, CardScan.area, ScanMode.COLOUR)) return@start false
            if (!trimJpeg(file)) throw ScannerException("incomplete picture")
            onScanned()
            true
        }
    }

    private fun mayScan(): Boolean {
        if (busy) return false
        if (!printing()) return true
        _state.value = ScanState.Failed(R.string.scan_while_printing)
        return false
    }

    /** Runs [action] in the background. It returns false if it was cancelled, and then its file is deleted. */
    private fun start(first: ScanState.Scanning, newFile: () -> File, action: (Network, File) -> Boolean) {
        _state.value = first
        ScanService.start(app)
        scope.launch {
            val file = newFile()
            val result = try {
                app.awake {
                    app.onLocalNetwork { network ->
                        if (!action(network, file)) file.delete()
                        ScanState.Idle
                    }
                } ?: ScanState.Failed(R.string.no_wifi)
            } catch (e: IOException) {
                failure(e)
            } catch (_: OutOfMemoryError) {
                ScanState.Failed(R.string.scan_no_memory)
            }
            if (result is ScanState.Failed) file.delete()
            synchronized(this@ScanController) { _state.value = result }
        }
    }

    /** Stops the scanner properly. The state changes once that is done. */
    @Synchronized
    fun cancel() {
        val now = _state.value as? ScanState.Scanning ?: return
        _state.value = now.copy(cancelling = true)
    }

    @Synchronized
    fun clearResult() {
        if (!busy) _state.value = ScanState.Idle
    }

    @Synchronized
    fun refuse(@StringRes reason: Int) {
        if (!busy) _state.value = ScanState.Failed(reason)
    }

    /** Returns false if it was cancelled. */
    private fun run(network: Network, file: File, dpi: Int, colour: ScanColour, replaces: String?): Boolean {
        val area = ScanArea.a4(dpi)
        val mode = if (colour == ScanColour.AUTO || colour == ScanColour.COLOUR) ScanMode.COLOUR else ScanMode.GREY
        if (!receive(network, file, area, mode)) return false
        if (!trimJpeg(file)) throw ScannerException("incomplete picture")
        val info = file.inputStream().buffered().use(JpegInfo::read)
        val saveAs = when (colour) {
            ScanColour.AUTO -> if (pictures.hasColour(file, dpi)) PageColour.COLOUR else PageColour.GREY
            ScanColour.COLOUR -> PageColour.COLOUR
            ScanColour.GREY -> PageColour.GREY
            ScanColour.MONO -> PageColour.MONO
        }
        store.add(ScanPage(UUID.randomUUID().toString(), file, info.width, info.height, dpi, saveAs), replaces)
        return true
    }

    /** Waits while the scanner is still busy with its last scan, and looks for it elsewhere if it is gone. */
    private fun receive(network: Network, file: File, area: ScanArea, mode: ScanMode): Boolean {
        val start = SystemClock.elapsedRealtime()
        var tries = 0
        while (true) {
            val ip = printers.saved.value?.ip ?: throw ScannerUnreachableException(IOException("No printer"))
            try {
                return file.outputStream().use { out ->
                    ScanClient(network.socketFactory, ip).scan(area, mode, out, { cancelled }) { if (it > 0) receiving() }
                }
            } catch (e: ScannerBusyException) {
                if (SystemClock.elapsedRealtime() - start > BUSY_MS) throw e
            } catch (e: ScannerUnreachableException) {
                // A resting printer can miss the first try.
                if (++tries == 2 && !printers.findAgain(network) || tries > 2) throw e
            }
            if (cancelled) return false
            Thread.sleep(RETRY_MS)
        }
    }

    @Synchronized
    private fun receiving() {
        val now = _state.value as? ScanState.Scanning ?: return
        if (!now.receiving) _state.value = now.copy(receiving = true)
    }

    private fun failure(e: IOException) = when (e) {
        is ScannerUnreachableException -> ScanState.Failed(R.string.offline)
        is ScannerBusyException -> ScanState.Failed(R.string.scan_busy)
        is ScanStoppedException -> ScanState.Failed(R.string.scan_stopped)
        is ScannerException -> ScanState.Failed(R.string.scan_error, e.reply)
        else -> ScanState.Failed(R.string.scan_interrupted)
    }

    private companion object {
        /** After a scan the L4150 was busy for up to 4 seconds more. */
        const val BUSY_MS = 20_000L
        const val RETRY_MS = 1_000L
    }
}
