/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.scan

import android.content.Context
import android.util.AtomicFile
import com.l4150print.core.scan.Crop
import com.l4150print.core.scan.PageColour
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * A scanned page: the scanner's own JPEG and what to do with it. The JPEG is never changed, so every
 * edit can be undone. [crop] applies to the JPEG as it is, before it is turned clockwise by [turns] quarters.
 */
data class ScanPage(
    val id: String,
    val file: File,
    val width: Int,
    val height: Int,
    val dpi: Int,
    val colour: PageColour,
    val turns: Int = 0,
    val crop: Crop = Crop.WHOLE,
)

/** The pages scanned so far. They stay until the user is done with them, also after the app is closed. */
class ScanStore(context: Context) {
    private val folder = File(context.filesDir, "scan")
    private val list = AtomicFile(File(folder, LIST))
    private val _pages = MutableStateFlow(read())
    val pages = _pages.asStateFlow()

    init {
        // Left over from a scan that was interrupted by the end of the process.
        folder.listFiles()?.forEach { file ->
            if (!file.name.startsWith(LIST) && _pages.value.none { it.file == file }) file.delete()
        }
    }

    /** An empty file for the next scan. */
    fun newFile(): File {
        folder.mkdirs()
        return File(folder, UUID.randomUUID().toString() + JPEG)
    }

    fun page(id: String): ScanPage? = _pages.value.find { it.id == id }

    /** Adds [page] at the end, or puts it in the place of the page called [replaced], whose name it takes over. */
    fun add(page: ScanPage, replaced: String?) = change { pages ->
        if (pages.any { it.id == replaced }) pages.map { if (it.id == replaced) page.copy(id = it.id) else it } else pages + page
    }

    fun edit(id: String, edit: (ScanPage) -> ScanPage) = change { pages -> pages.map { if (it.id == id) edit(it) else it } }

    fun remove(id: String) = change { pages -> pages.filter { it.id != id } }

    /** Puts the pages into the order of [ids]. */
    fun order(ids: List<String>) = change { pages -> pages.sortedBy { ids.indexOf(it.id).let { i -> if (i < 0) ids.size else i } } }

    fun clear() = change { emptyList() }

    @Synchronized
    private fun change(change: (List<ScanPage>) -> List<ScanPage>) {
        val old = _pages.value
        val new = change(old)
        write(new)
        _pages.update { new }
        (old.map { it.file } - new.map { it.file }.toSet()).forEach { it.delete() }
    }

    private fun write(pages: List<ScanPage>) {
        val json = JSONArray()
        for (page in pages) {
            json.put(
                JSONObject().put("id", page.id).put("file", page.file.name)
                    .put("width", page.width).put("height", page.height).put("dpi", page.dpi)
                    .put("colour", page.colour.name).put("turns", page.turns)
                    .put("crop", page.crop.run { JSONArray(listOf(left, top, right, bottom).map { it.toDouble() }) }),
            )
        }
        folder.mkdirs()
        val out = list.startWrite()
        try {
            out.write(json.toString().toByteArray())
            list.finishWrite(out)
        } catch (e: IOException) {
            list.failWrite(out)
            throw e
        }
    }

    private fun read(): List<ScanPage> = try {
        val json = JSONArray(String(list.readFully()))
        (0 until json.length()).map(json::getJSONObject).mapNotNull { page ->
            val file = File(folder, File(page.getString("file")).name)
            val crop = page.getJSONArray("crop")
            ScanPage(
                page.getString("id"), file, page.getInt("width"), page.getInt("height"), page.getInt("dpi"),
                PageColour.valueOf(page.getString("colour")), page.getInt("turns"),
                List(4) { crop.getDouble(it).toFloat() }.let { (left, top, right, bottom) -> Crop(left, top, right, bottom) },
            ).takeIf { file.isFile }
        }
    } catch (_: IOException) {
        emptyList()
    } catch (_: JSONException) {
        emptyList()
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    private companion object {
        const val JPEG = ".jpg"
        const val LIST = "pages.json"
    }
}
