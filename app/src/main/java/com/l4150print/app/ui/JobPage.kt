/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.l4150print.app.R
import com.l4150print.app.print.PrintState
import kotlinx.coroutines.delay

/** The running job on a page of its own, instead of [Rail] and [JobDrawer]. */
@Composable
fun JobPage(state: PrintState, onCancel: () -> Unit, onLeave: () -> Unit) {
    // Nothing to show after a restart of the app, or when the backs are not wanted. A job that is just
    // starting gets a moment to appear.
    LaunchedEffect(state) {
        if (state == PrintState.Idle) {
            delay(400)
            onLeave()
        }
    }
    // A result keeps the heading of what was running.
    var title by rememberSaveable { mutableIntStateOf(R.string.job_printing) }
    (state as? PrintState.Printing)?.let { title = it.job.title }
    NarrowPage(
        bottom = {
            if (state is PrintState.Printing) {
                CancelButton(state, onCancel)
                val leave = if (state.job.task == null) R.string.leave_job_page else R.string.maintenance_leave
                SecondButton(stringResource(leave), onClick = onLeave)
            } else {
                MainButton(stringResource(R.string.done), state !is PrintState.TurnOver, onLeave)
            }
        },
    ) {
        TitleBar(stringResource(title), onLeave)
        when (state) {
            is PrintState.Printing -> Card { JobDetails(state) }
            else -> JobCards(state)
        }
    }
}

/** Leads back to [JobPage] from the other screens. */
@Composable
fun JobStrip(state: PrintState.Printing, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val percent = state.progress?.percent.takeIf { state.job.task == null }
    Surface(color = colours.secondaryContainer, contentColor = colours.onSecondaryContainer) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(20.dp, 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (state.cancelling) R.string.cancelling else state.job.title),
                    Modifier.weight(1f), fontWeight = FontWeight.Bold,
                )
                Text(stringResource(R.string.with_chevron, percent?.let { stringResource(R.string.percent, it) }.orEmpty()))
            }
            Bar(percent?.let { it / 100f })
        }
    }
}
