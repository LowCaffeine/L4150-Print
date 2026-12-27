/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.l4150print.app.R
import com.l4150print.app.SaveState
import com.l4150print.app.scan.Reading

/** The end of a scan: name, format, and where it goes. */
@Composable
fun ScanSaveScreen(
    name: String,
    asPdf: Boolean,
    count: Int,
    state: SaveState,
    working: Boolean,
    reading: Reading?,
    unread: Int,
    onName: (String) -> Unit,
    onFormat: (Boolean) -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onPrint: () -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val saved = state as? SaveState.Saved
    NarrowPage(
        bottom = {
            if (saved == null) MainButton(stringResource(R.string.save_to_phone), !working, onSave)
            else MainButton(stringResource(R.string.done), !working, onDone)
            SecondButton(stringResource(R.string.share), !working, onClick = onShare)
            TextButton(onPrint, Modifier.fillMaxWidth(), !working) {
                Text(stringResource(if (asPdf) R.string.print_pdf else R.string.print_scans), fontWeight = FontWeight.SemiBold)
            }
        },
    ) {
        TitleBar(stringResource(R.string.save), onBack)
        val label = stringResource(R.string.file_name)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = name,
            onValueChange = onName,
            enabled = !working,
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = fieldColours(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.outline),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions { focus.clearFocus() },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(R.string.pdf), asPdf, Modifier.weight(1f)) { if (!working) onFormat(true) }
            Choice(stringResource(R.string.jpeg_images), !asPdf, Modifier.weight(1f)) { if (!working) onFormat(false) }
        }
        when {
            reading != null -> Card {
                Text(stringResource(R.string.reading_page, reading.page, reading.count))
                Bar((reading.page - 1f) / reading.count)
            }
            working -> Card { Text(stringResource(R.string.making_file)); Bar(null) }
            state is SaveState.Failed -> StateCard(null, stringResource(state.message), CardKind.ERROR)
            saved != null -> StateCard(stringResource(R.string.saved_in), saved.names.joinToString("\n"))
            else -> StateCard(null, pluralStringResource(if (asPdf) R.plurals.pages_in_pdf else R.plurals.pages_as_jpeg, count, count))
        }
        if (unread > 0) {
            StateCard(null, if (unread == count) stringResource(R.string.not_searchable) else pluralStringResource(R.plurals.pages_not_searchable, unread, unread))
        }
    }
}
