/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.document

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.util.UUID

/** A file copied into the app, so printing never depends on another app's temporary permission. */
data class StoredFile(val file: File, val name: String)

/** [scanned] marks a PDF that was made with this app. */
data class RecentFile(val stored: StoredFile, val pages: Int, val photo: Boolean, val scanned: Boolean = false)

/**
 * The app's own copies: the file in use and the last few that were opened. [needed] names a copy that
 * must stay, because the second half of a job still prints from it.
 */
class DocumentStore(private val context: Context, private val needed: () -> String?) {
    private val folder = File(context.filesDir, "documents")
    private val prefs = context.getSharedPreferences("recent", 0)
    private val _recent = MutableStateFlow(read())
    val recent = _recent.asStateFlow()

    /** Copies the file behind [uri] in. Follow with [remember] once it could be opened, or [discard]. */
    fun import(uri: Uri): StoredFile {
        // A file: address could point into this app's own private storage.
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw UnsupportedFileException()
        return create(displayName(uri)) { out ->
            val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException()
            input.use { it.copyTo(out) }
        }
    }

    /** Makes a new file with what [write] puts into it. The same rules as for [import] apply. */
    fun create(name: String, write: (OutputStream) -> Unit): StoredFile {
        folder.mkdirs()
        val copy = File(folder, UUID.randomUUID().toString())
        try {
            copy.outputStream().use(write)
        } catch (e: Exception) {
            copy.delete()
            // Other apps can answer with any exception, such as SecurityException.
            throw if (e is IOException) e else IOException(e)
        }
        return StoredFile(copy, name)
    }

    fun find(id: String, name: String): StoredFile? =
        File(folder, File(id).name).takeIf { it.isFile }?.let { StoredFile(it, name) }

    /** Puts [new] at the top of the recent files, in place of an earlier copy of the same file. [inUse] is the open file. */
    @Synchronized
    fun remember(new: RecentFile, inUse: StoredFile? = null) {
        val others = _recent.value.filter { it.stored.file != new.stored.file && !sameFile(it.stored, new.stored) }
        write((listOf(new) + others).take(MAX_RECENT), inUse)
    }

    @Synchronized
    fun discard(stored: StoredFile) {
        stored.file.delete()
        write(_recent.value.filter { it.stored.file != stored.file }, inUse = null)
    }

    /** Empties the list. [inUse] is the file that is open, which goes once another one is opened. */
    @Synchronized
    fun clearRecent(inUse: StoredFile?) = write(emptyList(), inUse)

    private fun sameFile(a: StoredFile, b: StoredFile) =
        a.name == b.name && a.file.length() == b.file.length() && a.file.readBytesEqual(b.file)

    private fun File.readBytesEqual(other: File): Boolean = try {
        inputStream().buffered().use { a ->
            other.inputStream().buffered().use { b ->
                var next: Int
                do {
                    next = a.read()
                    if (next != b.read()) return false
                } while (next >= 0)
                true
            }
        }
    } catch (_: IOException) {
        false
    }

    /** Saves the list and removes every copy that is no longer needed. A running job keeps its own open handle. */
    private fun write(list: List<RecentFile>, inUse: StoredFile?) {
        _recent.value = list
        val json = JSONArray()
        for (entry in list) {
            json.put(
                JSONObject().put("id", entry.stored.file.name).put("name", entry.stored.name)
                    .put("pages", entry.pages).put("photo", entry.photo).put("scanned", entry.scanned),
            )
        }
        prefs.edit().putString("files", json.toString()).apply()
        val keep = list.map { it.stored.file.name } + listOfNotNull(needed(), inUse?.file?.name)
        folder.listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    private fun read(): List<RecentFile> = try {
        val json = JSONArray(prefs.getString("files", "[]"))
        (0 until json.length()).map(json::getJSONObject).mapNotNull { entry ->
            find(entry.getString("id"), entry.getString("name"))
                ?.let { RecentFile(it, entry.getInt("pages"), entry.getBoolean("photo"), entry.optBoolean("scanned")) }
        }
    } catch (_: JSONException) {
        emptyList()
    }

    private fun displayName(uri: Uri): String = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }.orEmpty().takeUnless(PICKER_NAME::matches).orEmpty()

    private companion object {
        const val MAX_RECENT = 8

        /** The system photo picker hides the real name behind a number, such as "39.jpg". */
        val PICKER_NAME = Regex("""\d+\.\w+""")
    }
}
