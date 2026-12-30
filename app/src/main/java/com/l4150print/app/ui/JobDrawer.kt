/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.l4150print.app.R
import com.l4150print.app.print.JobInfo
import com.l4150print.app.print.PrintState
import com.l4150print.app.print.Side
import com.l4150print.app.print.jobTexts
import com.l4150print.app.print.title

/** The slim bar at the right edge that fills from the bottom while a job runs. */
@Composable
fun Rail(percent: Int?, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val description = stringResource(R.string.show_drawer)
    Column(
        Modifier.width(40.dp).fillMaxHeight().padding(vertical = 12.dp)
            .clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp))
            .background(MaterialTheme.extra.railTrack)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (percent == null) return@Column // nothing to measure: the bar is only there to open the drawer
        val label = @Composable { colour: Color ->
            Text(
                stringResource(R.string.percent, percent),
                Modifier.padding(vertical = 8.dp),
                color = colour,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        // The label sits at the top of the filled part, or above it while that is still too low.
        val inside = percent >= 10
        if (percent < 100) {
            Box(Modifier.weight(100f - percent).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                if (!inside) label(colours.onSecondaryContainer)
            }
        }
        if (percent > 0) {
            Box(Modifier.weight(percent.toFloat()).fillMaxWidth().background(colours.primary), contentAlignment = Alignment.TopCenter) {
                if (inside) label(colours.onPrimary)
            }
        }
    }
}

/** The running job in full, sliding in over the current screen. */
@Composable
fun JobDrawer(state: PrintState, open: Boolean, onHide: () -> Unit, onCancel: () -> Unit) {
    val job = state as? PrintState.Printing
    val hide = stringResource(R.string.hide_drawer)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        val width = minOf(maxWidth * 0.72f, 340.dp)
        AnimatedVisibility(open && job != null, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f))
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = hide, onClick = onHide),
            )
        }
        AnimatedVisibility(open && job != null, enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
            // While it slides out there is no job any more; it then keeps only its background.
            Surface(
                Modifier.width(width).fillMaxHeight(),
                shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
            ) { if (job != null) DrawerContent(job, onHide, onCancel) }
        }
    }
}

@Composable
private fun DrawerContent(state: PrintState.Printing, onHide: () -> Unit, onCancel: () -> Unit) {
    Column(Modifier.safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.printer_name),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(state.job.title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            JobDetails(state)
        }
        CancelButton(state, onCancel)
        SecondButton(stringResource(R.string.hide_drawer), onClick = onHide)
    }
}

@get:StringRes
val JobInfo.title: Int
    get() = task?.title ?: when (side) {
        null -> R.string.job_printing
        Side.FRONT -> R.string.job_fronts
        Side.BACK -> R.string.job_backs
    }

@Composable
fun CancelButton(state: PrintState.Printing, onCancel: () -> Unit) {
    if (state.job.task != null) return // a maintenance command cannot be taken back
    SecondButton(
        stringResource(if (state.cancelling) R.string.cancelling else R.string.cancel_print),
        enabled = !state.cancelling, danger = true, onClick = onCancel,
    )
}

/** How far the job is, what it prints, and what needs saying about it. */
@Composable
fun JobDetails(state: PrintState.Printing) {
    val colours = MaterialTheme.colorScheme
    val progress = state.progress
    val job = state.job
    if (job.task != null) {
        // The printer says nothing about how far it is, and there are no pages or options to show.
        val texts = jobTexts(LocalContext.current, state)
        Bar(null)
        if (progress?.condition?.problem == true) StateCard(texts.title, texts.detail, CardKind.ERROR) else Hint(texts.title, texts.detail)
        return
    }
    if (progress != null) {
        Text(
            stringResource(R.string.percent, progress.percent),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            color = colours.primary,
        )
        Text(
            stringResource(
                when (job.side) {
                    null -> R.string.job_page
                    Side.FRONT -> R.string.job_front
                    Side.BACK -> R.string.job_back
                },
                progress.sheet, progress.sheets,
            ),
        )
    }
    Bar(progress?.let { it.percent / 100f })
    Column {
        Text(
            job.name.ifEmpty { stringResource(R.string.unnamed_file) },
            style = MaterialTheme.typography.bodyMedium,
            color = colours.onSurfaceVariant,
        )
        Text(
            pluralStringResource(
                R.plurals.job_options, job.copies,
                stringResource(if (job.mono) R.string.mono else R.string.colour),
                stringResource(if (job.draft) R.string.draft else R.string.normal),
                job.copies,
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = colours.onSurfaceVariant,
        )
    }
    val texts = jobTexts(LocalContext.current, state)
    when {
        progress?.condition?.problem == true -> StateCard(texts.title, texts.detail, CardKind.ERROR)
        state.cancelling || progress == null -> Hint(texts.title, texts.detail)
        else -> Hint(null, texts.detail)
    }
}

@Composable
private fun Hint(title: String?, detail: String?) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.extra.hint) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            title?.let { Text(it, fontWeight = FontWeight.Bold) }
            detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

/** Between the two halves of a double-sided job. Only its buttons close it: a stray tap must not lose the backs. */
@Composable
fun TurnOverDialog(state: PrintState.TurnOver, onDone: () -> Unit, onSkip: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.turn_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.problem?.let { StateCard(null, stringResource(it), CardKind.ERROR) }
                Text(pluralStringResource(R.plurals.turn_printed, state.sheets, state.sheets))
                if (state.missing) StateCard(null, stringResource(R.string.turn_missing), CardKind.ERROR)
                listOf(stringResource(R.string.turn_take), stringResource(R.string.turn_insert)).forEachIndexed { index, step -> Text("${index + 1}. $step", color = MaterialTheme.colorScheme.onSurface) }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MainButton(stringResource(R.string.done), onClick = onDone)
                SecondButton(stringResource(R.string.skip_backs), onClick = onSkip)
            }
        },
    )
}
