/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.scan

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate

/** The permission that saving to Downloads needs before Android 10, or null after that. */
val STORAGE_PERMISSION: String? = if (Build.VERSION.SDK_INT < 29) Manifest.permission.WRITE_EXTERNAL_STORAGE else null

const val PDF = "application/pdf"
const val JPEG = "image/jpeg"

/** Puts finished scans into the folder Scans in Downloads, or hands them to other apps. Blocking. */
class ScanExport(private val context: Context) {
    private val prefs = context.getSharedPreferences("scans", 0)

    /** "Scan 2026-12-25", and with a number from the second one of a day on. */
    fun suggestedName(): String {
        val today = LocalDate.now().toString()
        val saved = if (prefs.getString("day", null) == today) prefs.getInt("count", 0) else 0
        return if (saved == 0) "Scan $today" else "Scan $today (${saved + 1})"
    }

    fun countSaved() {
        val today = LocalDate.now().toString()
        val saved = if (prefs.getString("day", null) == today) prefs.getInt("count", 0) else 0
        prefs.edit().putString("day", today).putInt("count", saved + 1).apply()
    }

    /** Saves one file and returns its name, which Android may have changed to keep it apart from another file. */
    fun save(name: String, type: String, write: (OutputStream) -> Unit): String =
        if (Build.VERSION.SDK_INT >= 29) saveToMediaStore(name, type, write) else saveToFolder(name, type, write)

    @RequiresApi(29)
    private fun saveToMediaStore(name: String, type: String, write: (OutputStream) -> Unit): String {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, type)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
            put(MediaStore.Downloads.IS_PENDING, 1) // hidden from other apps until it is complete
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No place for $name")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Cannot write $name")).use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        return resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
    }

    private fun saveToFolder(name: String, type: String, write: (OutputStream) -> Unit): String {
        if (STORAGE_PERMISSION?.let { context.checkSelfPermission(it) } == PackageManager.PERMISSION_DENIED) throw IOException("Not allowed")
        @Suppress("DEPRECATION") // the way for these Android versions
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
        folder.mkdirs()
        val base = File(name)
        val file = generateSequence(0) { it + 1 }
            .map { if (it == 0) File(folder, name) else File(folder, "${base.nameWithoutExtension} ($it).${base.extension}") }
            .first { it.createNewFile() }
        try {
            file.outputStream().use(write)
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(type), null)
        return file.name
    }

    /** Makes the files that are about to be shared, in place of those shared last. */
    fun share(files: List<Pair<String, (OutputStream) -> Unit>>): List<Uri> {
        val folder = File(context.cacheDir, "shared")
        folder.deleteRecursively()
        folder.mkdirs()
        return files.map { (name, write) ->
            val file = File(folder, name)
            file.outputStream().use(write)
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }
    }

    companion object {
        const val FOLDER = "Scans"

        /** [typed] without what cannot be part of a file name, or null if nothing is left. */
        fun cleanName(typed: String): String? = typed
            .filterNot { it in "/\\:*?\"<>|" || it.isISOControl() }
            .trim().trimStart('.').removeSuffix(".pdf").removeSuffix(".jpg").trim().take(100).ifEmpty { null }
    }
}
