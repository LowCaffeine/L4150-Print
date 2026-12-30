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
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.l4150print.app.print.CanvasPageSource
import com.l4150print.app.print.JobInfo
import com.l4150print.app.scan.ScanState
import com.l4150print.core.escpr.PageLayout
import com.l4150print.core.scan.CardScan
import com.l4150print.core.scan.JpegInfo
import com.l4150print.core.scan.PdfWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID

/** One scanned side: the scanner's JPEG and the same as a picture for the screen and the printer. */
class CardSide(val file: File, val picture: Bitmap)

data class IdCard(
    val front: CardSide? = null,
    val back: CardSide? = null,
    val saving: Boolean = false,
    val saved: Boolean = false,
    @param:StringRes val problem: Int? = null,
)

/**
 * The two sides of an ID card and their A4 copy. The pictures are sensitive: they stay in the app's own
 * storage and are deleted as soon as the user is done with them, and at the next start of the app.
 */
class IdScanViewModel(app: Application) : AndroidViewModel(app) {
    private val printApp = app as PrintApp
    val scanner = printApp.scanner

    private val _card = MutableStateFlow(IdCard())
    val card = _card.asStateFlow()

    /** Where the scan that is wanted goes. Any other one that still arrives is thrown away. */
    private var pending: File? = null

    /** Scans the front, or the back if the front is there. */
    @Synchronized
    fun scan() {
        if (scanner.busy) return
        val file = File(folder(getApplication()).apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        pending = file
        _card.update { it.copy(problem = null) }
        scanner.scanCard(file) { scanned(file) }
    }

    @Synchronized
    private fun scanned(file: File) {
        if (file != pending) {
            file.delete()
            return
        }
        val picture = try {
            BitmapFactory.decodeFile(file.path)
        } catch (_: OutOfMemoryError) {
            null
        }
        if (picture == null) {
            file.delete()
            _card.update { it.copy(problem = R.string.id_scan_failed) }
            return
        }
        val side = CardSide(file, picture)
        _card.update { if (it.front == null) it.copy(front = side) else it.copy(back = side) }
    }

    /** Deletes everything, and stops a scan of a side that is running. */
    @Synchronized
    fun discard() {
        if (pending == null && !_card.value.saved) return // nothing was scanned, so a normal scan is left alone
        pending = null
        if ((scanner.state.value as? ScanState.Scanning)?.card == true) scanner.cancel()
        scanner.clearResult()
        _card.value.run { listOfNotNull(front, back) }.forEach { it.file.delete() }
        _card.value = IdCard()
    }

    /** Prints the A4 copy. Its pictures belong to the job from then on, which deletes them when it ends. */
    @Synchronized
    fun print() {
        val front = _card.value.front ?: return
        val back = _card.value.back ?: return
        val sides = listOf(front, back)
        val job = JobInfo(getApplication<Application>().getString(R.string.id_job), mono = false, draft = false)
        val started = printApp.controller.printSheets(job, onEnd = { sides.forEach { it.file.delete() } }) {
            listOf(sheet(sides.map { it.picture }))
        }
        if (started) _card.value = IdCard()
    }

    /** Drawn onto the printable area at exactly the printer's 360 dpi, so nothing is ever fitted to the page. */
    private fun sheet(pictures: List<Bitmap>): CanvasPageSource {
        val layout = PageLayout.A4
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val scale = PageLayout.DPI.toFloat() / CardScan.DPI
        return CanvasPageSource(layout) { canvas ->
            pictures.forEachIndexed { side, picture ->
                val (x, y) = CardScan.place(side, picture.width, picture.height)
                val left = (x * PageLayout.DPI).toFloat() - layout.leftMargin
                val top = (y * PageLayout.DPI).toFloat() - layout.topMargin
                canvas.drawBitmap(picture, null, RectF(left, top, left + picture.width * scale, top + picture.height * scale), paint)
            }
        }
    }

    /** Writes the A4 copy as a PDF to the place the user has chosen. */
    @Synchronized
    fun save(uri: Uri) {
        val front = _card.value.front
        val back = _card.value.back
        val resolver = getApplication<Application>().contentResolver
        // Only an empty file: the user may have chosen one that has something in it.
        fun removeEmpty() = try {
            val size = resolver.openFileDescriptor(uri, "r")?.use { it.statSize }
            size == 0L && DocumentsContract.deleteDocument(resolver, uri)
        } catch (_: Exception) {
            false // not every place allows it
        }
        if (front == null || back == null) {
            // Android ended the app while the user chose the place.
            viewModelScope.launch(Dispatchers.IO) { removeEmpty() }
            _card.update { it.copy(problem = R.string.id_save_lost) }
            return
        }
        _card.update { it.copy(saving = true, problem = null) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pictures = listOf(front, back).mapIndexed { side, it ->
                    val info = it.file.inputStream().buffered().use(JpegInfo::read)
                    val (left, top) = CardScan.place(side, info.width, info.height)
                    PdfWriter.Placed(it.file::inputStream, info, CardScan.DPI, left, top)
                }
                val out = resolver.openOutputStream(uri, "wt") ?: throw IOException("No file")
                PdfWriter(out).use { it.addA4(pictures) }
                synchronized(this@IdScanViewModel) {
                    if (_card.value.front !== front) return@synchronized // the user has left meanwhile
                    discard()
                    _card.value = IdCard(saved = true)
                }
            } catch (_: Exception) { // the storage app behind the uri may throw anything
                removeEmpty()
                _card.update { it.copy(saving = false, problem = R.string.id_save_failed) }
            }
        }
    }

    override fun onCleared() = discard()

    companion object {
        fun folder(context: Context) = File(context.filesDir, "id")
    }
}
