/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import com.l4150print.app.R
import com.l4150print.app.SCAN_RESOLUTIONS
import com.l4150print.app.ScanColour
import com.l4150print.app.Settings
import com.l4150print.app.scan.ScanPage
import com.l4150print.app.scan.ScanPictures
import com.l4150print.app.scan.ScanState
import com.l4150print.core.status.Condition

/** Before the first page: the settings and what to do. */
@Composable
fun ScanStartScreen(
    settings: Settings,
    state: ScanState,
    condition: Condition?,
    onSettings: ((Settings) -> Settings) -> Unit,
    onScan: () -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
) {
    val scanning = state as? ScanState.Scanning
    NarrowPage(
        bottom = {
            if (scanning != null) CancelScan(scanning, onCancel)
            else MainButton(stringResource(R.string.scan_page, 1), onClick = onScan)
        },
    ) {
        TitleBar(stringResource(R.string.scan), onBack)
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.printer_name), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                if (scanning == null && condition != null) ConditionPill(condition)
            }
        }
        if (scanning == null) {
            ScanProblem(state)
            Card { ScanOptions(settings, onSettings) }
            Column(
                Modifier.fillMaxWidth().padding(vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                Icon(painterResource(R.drawable.ic_scan), null, Modifier.size(88.dp), quiet)
                Text(stringResource(R.string.place_first), Modifier.widthIn(max = 280.dp), color = quiet, textAlign = TextAlign.Center)
            }
        } else {
            Card { ScanProgress(scanning) }
        }
    }
}

/** The scanned pages, with a place for the next one. */
@Composable
fun ScanPagesScreen(
    pages: List<ScanPage>,
    pictures: ScanPictures,
    settings: Settings,
    state: ScanState,
    grid: LazyGridState,
    onSettings: ((Settings) -> Settings) -> Unit,
    onScan: () -> Unit,
    onCancel: () -> Unit,
    onPage: (ScanPage) -> Unit,
    onOrder: (List<String>) -> Unit,
    onDiscard: () -> Unit,
    onFinish: () -> Unit,
    onBack: () -> Unit,
) {
    val colours = MaterialTheme.colorScheme
    val scanning = state as? ScanState.Scanning
    val low = LocalConfiguration.current.screenHeightDp < 480
    var askDiscard by rememberSaveable { mutableStateOf(false) }
    var showOptions by rememberSaveable { mutableStateOf(false) }

    // The order while a page is being dragged, and until the new one has been saved.
    var draft by remember { mutableStateOf<List<ScanPage>?>(null) }
    val order = draft ?: pages
    val latest by rememberUpdatedState(pages)
    var dragged by remember { mutableStateOf<String?>(null) }
    var corner by remember { mutableStateOf(Offset.Zero) } // of the dragged page, within the grid
    val haptics = LocalHapticFeedback.current

    fun info(id: String?): LazyGridItemInfo? = grid.layoutInfo.visibleItemsInfo.find { it.key == id }

    fun drop() {
        if (dragged != null) draft?.let { new -> onOrder(new.map { it.id }) }
        dragged = null
    }

    /** Lets the dragged page change places with the one below its middle. */
    fun settle() {
        val own = info(dragged) ?: return
        val x = corner.x + own.size.width / 2
        val y = corner.y + own.size.height / 2
        val target = grid.layoutInfo.visibleItemsInfo.find {
            x >= it.offset.x && x < it.offset.x + it.size.width && y >= it.offset.y && y < it.offset.y + it.size.height
        }
        val now = draft ?: return
        val from = now.indexOfFirst { it.id == dragged }
        val to = now.indexOfFirst { it.id == target?.key }
        if (from >= 0 && to >= 0 && from != to) draft = now.toMutableList().apply { add(to, removeAt(from)) }
    }

    LaunchedEffect(pages) { if (dragged == null) draft = null }
    LaunchedEffect(dragged) {
        // Scrolls while the page is held at the upper or lower edge.
        while (dragged != null) {
            withFrameNanos {}
            val height = info(dragged)?.size?.height ?: continue
            val view = grid.layoutInfo.viewportSize.height
            val step = if (corner.y < -height * 0.1f) -12f else if (corner.y + height > view + height * 0.1f) 12f else continue
            if (grid.scrollBy(step) != 0f) settle()
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 900.dp).fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TitleBar(pluralStringResource(R.plurals.page_count, pages.size, pages.size), onBack) {
                TextButton({ askDiscard = true }, enabled = scanning == null) {
                    Text(stringResource(R.string.discard), color = if (scanning == null) colours.error else colours.onSurfaceVariant)
                }
            }
            Text(stringResource(R.string.pages_edit_hint), style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant)
            ScanProblem(state)
            LazyVerticalGrid(
                GridCells.Adaptive(140.dp),
                Modifier.weight(1f).pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { at ->
                            val hit = grid.layoutInfo.visibleItemsInfo.find {
                                at.x >= it.offset.x && at.x < it.offset.x + it.size.width && at.y >= it.offset.y && at.y < it.offset.y + it.size.height
                            }
                            if (hit != null && hit.key != NEXT) {
                                draft = latest
                                dragged = hit.key as String
                                corner = hit.offset.toOffset()
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        },
                        onDrag = { change, amount ->
                            if (dragged != null) {
                                change.consume()
                                corner += amount
                                settle()
                            }
                        },
                        onDragEnd = ::drop,
                        onDragCancel = ::drop,
                    )
                },
                grid,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(order, key = { it.id }) { page ->
                    val held = page.id == dragged
                    val number = order.indexOf(page) + 1
                    val current by rememberUpdatedState(order)
                    fun move(by: Int): Boolean {
                        val ids = current.map { it.id }.toMutableList()
                        val from = ids.indexOf(page.id)
                        if (from + by !in ids.indices) return false
                        ids.add(from + by, ids.removeAt(from))
                        onOrder(ids)
                        return true
                    }
                    val label = stringResource(R.string.page_number, number)
                    val earlier = stringResource(R.string.move_earlier)
                    val later = stringResource(R.string.move_later)
                    Column(
                        (if (held) Modifier.zIndex(1f).graphicsLayer {
                            val place = info(page.id)?.offset?.toOffset() ?: return@graphicsLayer
                            translationX = corner.x - place.x
                            translationY = corner.y - place.y
                            scaleX = 1.04f
                            scaleY = 1.04f
                        } else Modifier.animateItem())
                            .semantics {
                                contentDescription = label
                                customActions = listOf(
                                    CustomAccessibilityAction(earlier) { move(-1) }, CustomAccessibilityAction(later) { move(1) },
                                )
                            },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(0.707f).clip(RoundedCornerShape(14.dp))
                                .background(colours.surface).border(1.dp, if (held) colours.primary else colours.outline, RoundedCornerShape(14.dp))
                                .clickable(role = Role.Button) { onPage(page) },
                            contentAlignment = Alignment.Center,
                        ) { ScanPicture(page, pictures, 500, null) }
                        Text("$number")
                    }
                }
                item(key = NEXT) {
                    val next = pages.size + 1
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(0.707f)
                            .clip(RoundedCornerShape(20.dp)).background(colours.secondaryContainer.copy(alpha = 0.5f))
                            .dashedBorder(colours.primary)
                            .clickable(scanning == null, role = Role.Button, onClick = onScan).padding(14.dp),
                        // On a phone held sideways only the top of the tile fits.
                        contentAlignment = if (low) Alignment.TopCenter else Alignment.Center,
                    ) {
                        if (scanning == null) {
                            Text(stringResource(R.string.scan_next, next), color = colours.primary, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { ScanProgress(scanning) }
                        }
                    }
                }
            }
            if (scanning != null) {
                CancelScan(scanning, onCancel)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.swap_paper), Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium, color = colours.onSurfaceVariant,
                    )
                    TextButton({ showOptions = true }) {
                        Text(stringResource(R.string.scan_summary, stringResource(settings.scanColour.label), settings.scanDpi))
                    }
                }
                MainButton(pluralStringResource(R.plurals.finish_pages, pages.size, pages.size), onClick = onFinish)
            }
        }
    }

    if (askDiscard) {
        ConfirmDialog(
            pluralStringResource(R.plurals.discard_question, pages.size, pages.size), stringResource(R.string.discard_detail),
            stringResource(R.string.discard), danger = true, onConfirm = { askDiscard = false; onDiscard() }, onDismiss = { askDiscard = false },
        )
    }
    if (showOptions) {
        AlertDialog(
            onDismissRequest = { showOptions = false },
            title = { Text(stringResource(R.string.next_pages), fontWeight = FontWeight.Bold) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { ScanOptions(settings, onSettings) } },
            confirmButton = { TextButton({ showOptions = false }) { Text(stringResource(R.string.done)) } },
        )
    }
}

private const val NEXT = "next"

/** From here on small print has enough detail for finding its text. */
private const val TEXT_DPI = 300

@get:StringRes
val ScanColour.label: Int
    get() = when (this) {
        ScanColour.AUTO -> R.string.auto
        ScanColour.COLOUR -> R.string.colour
        ScanColour.GREY -> R.string.greyscale
        ScanColour.MONO -> R.string.mono
    }

@Composable
fun ScanOptions(settings: Settings, onSettings: ((Settings) -> Settings) -> Unit) {
    Pick(R.string.colour, ScanColour.entries.map { it.label }, settings.scanColour.ordinal) { i ->
        onSettings { it.copy(scanColour = ScanColour.entries[i]) }
    }
    Text(stringResource(R.string.resolution), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (dpi in SCAN_RESOLUTIONS) {
            Choice("$dpi", settings.scanDpi == dpi, Modifier.weight(1f)) { onSettings { it.copy(scanDpi = dpi) } }
        }
    }
    if (settings.slowScan) {
        Text(stringResource(R.string.slow_scan), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Value(stringResource(R.string.size), stringResource(R.string.a4), Modifier.heightIn(min = 44.dp))
    Toggle(stringResource(R.string.searchable), settings.searchable) { on -> onSettings { it.copy(searchable = on) } }
    Text(
        stringResource(if (settings.searchable && settings.scanDpi < TEXT_DPI) R.string.searchable_dpi else R.string.searchable_note),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun ScanProgress(state: ScanState.Scanning) {
    val doing = if (state.card) R.string.id_scanning else R.string.scanning_page
    Text(stringResource(if (state.cancelling) R.string.cancelling else doing, state.page), fontWeight = FontWeight.Bold)
    Bar(null)
    if (!state.cancelling) {
        Text(
            stringResource(
                when {
                    !state.receiving -> R.string.scanner_starting
                    state.slow -> R.string.keep_lid_closed_slow
                    else -> R.string.keep_lid_closed
                },
            ),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun CancelScan(state: ScanState.Scanning, onCancel: () -> Unit) = SecondButton(
    stringResource(if (state.cancelling) R.string.cancelling else R.string.cancel_scan),
    enabled = !state.cancelling, danger = true, onClick = onCancel,
)

@Composable
fun ScanProblem(state: ScanState) {
    if (state !is ScanState.Failed) return
    val message = stringResource(state.message)
    StateCard(null, state.detail?.let { message + " " + stringResource(R.string.scanner_said, it.replace("#---", "").trim(' ', '#')) } ?: message, CardKind.ERROR)
}

@Composable
fun ConfirmDialog(title: String, detail: String, action: String, danger: Boolean = false, onConfirm: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title, fontWeight = FontWeight.Bold) },
    text = { Text(detail) },
    confirmButton = { TextButton(onConfirm) { Text(action, color = MaterialTheme.colorScheme.run { if (danger) error else primary }) } },
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
)

/** A scanned page as it will be saved. */
@Composable
fun ScanPicture(page: ScanPage, pictures: ScanPictures, longSide: Int, description: String?, modifier: Modifier = Modifier.fillMaxSize()) {
    val picture by produceState<Result<Bitmap?>?>(pictures.cached(page, longSide)?.let { Result.success(it) }, page) {
        value = Result.success(pictures.picture(page, longSide))
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val bitmap = (picture ?: return@Box).getOrNull()
        if (bitmap == null) Text(stringResource(R.string.scan_not_shown), textAlign = TextAlign.Center)
        else Image(bitmap.asImageBitmap(), description, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}
