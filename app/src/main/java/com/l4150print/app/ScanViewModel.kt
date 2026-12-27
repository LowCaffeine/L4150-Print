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
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.l4150print.app.document.RecentFile
import com.l4150print.app.document.StoredFile
import com.l4150print.app.scan.JPEG
import com.l4150print.app.scan.PDF
import com.l4150print.app.scan.ReadPages
import com.l4150print.app.scan.Reading
import com.l4150print.app.scan.ScanExport
import com.l4150print.app.scan.ScanPage
import com.l4150print.core.scan.Crop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream

sealed interface SaveState {
    data object Idle : SaveState

    /** [names] are the files in Downloads/Scans, and [recent] is the app's own copy of a PDF. */
    data class Saved(val names: List<String>, val recent: RecentFile?) : SaveState
    data class Failed(@param:StringRes val message: Int) : SaveState
}

/** Files made for another app. */
class Shared(val files: List<Uri>, val type: String)

/** The scanned pages, their edits, and what happens to them in the end. */
class ScanViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val printApp = app as PrintApp
    private val store = printApp.scans
    private val export = ScanExport(app)
    val scanner = printApp.scanner
    val pictures = printApp.scanPictures
    val pages = store.pages

    /** The page that is open for editing. */
    val selected = saved.getStateFlow<String?>("scanPage", null)
    val name = saved.getStateFlow("scanName", "")

    private val _save = MutableStateFlow<SaveState>(SaveState.Idle)
    val save = _save.asStateFlow()

    /** Whether a file is being made at the moment. */
    private var work: Job? = null
    private val _working = MutableStateFlow(false)
    val working = _working.asStateFlow()

    /** How far the reading of the pages is while a file waits for it. */
    private val _reading = MutableStateFlow<Reading?>(null)
    val reading = _reading.asStateFlow()

    /** How many pages of the last PDF have no text because they could not be read. */
    private val _unread = MutableStateFlow(0)
    val unread = _unread.asStateFlow()

    private val _toShare = MutableStateFlow<Shared?>(null)
    val toShare = _toShare.asStateFlow()

    init {
        // What was saved no longer matches once the pages change, or whether they get text.
        viewModelScope.launch { pages.drop(1).collect { changed() } }
        viewModelScope.launch { printApp.settings.settings.map { it.searchable }.distinctUntilChanged().drop(1).collect { changed() } }
        printApp.reading // begins with pages that are still there from the last time
    }

    /** Entering the scan screen from outside. Pages that were saved are done with. */
    fun begin() {
        if (_save.value is SaveState.Saved) finish()
        scanner.clearResult()
    }

    fun finish() {
        store.clear()
        saved["scanName"] = ""
        _save.value = SaveState.Idle
    }

    fun select(id: String) {
        scanner.clearResult()
        saved["scanPage"] = id
    }

    fun turn(id: String) = store.edit(id) { it.copy(turns = (it.turns + 1) % 4) }

    /** [crop] is measured on the page as it is shown, so after turning. */
    fun crop(id: String, crop: Crop) = store.edit(id) { it.copy(crop = crop.turned(-it.turns)) }

    fun delete(id: String) = store.remove(id)

    fun order(ids: List<String>) = store.order(ids)

    fun prepareSave() {
        if (name.value.isBlank()) saved["scanName"] = export.suggestedName()
        if (_save.value is SaveState.Failed) _save.value = SaveState.Idle
    }

    fun rename(name: String) {
        saved["scanName"] = name
        changed()
    }

    private fun changed() {
        _save.value = SaveState.Idle
        _unread.value = 0
    }

    fun changeFormat(pdf: Boolean) {
        printApp.settings.change { it.copy(scanAsPdf = pdf) }
        changed()
    }

    fun storageRefused() {
        _save.value = SaveState.Failed(R.string.save_not_allowed)
    }

    /** Saves to Downloads/Scans. [inUse] is the document that is open for printing. */
    fun save(inUse: StoredFile?) = work { name, pages ->
        val result = if (asPdf) {
            val read = read()
            if (read.pages.isEmpty()) return@work SaveState.Idle // deleted while they were read
            val stored = printApp.documents.create("$name.pdf") { pictures.writePdf(read.pages, it, read.words) }
            val savedAs = try {
                export.save("$name.pdf", PDF) { out -> stored.file.inputStream().use { it.copyTo(out) } }
            } catch (e: Exception) {
                stored.file.delete()
                throw e
            }
            val recent = RecentFile(stored.copy(name = savedAs), read.pages.size, photo = false, scanned = true)
            printApp.documents.remember(recent, inUse)
            _unread.value = read.unread
            SaveState.Saved(listOf(savedAs), recent)
        } else {
            SaveState.Saved(images(name, pages).map { (file, write) -> export.save(file, JPEG, write) }, null)
        }
        if (name == export.suggestedName()) export.countSaved()
        result
    }

    fun share() = keepState { name, pages ->
        if (asPdf) {
            val read = read()
            if (read.pages.isEmpty()) return@keepState
            val file = "$name.pdf" to { out: OutputStream -> pictures.writePdf(read.pages, out, read.words) }
            _toShare.value = Shared(export.share(listOf(file)), PDF)
            _unread.value = read.unread
        } else {
            _toShare.value = Shared(export.share(images(name, pages)), JPEG)
        }
    }

    fun sharingStarted() {
        _toShare.value = null
    }

    /** Waits for the text of the pages. */
    private suspend fun read(): ReadPages = try {
        printApp.reading.finish { _reading.value = it }
    } finally {
        _reading.value = null
    }

    /** Makes a PDF of the pages for the print preview, unless there is one already. Paper needs no text to search. */
    fun print(open: (RecentFile) -> Unit) = keepState { name, pages ->
        val ready = (_save.value as? SaveState.Saved)?.recent?.takeIf { it.stored.file.isFile }
            ?: RecentFile(printApp.documents.create("$name.pdf") { pictures.writePdf(pages, it) }, pages.size, photo = false, scanned = true)
        withContext(Dispatchers.Main) { open(ready) }
    }

    private val asPdf get() = printApp.settings.settings.value.scanAsPdf

    private fun images(name: String, pages: List<ScanPage>) = pages.mapIndexed { i, page ->
        val file = if (pages.size == 1) "$name.jpg" else "$name page ${i + 1}.jpg"
        file to { out: OutputStream -> pictures.writeJpeg(page, out) }
    }

    /** Like [work], for actions that leave the pages as saved or not saved as they were. */
    private fun keepState(action: suspend (String, List<ScanPage>) -> Unit) {
        val before = _save.value.takeIf { it is SaveState.Saved } ?: SaveState.Idle
        work { name, pages ->
            action(name, pages)
            before
        }
    }

    private fun work(action: suspend (String, List<ScanPage>) -> SaveState) {
        if (working.value) return
        val name = ScanExport.cleanName(name.value)
        if (name == null) {
            _save.value = SaveState.Failed(R.string.name_missing)
            return
        }
        _working.value = true
        _unread.value = 0
        work = viewModelScope.launch {
            try {
                _save.value = result(name, action)
            } finally {
                _working.value = false
            }
        }
    }

    /** Leaving the page for saving. A file that still waits for the text is not made: something is to be changed first. */
    fun stopWaiting() {
        if (reading.value != null) work?.cancel()
    }

    private suspend fun result(name: String, action: suspend (String, List<ScanPage>) -> SaveState): SaveState = try {
        withContext(Dispatchers.IO) { action(name, pages.value) }
    } catch (e: CancellationException) { // is an IllegalStateException too
        throw e
    } catch (_: IOException) {
        SaveState.Failed(R.string.save_failed)
    } catch (_: SecurityException) {
        SaveState.Failed(R.string.save_failed)
    } catch (_: IllegalStateException) { // too many files with the same name
        SaveState.Failed(R.string.save_failed)
    } catch (_: OutOfMemoryError) {
        SaveState.Failed(R.string.scan_no_memory)
    }
}
