/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.print

import android.content.Context
import androidx.annotation.StringRes
import com.l4150print.core.pages.SheetGrid
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The backs of a double-sided job, one for every sheet, while the sheets are waiting to be turned over. */
data class SecondPass(
    val file: String,
    val job: JobInfo,
    /** The page numbers on each back, none for an empty side. */
    val backs: List<List<Int>>,
    val grid: SheetGrid = SheetGrid.SINGLE,
    val missing: Boolean = false,
) {
    fun turnOver(@StringRes problem: Int? = null) = PrintState.TurnOver(backs.size, missing, problem)
}

/**
 * Keeps the second pass on storage: turning the stack takes a while, and Android may end the app's
 * process meanwhile.
 */
class SavedSecondPass(context: Context) {
    private val prefs = context.getSharedPreferences("second_pass", 0)

    fun write(pass: SecondPass?) {
        val json = pass?.let {
            JSONObject()
                .put("file", it.file).put("name", it.job.name)
                .put("mono", it.job.mono).put("draft", it.job.draft).put("copies", it.job.copies)
                // A side of one page is saved as its number, as before pages could share a side.
                .put("backs", JSONArray(it.backs.map { side -> if (side.size > 1) JSONArray(side) else side.firstOrNull() ?: EMPTY }))
                .put("perSheet", it.grid.perSheet).put("landscape", it.grid.landscape)
                .put("missing", it.missing)
        }
        prefs.edit().putString("pass", json?.toString()).apply()
    }

    fun read(): SecondPass? = try {
        prefs.getString("pass", null)?.let(::JSONObject)?.let { json ->
            val backs = json.getJSONArray("backs")
            SecondPass(
                json.getString("file"),
                JobInfo(json.getString("name"), json.getBoolean("mono"), json.getBoolean("draft"), json.getInt("copies"), Side.BACK),
                // Version 0.4 left out an empty last back, and saved the number of sheets instead.
                (0 until maxOf(backs.length(), json.optInt("sheets"))).map { i ->
                    backs.optJSONArray(i)?.let { side -> List(side.length(), side::getInt) }
                        ?: listOf(backs.optInt(i, EMPTY)).filter { it != EMPTY }
                },
                SheetGrid(json.optInt("perSheet", 1), json.optBoolean("landscape")),
                json.getBoolean("missing"),
            )
        }
    } catch (_: JSONException) {
        null
    }

    private companion object {
        const val EMPTY = 0 // pages count from 1
    }
}
