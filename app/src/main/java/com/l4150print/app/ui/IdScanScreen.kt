/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.l4150print.app.IdCard
import com.l4150print.app.IdScanViewModel
import com.l4150print.app.MainViewModel
import com.l4150print.app.R
import com.l4150print.app.Screen
import com.l4150print.app.print.PrintState
import com.l4150print.app.scan.ScanState
import com.l4150print.core.scan.CardScan
import java.time.LocalDate
import kotlin.math.roundToInt

/** Both sides of a card on one A4 page at real size. [toPrint] asks for the permissions a print needs first. */
@Composable
fun IdScanScreens(model: MainViewModel, toPrint: (() -> Unit) -> Unit, onBack: () -> Unit) {
    val ids: IdScanViewModel = viewModel()
    val card by ids.card.collectAsStateWithLifecycle()
    val state by ids.scanner.state.collectAsStateWithLifecycle()
    val printState by model.controller.state.collectAsStateWithLifecycle()
    val printer by model.printers.saved.collectAsStateWithLifecycle()
    val whenAllowed = rememberNetworkGate { ids.scanner.refuse(R.string.no_permission) }
    val withNotifications = rememberNotificationRequest()
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { it?.let(ids::save) }
    var ask by rememberSaveable { mutableStateOf(false) }

    val activity = LocalActivity.current

    val started = card.front != null
    val back = { if (card.saving) Unit else if (started) ask = true else onBack() }
    BackHandler(started, back)

    fun scan() {
        if (printer == null) model.findPrinter() else whenAllowed { withNotifications { ids.scan() } }
    }

    val scanning = state as? ScanState.Scanning
    when {
        card.saved -> SavedCard(onDone = onBack, onAgain = ids::discard)
        card.front != null && card.back != null -> CardPreview(
            card, printState,
            onPrint = {
                if (printer == null) model.findPrinter()
                else toPrint {
                    if (!model.controller.state.value.busy) {
                        // Home first, so that the job page leads back there: the card is gone from here then.
                        model.show(Screen.HOME)
                        model.startJob(ids::print)
                    }
                }
            },
            onSave = { saveAs.launch(activity?.getString(R.string.id_file, LocalDate.now().toString()).orEmpty()) },
            onAgain = ids::discard,
            onBack = back,
        )
        else -> CardStep(card, state, scanning, onScan = ::scan, onCancel = ids.scanner::cancel, onAgain = ids::discard, onBack = back)
    }

    if (ask) {
        ConfirmDialog(
            stringResource(R.string.id_throw_title), stringResource(R.string.id_throw_detail), stringResource(R.string.id_throw),
            danger = true, onConfirm = { ask = false; onBack() }, onDismiss = { ask = false },
        )
    }
}

/** Before a side is scanned, and while it is. */
@Composable
private fun CardStep(
    card: IdCard,
    state: ScanState,
    scanning: ScanState.Scanning?,
    onScan: () -> Unit,
    onCancel: () -> Unit,
    onAgain: () -> Unit,
    onBack: () -> Unit,
) {
    val second = card.front != null
    NarrowPage(
        bottom = {
            if (scanning != null) {
                CancelScan(scanning, onCancel)
            } else {
                MainButton(stringResource(R.string.id_scan_button), onClick = onScan)
                if (second) ScanAgain(onAgain)
            }
        },
    ) {
        TitleBar(stringResource(R.string.id_scan), onBack)
        Text(
            stringResource(if (second) R.string.id_back_title else R.string.id_front_title),
            Modifier.fillMaxWidth().semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        if (scanning != null) {
            Card { ScanProgress(scanning) }
        } else {
            // The usual words for a lost connection speak of a page, which a card side is not.
            if ((state as? ScanState.Failed)?.message == R.string.scan_interrupted) {
                StateCard(null, stringResource(R.string.id_interrupted), CardKind.ERROR)
            } else {
                ScanProblem(state)
            }
            card.problem?.let { StateCard(null, stringResource(it), CardKind.ERROR) }
        }
        GlassDrawing(Modifier.align(Alignment.CenterHorizontally))
        Text(
            stringResource(if (second) R.string.id_place_back else R.string.id_place),
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The glass with its short edge at the top, and the card in the corner with the arrow mark. Which corner of
 * the printer that is, is left to the mark: the area is in [CardScan.area].
 */
@Composable
private fun GlassDrawing(modifier: Modifier) {
    val colours = MaterialTheme.colorScheme
    val description = stringResource(R.string.id_drawing)
    Canvas(modifier.size(190.dp, 250.dp).semantics { contentDescription = description }) {
        val edge = 20.dp.toPx() // room for the arrow mark
        val glass = Size(size.width - edge, (size.width - edge) * 297 / 216)
        val mm = glass.width / 216
        val corner = CornerRadius(10.dp.toPx())
        drawRoundRect(colours.surface, Offset(edge, edge), glass, corner)
        drawRoundRect(colours.outline, Offset(edge, edge), glass, corner, Stroke(2.dp.toPx()))
        val card = Offset(edge + 4 * mm, edge + 4 * mm)
        val cardSize = Size(85.6f * mm, 54 * mm)
        drawRoundRect(colours.secondaryContainer, card, cardSize, CornerRadius(3 * mm))
        drawRoundRect(colours.primary, card, cardSize, CornerRadius(3 * mm), Stroke(2.dp.toPx()))
        val arrow = Path().apply {
            moveTo(edge - 2.dp.toPx(), edge - 2.dp.toPx())
            lineTo(edge - 17.dp.toPx(), edge - 7.dp.toPx())
            lineTo(edge - 7.dp.toPx(), edge - 17.dp.toPx())
            close()
        }
        drawPath(arrow, colours.primary)
    }
}

/** The A4 page as it will be printed or saved. */
@Composable
private fun CardPreview(
    card: IdCard,
    printState: PrintState,
    onPrint: () -> Unit,
    onSave: () -> Unit,
    onAgain: () -> Unit,
    onBack: () -> Unit,
) {
    val pictures = remember(card.front, card.back) { listOfNotNull(card.front, card.back).map { it.picture.asImageBitmap() } }
    val buttons: @Composable ColumnScope.() -> Unit = {
        MainButton(stringResource(R.string.id_print), enabled = !printState.busy && !card.saving, onClick = onPrint)
        SecondButton(stringResource(if (card.saving) R.string.id_saving else R.string.id_save), enabled = !card.saving, onClick = onSave)
        ScanAgain(onAgain, enabled = !card.saving)
    }
    // On a phone held sideways pinned buttons would leave no room for the page.
    val low = LocalConfiguration.current.screenHeightDp < 480
    NarrowPage(bottom = buttons.takeUnless { low }) {
        TitleBar(stringResource(R.string.id_scan), onBack)
        Text(stringResource(R.string.id_about), color = MaterialTheme.colorScheme.onSurfaceVariant)
        card.problem?.let { StateCard(null, stringResource(it), CardKind.ERROR) }
        if (printState is PrintState.Failed) JobCards(printState)
        val description = stringResource(R.string.id_front) + ", " + stringResource(R.string.id_back)
        Canvas(
            Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(0.86f).aspectRatio(210f / 297f)
                .clip(RoundedCornerShape(8.dp)).background(Color.White)
                .semantics { contentDescription = description },
        ) {
            val inch = size.width / (210 / 25.4f)
            pictures.forEachIndexed { side, picture ->
                val (x, y) = CardScan.place(side, picture.width, picture.height)
                drawImage(
                    picture,
                    dstOffset = IntOffset((x * inch).roundToInt(), (y * inch).roundToInt()),
                    dstSize = IntSize((picture.width * inch / CardScan.DPI).roundToInt(), (picture.height * inch / CardScan.DPI).roundToInt()),
                )
            }
        }
        if (low) buttons()
    }
}

@Composable
private fun SavedCard(onDone: () -> Unit, onAgain: () -> Unit) {
    NarrowPage(
        bottom = {
            MainButton(stringResource(R.string.done), onClick = onDone)
            ScanAgain(onAgain)
        },
    ) {
        TitleBar(stringResource(R.string.id_scan), onDone)
        StateCard(null, stringResource(R.string.id_saved))
    }
}

@Composable
private fun ColumnScope.ScanAgain(onClick: () -> Unit, enabled: Boolean = true) =
    TextButton(onClick, Modifier.align(Alignment.CenterHorizontally), enabled) { Text(stringResource(R.string.id_again), fontWeight = FontWeight.Medium) }
