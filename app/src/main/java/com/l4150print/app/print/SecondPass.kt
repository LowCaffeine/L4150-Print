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
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The backs of a double-sided job, one for every sheet, while the sheets are waiting to be turned over. */
data class SecondPass(
    val file: String,
    val job: JobInfo,
    val backs: List<Int?>,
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
                .put("backs", JSONArray(it.backs.map { page -> page ?: EMPTY }))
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
                (0 until maxOf(backs.length(), json.optInt("sheets"))).map { i -> backs.optInt(i, EMPTY).takeIf { it != EMPTY } },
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
