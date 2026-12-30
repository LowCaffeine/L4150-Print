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
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.l4150print.app.document.DamagedFileException
import com.l4150print.app.document.PasswordProtectedException
import com.l4150print.app.document.PrintDocument
import com.l4150print.app.document.RecentFile
import com.l4150print.app.document.StoredFile
import com.l4150print.app.document.UnsupportedFileException
import com.l4150print.app.print.JobInfo
import com.l4150print.app.print.onLocalNetwork
import com.l4150print.core.pages.DoubleSided
import com.l4150print.core.pages.PageChoice
import com.l4150print.core.pages.SheetGrid
import com.l4150print.core.pages.printOrder
import com.l4150print.core.status.FoundPrinter
import com.l4150print.core.status.PrinterStatus
import com.l4150print.core.status.isIpv4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.Serializable
import java.util.concurrent.ConcurrentHashMap

enum class Screen { HOME, SETUP, SETTINGS, LICENCES, PREVIEW, PAGES, JOB, SCAN, SCAN_PAGE, SCAN_SAVE, ID_SCAN }

data class PrintOptions(
    val mono: Boolean = false,
    val draft: Boolean = false,
    val choice: PageChoice = PageChoice.ALL,
    val customPages: List<Int> = emptyList(),
    val copies: Int = 1,
    val reverse: Boolean = false,
    val doubleSided: Boolean = false,

    /** How many pages go on one side of a sheet: 1, 2 or 4. */
    val perSheet: Int = 1,
) : Serializable {
    /** The chosen pages as they share the sides of the paper. */
    fun sides(pageCount: Int): List<List<Int>> = choice.pages(pageCount, customPages).chunked(perSheet)

    /** A single side has nothing for its back, so the choice then has no effect. */
    fun isDoubleSided(pageCount: Int) = doubleSided && sides(pageCount).size > 1
}

/** The search for a printer. [message] is a problem with the address the user wants to use. */
data class SetupState(
    val searching: Boolean = false,
    val progress: Float = 0f,
    val found: List<FoundPrinter> = emptyList(),
    val searched: Boolean = false,
    val checking: Boolean = false,
    @param:StringRes val message: Int? = null,
)

const val MAX_COPIES = 99

/** An open document with pictures of its sheets for the screen. */
class OpenDocument(val stored: StoredFile, private val document: PrintDocument) {
    val pageCount = document.pageCount
    val isPhoto = document.isPhoto
    private val pictures = object : LruCache<Any, Bitmap>(48 * 1024) {
        override fun sizeOf(key: Any, value: Bitmap) = value.allocationByteCount / 1024
    }
    private val wide = ConcurrentHashMap<Int, Boolean>()

    /** The sheet for several [pages] (from 1) on one side. Looks at the shape of each page once. */
    fun grid(pages: List<Int>, perSheet: Int) =
        SheetGrid.of(perSheet, pages) { page -> wide.getOrPut(page) { document.isWide(page - 1) } }

    private fun key(pages: List<Int>, grid: SheetGrid, longSide: Int) = Triple(pages, grid, longSide)

    fun cachedPicture(pages: List<Int>, grid: SheetGrid, longSide: Int): Bitmap? = pictures[key(pages, grid, longSide)]

    /** The sheet with [pages] (from 1) as [grid] places them, or null if it cannot be drawn. */
    suspend fun picture(pages: List<Int>, grid: SheetGrid, longSide: Int): Bitmap? = cachedPicture(pages, grid, longSide) ?: withContext(Dispatchers.Default) {
        try {
            val sheet = if (grid.perSheet == 1) document.drawSheet(pages.single() - 1, longSide)
            else document.drawGroupSheet(pages.map { it - 1 }, grid, longSide)
            sheet.also { pictures.put(key(pages, grid, longSide), it) }
        } catch (_: RuntimeException) {
            null // a damaged page, or the document was closed meanwhile
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    fun close() = document.close()
}

class MainViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val printApp = app as PrintApp
    val controller = printApp.controller
    val printers = printApp.printers
    val settings = printApp.settings
    val recent = printApp.documents.recent

    /** The printer's own status, only asked for while a screen shows it. */
    val reading = controller.watch().stateIn(viewModelScope, SharingStarted.WhileSubscribed(2_000), null)

    val screen = saved.getStateFlow("screen", Screen.HOME)

    private val _document = MutableStateFlow<OpenDocument?>(null)
    val document = _document.asStateFlow()

    /** Kept with the file, so a restored screen never goes back to printing every page. */
    val options = saved.getStateFlow("options", PrintOptions())

    private val _opening = MutableStateFlow(false)
    val opening = _opening.asStateFlow()

    private val _openError = MutableStateFlow<Int?>(null)
    val openError = _openError.asStateFlow()

    /** Whether the drawer with the running job is open. */
    val drawer = saved.getStateFlow("drawer", false)

    private val _setup = MutableStateFlow(SetupState())
    val setup = _setup.asStateFlow()

    private var openJob: Job? = null
    private var setupJob: Job? = null

    init {
        // After Android ended the process in the background, open the same copy again.
        val id = saved.get<String>("file")
        val stored = id?.let { printApp.documents.find(it, saved.get<String>("name").orEmpty()) }
        if (stored != null) load(showIt = false, scanned = recent.value.any { it.stored == stored && it.scanned }) { stored }
        else if (screen.value == Screen.PREVIEW || screen.value == Screen.PAGES) show(Screen.HOME)
        if (saved.get<Boolean>("begun") == null) {
            saved["begun"] = true
            if (printers.saved.value == null) show(Screen.SETUP)
        }
    }

    /** Shows the job that is about to start, in the way chosen in the settings. */
    private fun showJob() {
        if (settings.settings.value.jobView == JobView.SIDE_ROW) return showDrawer(true)
        openJobPage()
    }

    fun openJobPage() {
        if (screen.value == Screen.JOB) return
        saved["afterJob"] = screen.value
        show(Screen.JOB)
    }

    /** Back to where the job was started. A result has been seen by then. */
    fun leaveJobPage() {
        controller.clearResult()
        val next = saved.remove<Screen>("afterJob") ?: Screen.HOME
        show(if (next == Screen.PREVIEW && _document.value == null) Screen.HOME else next)
    }

    /** The printer cannot scan and print at once. */
    private fun unlessScanning(print: () -> Unit) =
        if (printApp.scanner.busy) controller.refuse(R.string.print_while_scanning) else print()

    /** Every job from the screens starts here: it is shown in the way chosen in the settings, unless a scan is running. */
    fun startJob(start: () -> Unit) = unlessScanning {
        showJob()
        start()
    }

    fun show(screen: Screen) {
        saved["screen"] = screen
    }

    fun showDrawer(open: Boolean) {
        saved["drawer"] = open
    }

    /** Opens the search for a printer. Afterwards the user returns to where they are now. */
    fun findPrinter() {
        saved["afterSetup"] = screen.value
        _setup.value = SetupState()
        show(Screen.SETUP)
    }

    fun leaveSetup() {
        setupJob?.cancel()
        _setup.value = SetupState()
        show(saved.remove<Screen>("afterSetup") ?: Screen.HOME)
    }

    fun search() {
        setupJob?.cancel()
        _setup.value = SetupState(searching = true)
        setupJob = viewModelScope.launch(Dispatchers.IO) {
            val done = getApplication<Application>().onLocalNetwork { network ->
                printers.search(network, { share -> ensureActive(); _setup.update { it.copy(progress = share) } }) { found ->
                    ensureActive()
                    _setup.update { it.copy(found = it.found + found) }
                    true
                }
            }
            ensureActive()
            _setup.update { it.copy(searching = false, searched = done != null, message = if (done == null) R.string.no_wifi else null) }
        }
    }

    fun searchRefused() {
        _setup.value = SetupState(message = R.string.no_permission)
    }

    /** Remembers the printer at [address] once it has answered as an L4150. */
    fun usePrinter(address: String) {
        val ip = address.trim()
        val known = _setup.value.found.find { it.address == ip }
        if (known != null) return finishSetup(known)
        if (!isIpv4(ip)) {
            _setup.update { it.copy(message = R.string.bad_address) }
            return
        }
        setupJob?.cancel()
        _setup.update { it.copy(searching = false, checking = true, message = null) }
        setupJob = viewModelScope.launch(Dispatchers.IO) {
            var wifi = true
            var status: PrinterStatus? = null
            var tries = 0
            // As patient as for the status, since a resting printer stays silent for some seconds.
            while (status == null && wifi && tries++ < 6) {
                ensureActive()
                wifi = getApplication<Application>().onLocalNetwork { network ->
                    status = printers.client(network, ip).ask()
                    if (status == null) Thread.sleep(500)
                } != null
            }
            ensureActive()
            val answer = status
            withContext(Dispatchers.Main) {
                if (answer?.isL4150 == true) return@withContext finishSetup(FoundPrinter(ip, answer))
                val message = if (!wifi) R.string.no_wifi else if (answer == null) R.string.unreachable else R.string.other_device
                _setup.update { it.copy(checking = false, message = message) }
            }
        }
    }

    private fun finishSetup(printer: FoundPrinter) {
        printers.save(printer.address, printer.status.mac.orEmpty())
        leaveSetup()
    }

    fun forgetPrinter() {
        printers.forget()
        findPrinter()
    }

    fun changeOptions(change: (PrintOptions) -> PrintOptions) {
        controller.clearResult()
        saved["options"] = change(options.value)
    }

    fun open(uri: Uri, perSheet: Int = 1) = openNew(perSheet = perSheet) { printApp.documents.import(uri) }

    fun open(recent: RecentFile) = openNew(recent.scanned) { recent.stored }

    /** The stored copy of the open document. */
    val openFile get() = _document.value?.stored

    fun clearRecent() = printApp.documents.clearRecent(inUse = openFile)

    private fun openNew(scanned: Boolean = false, perSheet: Int = 1, file: () -> StoredFile) {
        controller.clearResult()
        saved["options"] = settings.settings.value.run { PrintOptions(mono = mono, draft = draft, perSheet = perSheet) }
        load(showIt = true, scanned, file)
    }

    fun openFailed(@StringRes message: Int) {
        _openError.value = message
        show(Screen.HOME)
    }

    fun print() {
        val document = _document.value ?: return
        val options = options.value
        val sides = options.sides(document.pageCount)
        val grid = document.grid(sides.flatten(), options.perSheet)
        val job = JobInfo(document.stored.name, options.mono, options.draft, options.copies)
        startJob {
            if (options.isDoubleSided(document.pageCount)) {
                controller.printDoubleSided(document.stored, DoubleSided.of(sides, options.copies), job, grid)
            } else {
                controller.print(document.stored, printOrder(sides, options.copies, options.reverse), job, grid)
            }
        }
    }

    fun printBacks() = startJob(controller::printBacks)

    fun printTestPage() = startJob {
        controller.printTestPage(settings.settings.value.mono)
    }

    private fun load(showIt: Boolean, scanned: Boolean, file: () -> StoredFile) {
        openJob?.cancel()
        _opening.value = true
        _openError.value = null
        openJob = viewModelScope.launch {
            try {
                val opened = withContext(Dispatchers.IO) {
                    val stored = file()
                    val document = try {
                        PrintDocument.open(stored.file, PrintDocument.SCREEN_SIZE)
                    } catch (e: IOException) {
                        printApp.documents.discard(stored)
                        throw e
                    }
                    printApp.documents.remember(RecentFile(stored, document.pageCount, document.isPhoto, scanned), inUse = stored)
                    OpenDocument(stored, document)
                }
                replace(opened)
                saved["file"] = opened.stored.file.name
                saved["name"] = opened.stored.name
                if (showIt) show(Screen.PREVIEW)
                _opening.value = false
            } catch (e: IOException) {
                ensureActive()
                replace(null)
                saved["file"] = null
                _opening.value = false
                openFailed(
                    when (e) {
                        is PasswordProtectedException -> R.string.open_password
                        is DamagedFileException -> R.string.open_damaged
                        is UnsupportedFileException -> R.string.open_unsupported
                        else -> R.string.open_failed
                    },
                )
            }
        }
    }

    private fun replace(new: OpenDocument?) {
        val old = _document.value
        _document.value = new
        old?.let(::closeInBackground)
    }

    /** Closing waits for a page that is being drawn, so it must not block the screen. */
    private fun closeInBackground(document: OpenDocument) {
        Thread { document.close() }.start()
    }

    override fun onCleared() {
        _document.value?.let(::closeInBackground)
    }
}
