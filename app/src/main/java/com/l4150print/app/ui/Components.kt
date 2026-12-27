/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.l4150print.app.R
import com.l4150print.app.print.PrintState
import com.l4150print.app.print.jobTexts
import com.l4150print.app.print.title
import com.l4150print.core.status.Condition

/** A scrolling column that stays readable on wide screens. [bottom] stays in view below it. */
@Composable
fun NarrowPage(bottom: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
            if (bottom != null) {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp, 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = bottom,
                )
            }
        }
    }
}

@Composable
fun TitleBar(title: String, onBack: (() -> Unit)?, large: Boolean = true, end: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
        }
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        end()
    }
}

enum class CardKind { PLAIN, ERROR, BUSY }

@Composable
fun Card(
    modifier: Modifier = Modifier,
    kind: CardKind = CardKind.PLAIN,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = when (kind) {
            CardKind.PLAIN -> colours.surface
            CardKind.ERROR -> colours.errorContainer
            CardKind.BUSY -> MaterialTheme.extra.busy
        },
        contentColor = colours.onSurface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** A state of the printer or a job, read out when it changes. */
@Composable
fun StateCard(title: String?, detail: String?, kind: CardKind = CardKind.PLAIN, action: @Composable () -> Unit = {}) {
    Card(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, kind) {
        title?.let {
            Text(
                it,
                fontWeight = FontWeight.Bold,
                color = when (kind) {
                    CardKind.PLAIN -> MaterialTheme.colorScheme.onSurface
                    CardKind.ERROR -> MaterialTheme.extra.errorTitle
                    CardKind.BUSY -> MaterialTheme.extra.busyTitle
                },
            )
        }
        detail?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.run { if (kind == CardKind.PLAIN && title != null) onSurfaceVariant else onSurface },
            )
        }
        action()
    }
}

@Composable
fun MainButton(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled) {
        Text(text, fontWeight = FontWeight.SemiBold)
    }

@Composable
fun SecondButton(
    text: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier.fillMaxWidth(),
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    OutlinedButton(
        onClick,
        modifier.heightIn(min = 48.dp),
        enabled,
        border = BorderStroke(1.dp, if (danger && enabled) colours.error.copy(alpha = 0.6f) else colours.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colours.surface,
            contentColor = if (danger) colours.error else colours.onSurface,
        ),
    ) { Text(text, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
}

/** One of a group of choices, such as Colour or Black and white. */
@Composable
fun Choice(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Surface(
        modifier.clip(shape).selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = shape,
        color = if (selected) colours.secondaryContainer else colours.surface,
        contentColor = if (selected) colours.onSecondaryContainer else colours.onSurface,
        border = BorderStroke(1.dp, if (selected) colours.primary else colours.outline),
    ) {
        Text(
            text,
            Modifier.padding(PaddingValues(14.dp, 13.dp)),
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
    }
}

/** A progress bar as in the design. Moves by itself while [share] is unknown. */
@Composable
fun Bar(share: Float?) {
    val colours = MaterialTheme.colorScheme
    val modifier = Modifier.fillMaxWidth().height(8.dp)
    if (share == null) {
        LinearProgressIndicator(modifier, color = colours.primary, trackColor = MaterialTheme.extra.track, gapSize = 0.dp)
    } else {
        LinearProgressIndicator(
            { share }, modifier,
            color = colours.primary, trackColor = MaterialTheme.extra.track, gapSize = 0.dp, drawStopIndicator = {},
        )
    }
}

/** The printer's state as a small coloured label. */
@Composable
fun ConditionPill(condition: Condition) {
    val colours = MaterialTheme.colorScheme
    val extra = MaterialTheme.extra
    val (back, front) = when {
        condition == Condition.READY -> extra.ready to extra.onReady
        condition == Condition.OFFLINE -> extra.hint to colours.onSurfaceVariant
        condition.problem -> colours.errorContainer to extra.errorTitle
        else -> extra.busy to extra.busyTitle
    }
    Pill(stringResource(condition.title), back, front)
}

@Composable
fun Pill(text: String, back: Color, front: Color) = Text(
    "● $text",
    Modifier.background(back, CircleShape).padding(10.dp, 4.dp),
    color = front,
    style = MaterialTheme.typography.labelLarge,
)

/** What needs saying about the job on the current screen: a problem, a cancel, or the last result. */
@Composable
fun JobCards(state: PrintState) {
    when (state) {
        PrintState.Idle, is PrintState.TurnOver -> Unit
        is PrintState.Done -> StateCard(null, stringResource(state.message))
        is PrintState.Failed -> StateCard(null, stringResource(state.message), CardKind.ERROR)
        is PrintState.Printing -> {
            val problem = state.progress?.condition?.problem == true
            if (problem || state.cancelling) {
                val texts = jobTexts(LocalContext.current, state)
                StateCard(texts.title, texts.detail, if (problem) CardKind.ERROR else CardKind.PLAIN)
            }
        }
    }
}

/** A label with its value at the end of the row. */
@Composable
fun Value(label: String, value: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A [Value] to tap. */
@Composable
fun Link(label: Int, value: Int, onClick: () -> Unit) = Value(
    stringResource(label), stringResource(R.string.with_chevron, stringResource(value)),
    Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp),
)

/** A label with a switch at the end of the row. */
@Composable
fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 44.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(
        label, Modifier.weight(1f),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Switch(on, onCheckedChange = null)
}

/** A row that opens a menu of [choices]. */
@Composable
fun Pick(label: Int, choices: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Link(label, choices[selected]) { open = true }
        Box(Modifier.align(Alignment.CenterEnd)) {
            DropdownMenu(open, { open = false }) {
                choices.forEachIndexed { index, text ->
                    DropdownMenuItem(
                        { Text(stringResource(text), fontWeight = if (index == selected) FontWeight.Bold else null) },
                        { open = false; onPick(index) },
                    )
                }
            }
        }
    }
}

/** The outline of a place for something that is still missing. */
fun Modifier.dashedBorder(colour: Color): Modifier {
    return drawBehind {
        val dash = 4.dp.toPx()
        drawRoundRect(
            colour,
            cornerRadius = CornerRadius(20.dp.toPx()),
            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))),
        )
    }
}
