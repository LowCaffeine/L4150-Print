/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Appearance { SYSTEM, LIGHT, DARK }

/** Where a cancelled job stops: as soon as the printer allows it, or always after a whole page. */
enum class CancelAt { MIDWAY, FULL_PAGE }

/** How a running print is shown: as a row at the side of every screen, or on a page of its own. */
enum class JobView { SIDE_ROW, PAGE }

/** [AUTO] scans in colour and keeps pages without any colour as greyscale. */
enum class ScanColour { AUTO, COLOUR, GREY, MONO }

val SCAN_RESOLUTIONS = listOf(200, 300, 400, 600)

data class Settings(
    val appearance: Appearance = Appearance.SYSTEM,
    val mono: Boolean = false,
    val draft: Boolean = false,
    val cancelAt: CancelAt = CancelAt.MIDWAY,
    val jobView: JobView = JobView.SIDE_ROW,
    val scanColour: ScanColour = ScanColour.AUTO,
    val scanDpi: Int = SCAN_RESOLUTIONS.first(),
    val scanAsPdf: Boolean = true,
    val searchable: Boolean = true,
) {
    /** Measured on the L4150: in colour, a page takes 115 seconds at 400 and 600 dpi, but 28 at 300. */
    val slowScan get() = scanDpi > 300 && (scanColour == ScanColour.AUTO || scanColour == ScanColour.COLOUR)

    /** Whether scanned pages are read for their text. Pictures cannot hold any. */
    val readsText get() = searchable && scanAsPdf
}

class SettingsStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("settings", 0)

    private val _settings = MutableStateFlow(
        Settings(
            read("appearance", Appearance.SYSTEM),
            prefs.getBoolean("mono", false),
            prefs.getBoolean("draft", false),
            read("cancelAt", CancelAt.MIDWAY),
            read("jobView", JobView.SIDE_ROW),
            read("scanColour", ScanColour.AUTO),
            prefs.getInt("scanDpi", 0).takeIf { it in SCAN_RESOLUTIONS } ?: SCAN_RESOLUTIONS.first(),
            prefs.getBoolean("scanAsPdf", true),
            prefs.getBoolean("searchable", true),
        ),
    )
    val settings = _settings.asStateFlow()

    private inline fun <reified T : Enum<T>> read(key: String, default: T): T =
        enumValues<T>().find { it.name == prefs.getString(key, null) } ?: default

    fun change(change: (Settings) -> Settings) {
        val old = _settings.value
        val new = change(old)
        _settings.value = new
        prefs.edit()
            .putString("appearance", new.appearance.name)
            .putBoolean("mono", new.mono)
            .putBoolean("draft", new.draft)
            .putString("cancelAt", new.cancelAt.name)
            .putString("jobView", new.jobView.name)
            .putString("scanColour", new.scanColour.name)
            .putInt("scanDpi", new.scanDpi)
            .putBoolean("scanAsPdf", new.scanAsPdf)
            .putBoolean("searchable", new.searchable)
            .apply()
        // Tells Android too, so the window has the right colour from the first moment.
        if (new.appearance != old.appearance && Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(UiModeManager::class.java).setApplicationNightMode(
                when (new.appearance) {
                    Appearance.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                    Appearance.LIGHT -> UiModeManager.MODE_NIGHT_NO
                    Appearance.DARK -> UiModeManager.MODE_NIGHT_YES
                },
            )
        }
    }
}
