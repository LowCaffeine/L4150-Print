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
    NarrowPage(
        bottom = {
            if (state is PrintState.Printing) {
                CancelButton(state, onCancel)
                SecondButton(stringResource(R.string.leave_job_page), onClick = onLeave)
            } else {
                MainButton(stringResource(R.string.done), state !is PrintState.TurnOver, onLeave)
            }
        },
    ) {
        TitleBar(stringResource((state as? PrintState.Printing)?.job?.title ?: R.string.job_printing), onLeave)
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
    val percent = state.progress?.percent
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
