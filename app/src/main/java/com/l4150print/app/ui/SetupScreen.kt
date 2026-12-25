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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.l4150print.app.R
import com.l4150print.app.SetupState
import com.l4150print.app.print.title
import com.l4150print.core.status.FoundPrinter

/** Searches by itself when it opens. The text field holds the address that will be used. */
@Composable
fun SetupScreen(
    current: String,
    setup: SetupState,
    onSearch: () -> Unit,
    onUse: (String) -> Unit,
    onBack: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf(current) }
    var touched by rememberSaveable { mutableStateOf(false) }
    var searched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!searched) onSearch()
        searched = true
    }
    val first = setup.found.firstOrNull()?.address
    LaunchedEffect(first) { if (first != null && !touched) typed = first }

    NarrowPage(
        bottom = {
            setup.message?.let { StateCard(null, stringResource(it), CardKind.ERROR) }
            Text(
                stringResource(R.string.ip_label),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = typed,
                onValueChange = { typed = it; touched = true },
                singleLine = true,
                enabled = !setup.checking,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColours(MaterialTheme.colorScheme.surface),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { onUse(typed) },
                modifier = Modifier.fillMaxWidth(),
            )
            MainButton(
                stringResource(if (setup.checking) R.string.checking else R.string.use_printer),
                enabled = typed.isNotBlank() && !setup.checking,
            ) { onUse(typed) }
        },
    ) {
        TitleBar(stringResource(R.string.setup_title), onBack)
        Text(
            stringResource(R.string.wifi_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        setup.found.forEach { found ->
            FoundRow(found, selected = typed.trim() == found.address) {
                typed = found.address
                touched = true
            }
        }
        if (setup.searching) {
            Text(
                stringResource(R.string.searching),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Bar(setup.progress)
        } else {
            if (setup.searched && setup.found.isEmpty()) StateCard(null, stringResource(R.string.none_found))
            SecondButton(stringResource(R.string.search_again), !setup.checking, onClick = onSearch)
        }
    }
}

@Composable
private fun FoundRow(found: FoundPrinter, selected: Boolean, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Surface(
        Modifier.fillMaxWidth().clip(shape).selectable(selected, role = Role.RadioButton, onClick = onClick),
        shape = shape,
        color = if (selected) colours.secondaryContainer else colours.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colours.primary else colours.outline),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(
                    stringResource(R.string.printer_name),
                    Modifier.weight(1f),
                    fontWeight = FontWeight.Bold,
                    color = if (selected) colours.onSecondaryContainer else colours.onSurface,
                )
                Text(
                    stringResource(found.status.condition.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colours.onSurfaceVariant,
                )
            }
            Text(found.address, style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
        }
    }
}

@Composable
fun fieldColours(back: Color, border: Color = MaterialTheme.colorScheme.outline): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = back,
    unfocusedContainerColor = back,
    errorContainerColor = back,
    unfocusedBorderColor = border,
)
