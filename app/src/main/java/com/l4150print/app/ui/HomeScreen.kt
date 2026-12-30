/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.l4150print.app.R
import com.l4150print.app.document.RecentFile
import com.l4150print.app.print.PrintState
import com.l4150print.app.print.title
import com.l4150print.app.print.explanation
import com.l4150print.app.print.title
import com.l4150print.app.printer.SavedPrinter
import com.l4150print.core.status.Condition

@Composable
fun HomeScreen(
    printer: SavedPrinter?,
    recent: List<RecentFile>,
    opening: Boolean,
    openError: Int?,
    state: PrintState,
    condition: Condition?,
    searching: Boolean,
    scannedPages: Int,
    scanning: Boolean,
    onOpen: (Uri) -> Unit,
    onOpenPerSheet: (Uri) -> Unit,
    onRecent: (RecentFile) -> Unit,
    onClearRecent: () -> Unit,
    onPrinter: () -> Unit,
    onSettings: () -> Unit,
    onSearchAgain: () -> Unit,
    onScan: () -> Unit,
    onIdScan: () -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onOpen) }
    val pdfPerSheet = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onOpenPerSheet) }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(onOpen) }

    NarrowPage {
        TitleBar(stringResource(R.string.home_title), onBack = null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                IconButton(onSettings, Modifier.size(48.dp)) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
                }
            }
        }
        Card(Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onPrinter)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.printer_name), fontWeight = FontWeight.Bold)
                    Text(
                        printer?.let { stringResource(R.string.remembered, it.ip) } ?: stringResource(R.string.printer_not_set),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state is PrintState.Printing) {
                    MaterialTheme.colorScheme.run {
                        Pill(stringResource(state.job.task?.title ?: R.string.state_printing), secondaryContainer, onSecondaryContainer)
                    }
                } else if (printer != null && condition != null) {
                    ConditionPill(condition)
                }
            }
        }
        if (printer != null && state !is PrintState.Printing) ConditionCard(condition, searching, onSearchAgain)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(stringResource(R.string.print), stringResource(R.string.print_note), main = true, enabled = !opening) { choosing = true }
                Tile(
                    stringResource(R.string.scan),
                    when {
                        scanning -> stringResource(R.string.scanning)
                        scannedPages > 0 -> pluralStringResource(R.plurals.scan_waiting, scannedPages, scannedPages)
                        else -> stringResource(R.string.scan_note)
                    },
                    main = false, enabled = true, onClick = onScan,
                )
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ShortTile(stringResource(R.string.pages_per_sheet), !opening) { pdfPerSheet.launch(arrayOf("application/pdf")) }
                ShortTile(stringResource(R.string.id_scan), true, onIdScan)
            }
        }
        if (opening) {
            Card {
                Text(stringResource(R.string.opening))
                Bar(null)
            }
        }
        openError?.let { StateCard(null, stringResource(it), CardKind.ERROR) }
        JobCards(state)
        if (recent.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.recent), Modifier.weight(1f).semantics { heading() }, fontWeight = FontWeight.Bold)
                TextButton(onClearRecent) { Text(stringResource(R.string.clear)) }
            }
            recent.forEach { RecentRow(it, !opening) { onRecent(it) } }
        }
    }

    if (choosing) {
        PrintSheet(
            onPdf = { choosing = false; pdf.launch(arrayOf("application/pdf")) },
            onPhoto = { choosing = false; photo.launch(PickVisualMediaRequest(ImageOnly)) },
            onClose = { choosing = false },
        )
    }
}

/** One of the two things the app does. */
@Composable
private fun RowScope.Tile(title: String, note: String, main: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Surface(
        onClick,
        Modifier.weight(1f).fillMaxHeight().heightIn(min = 168.dp).semantics { role = Role.Button },
        enabled,
        shape = RoundedCornerShape(24.dp),
        color = if (main) colours.primary else colours.surface,
        contentColor = if (main) colours.onPrimary else colours.onSurface,
        border = if (main) null else BorderStroke(1.dp, colours.outline),
    ) {
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(4.dp, Alignment.Bottom)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(note, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** A shortcut below the two big tiles. */
@Composable
private fun RowScope.ShortTile(title: String, enabled: Boolean, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    Surface(
        onClick,
        Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).semantics { role = Role.Button },
        enabled,
        shape = RoundedCornerShape(14.dp),
        color = colours.surface,
        contentColor = colours.onSurface,
        border = BorderStroke(1.dp, colours.outline),
    ) {
        Box(Modifier.padding(12.dp, 10.dp), Alignment.Center) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrintSheet(onPdf: () -> Unit, onPhoto: () -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(
        onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(20.dp, 24.dp, 20.dp, 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.what_printing),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            MainButton(stringResource(R.string.open_pdf), onClick = onPdf)
            SecondButton(stringResource(R.string.choose_photo), onClick = onPhoto)
            TextButton(onClose) { Text(stringResource(R.string.cancel), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

/** The states that need words when none of our jobs is running. */
@Composable
private fun ConditionCard(condition: Condition?, searching: Boolean, onSearchAgain: () -> Unit) {
    when (condition) {
        null, Condition.READY, Condition.PREPARING -> Unit
        Condition.PRINTING -> StateCard(stringResource(condition.title), stringResource(condition.explanation), CardKind.BUSY)
        Condition.OFFLINE -> StateCard(stringResource(condition.title), stringResource(condition.explanation)) {
            SecondButton(
                stringResource(if (searching) R.string.searching_again else R.string.try_again),
                enabled = !searching,
                onClick = onSearchAgain,
            )
        }
        else -> StateCard(stringResource(condition.title), stringResource(condition.explanation), CardKind.ERROR)
    }
}

@Composable
private fun RecentRow(file: RecentFile, enabled: Boolean, onClick: () -> Unit) {
    Card(Modifier.clip(RoundedCornerShape(18.dp)).clickable(enabled, onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                file.stored.name.ifEmpty { stringResource(R.string.unnamed_file) },
                Modifier.weight(1f).padding(end = 12.dp),
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
            Text(
                when {
                    file.scanned -> stringResource(R.string.scanned)
                    file.photo -> stringResource(R.string.photo)
                    else -> pluralStringResource(R.plurals.page_count, file.pages, file.pages)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
