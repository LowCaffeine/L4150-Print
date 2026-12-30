/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app

import androidx.test.platform.app.InstrumentationRegistry
import com.l4150print.app.print.JobInfo
import com.l4150print.app.print.SavedSecondPass
import com.l4150print.app.print.SecondPass
import com.l4150print.app.print.Side
import com.l4150print.core.pages.SheetGrid
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The backs that wait for the user have to survive the end of the app, and an update of it. */
class SecondPassTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val saved = SavedSecondPass(context)
    private val job = JobInfo("a.pdf", mono = true, draft = false, copies = 2, side = Side.BACK)

    @After fun clean() = saved.write(null)

    @Test fun severalPagesOnASideComeBack() {
        val pass = SecondPass("id", job, listOf(listOf(5, 6, 7, 8), listOf(9), emptyList()), SheetGrid(4, landscape = true), missing = true)
        saved.write(pass)
        assertEquals(pass, saved.read())
    }

    @Test fun recordsOfEarlierVersionsAreStillRead() {
        val old = """{"file":"id","name":"a.pdf","mono":true,"draft":false,"copies":2,"backs":[2,0],"missing":false}"""
        context.getSharedPreferences("second_pass", 0).edit().putString("pass", old).commit()
        assertEquals(SecondPass("id", job, listOf(listOf(2), emptyList())), saved.read())
    }
}
