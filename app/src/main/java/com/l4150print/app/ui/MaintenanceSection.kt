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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.l4150print.app.MainViewModel
import com.l4150print.app.R
import com.l4150print.app.print.MaintenanceTask
import com.l4150print.app.print.PrintState
import com.l4150print.app.print.title

/** The heading Maintenance with its two buttons, in the settings above Background printing. */
@Composable
fun MaintenanceSection(enabled: Boolean, onStart: (MaintenanceTask) -> Unit) {
    // Both use something up, paper or ink, so each asks before it starts.
    var asked by rememberSaveable { mutableStateOf<MaintenanceTask?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.maintenance),
            Modifier.padding(top = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        // Both tiles get the height of the taller one, however large the text is.
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (task in MaintenanceTask.entries) {
                val note = if (task == MaintenanceTask.NOZZLE_CHECK) R.string.nozzle_check_note else R.string.head_cleaning_note
                Tile(task.title, note, enabled, Modifier.weight(1f).fillMaxHeight()) { asked = task }
            }
        }
    }
    asked?.let { task ->
        val check = task == MaintenanceTask.NOZZLE_CHECK
        Question(
            title = if (check) R.string.nozzle_check_question else R.string.head_cleaning_question,
            text = if (check) R.string.nozzle_check_detail else R.string.head_cleaning_detail,
            yes = if (check) R.string.print else R.string.head_cleaning_start,
            no = R.string.not_now,
            onYes = { asked = null; onStart(task) },
            onNo = { asked = null },
        )
    }
}

@Composable
private fun Tile(@StringRes title: Int, @StringRes note: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Surface(
        onClick,
        modifier.semantics { role = Role.Button },
        enabled,
        RoundedCornerShape(20.dp),
        color = colours.surface,
        contentColor = colours.onSurface,
        border = BorderStroke(1.dp, colours.outline),
    ) {
        Column(
            Modifier.alpha(if (enabled) 1f else 0.4f).heightIn(min = 130.dp).padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(title), fontWeight = FontWeight.Bold)
            Text(
                stringResource(note),
                Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = colours.onSurfaceVariant,
            )
        }
    }
}

/** The questions after a nozzle check or a head cleaning. Shown over any screen. */
@Composable
fun MaintenanceDialogs(model: MainViewModel, state: PrintState, toPrint: (() -> Unit) -> Unit) {
    val controller = model.controller
    val done by controller.followUp.collectAsStateWithLifecycle()
    val task = done ?: return
    if (state.busy) return // it waits for a job that came in meanwhile
    val checked = task == MaintenanceTask.NOZZLE_CHECK
    // The first question already says that cleaning uses ink, so it is not asked a second time.
    val next = if (checked) MaintenanceTask.HEAD_CLEANING else MaintenanceTask.NOZZLE_CHECK
    Question(
        title = if (checked) R.string.gaps_question else R.string.check_again_question,
        text = if (checked) R.string.gaps_detail else R.string.check_again_detail,
        yes = if (checked) R.string.gaps_clean else R.string.nozzle_check,
        no = if (checked) R.string.gaps_none else R.string.not_now,
        onYes = {
            controller.followUpAnswered()
            toPrint { model.startJob { controller.maintain(next) } }
        },
        onNo = controller::followUpAnswered,
        stayOnOutsideTap = true,
    )
}

/** [stayOnOutsideTap] is for questions that come on their own, so a stray tap does not lose them. */
@Composable
private fun Question(
    @StringRes title: Int,
    @StringRes text: Int,
    @StringRes yes: Int,
    @StringRes no: Int,
    onYes: () -> Unit,
    onNo: () -> Unit,
    stayOnOutsideTap: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onNo,
        properties = DialogProperties(dismissOnClickOutside = !stayOnOutsideTap),
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(text), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onYes) { Text(stringResource(yes)) } },
        dismissButton = { TextButton(onNo) { Text(stringResource(no)) } },
    )
}
