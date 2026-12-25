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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.l4150print.app.R
import com.l4150print.app.scan.ScanPage
import com.l4150print.app.scan.ScanPictures
import com.l4150print.app.scan.ScanState
import com.l4150print.core.scan.Crop
import kotlin.math.abs
import kotlin.math.min

/** One scanned page, to turn, crop, scan again or delete. */
@Composable
fun ScanPageScreen(
    page: ScanPage,
    number: Int,
    count: Int,
    pictures: ScanPictures,
    state: ScanState,
    onTurn: () -> Unit,
    onCrop: (Crop) -> Unit,
    onRescan: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    val scanning = state as? ScanState.Scanning
    var cropping by rememberSaveable(page.id) { mutableStateOf(false) }
    var ask by rememberSaveable { mutableStateOf<Int?>(null) }
    var crop by remember(page, cropping) { mutableStateOf(page.crop.turned(page.turns)) }

    BackHandler(cropping) { cropping = false }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 900.dp).fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TitleBar(stringResource(if (cropping) R.string.crop else R.string.page_of, number, count), if (cropping) ({ cropping = false }) else onBack) {
                Button({
                    if (cropping) { onCrop(crop); cropping = false } else onBack()
                }) { Text(stringResource(R.string.done), fontWeight = FontWeight.SemiBold) }
            }
            ScanProblem(state)
            if (cropping) {
                CropView(page, pictures, crop, { crop = it }, Modifier.weight(1f))
                SecondButton(stringResource(R.string.whole_page), !crop.isWhole) { crop = Crop.WHOLE }
            } else {
                ScanPicture(page, pictures, 1600, stringResource(R.string.page_number, number), Modifier.weight(1f).fillMaxSize())
                if (scanning != null) {
                    Card { ScanProgress(scanning) }
                    CancelScan(scanning, onCancel)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tool(R.string.turn, Modifier.weight(1f), onClick = onTurn)
                        Tool(R.string.crop, Modifier.weight(1f)) { cropping = true }
                        Tool(R.string.rescan, Modifier.weight(1f)) { ask = R.string.rescan }
                        Tool(R.string.delete, Modifier.weight(1f), danger = true) { ask = R.string.delete }
                    }
                }
            }
        }
    }

    when (ask) {
        R.string.rescan -> ConfirmDialog(
            stringResource(R.string.rescan_question, number), stringResource(R.string.rescan_detail), stringResource(R.string.scan),
            onConfirm = { ask = null; onRescan() }, onDismiss = { ask = null },
        )
        R.string.delete -> ConfirmDialog(
            stringResource(R.string.delete_question, number), stringResource(R.string.discard_detail), stringResource(R.string.delete),
            danger = true, onConfirm = { ask = null; onDelete() }, onDismiss = { ask = null },
        )
    }
}

@Composable
private fun Tool(label: Int, modifier: Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val colours = MaterialTheme.colorScheme
    OutlinedButton(
        onClick, modifier,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(4.dp, 16.dp),
        border = BorderStroke(1.dp, colours.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = colours.surface, contentColor = if (danger) colours.error else colours.onSurface,
        ),
    ) { Text(stringResource(label), maxLines = 1, softWrap = false) }
}

/** The whole page with a frame around the part to keep. The frame's corners, sides and middle can be dragged. */
@Composable
private fun CropView(page: ScanPage, pictures: ScanPictures, crop: Crop, onCrop: (Crop) -> Unit, modifier: Modifier) {
    val whole = page.copy(crop = Crop.WHOLE)
    val picture by produceState<Bitmap?>(pictures.cached(whole, 1600), whole) { value = pictures.picture(whole, 1600) }
    val bitmap = picture ?: return Box(modifier.fillMaxSize())
    val density = LocalDensity.current
    val current by rememberUpdatedState(crop)
    val report by rememberUpdatedState(onCrop)
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val room = with(density) { 22.dp.toPx() } // keeps the frame away from the edge of the screen, where swiping means "back"
        val scale = min((constraints.maxWidth - 2 * room) / bitmap.width, (constraints.maxHeight - 2 * room) / bitmap.height)
        val width = bitmap.width * scale
        val height = bitmap.height * scale
        val reach = with(density) { 36.dp.toPx() }
        // Touches count from everywhere around the page: a finger on an edge often lands beside it.
        val touch = Modifier.fillMaxSize().systemGestureExclusion().pointerInput(width, height) {
            var sides = 0
            detectDragGestures(
                onDragStart = { start ->
                    val at = Offset(
                        (start.x - (size.width - width) / 2).coerceIn(0f, width),
                        (start.y - (size.height - height) / 2).coerceIn(0f, height),
                    )
                    val near = { distance: Float -> distance < reach }
                    val c = current
                    val left = abs(c.left * width - at.x)
                    val right = abs(c.right * width - at.x)
                    val top = abs(c.top * height - at.y)
                    val bottom = abs(c.bottom * height - at.y)
                    sides = 0
                    if (near(min(left, right))) sides = sides or if (left <= right) LEFT else RIGHT
                    if (near(min(top, bottom))) sides = sides or if (top <= bottom) TOP else BOTTOM
                    if (sides == 0) sides = LEFT or RIGHT or TOP or BOTTOM
                },
                onDrag = { change, amount ->
                    change.consume()
                    report(current.dragged(sides, amount.x / width, amount.y / height))
                },
            )
        }
        Box(touch, contentAlignment = Alignment.Center) {
            Box(Modifier.size(with(density) { width.toDp() }, with(density) { height.toDp() })) {
                Image(bitmap.asImageBitmap(), stringResource(R.string.crop_hint), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                val frame = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxSize()) {
                    val from = Offset(crop.left * size.width, crop.top * size.height)
                    val to = Offset(crop.right * size.width, crop.bottom * size.height)
                    val shade = Color.Black.copy(alpha = 0.5f)
                    drawRect(shade, Offset.Zero, Size(size.width, from.y))
                    drawRect(shade, Offset(0f, to.y), Size(size.width, size.height - to.y))
                    drawRect(shade, Offset(0f, from.y), Size(from.x, to.y - from.y))
                    drawRect(shade, Offset(to.x, from.y), Size(size.width - to.x, to.y - from.y))
                    drawRect(frame, from, Size(to.x - from.x, to.y - from.y), style = Stroke(2.dp.toPx()))
                    val arm = min(24.dp.toPx(), min(to.x - from.x, to.y - from.y) / 3)
                    for (x in listOf(from.x, to.x)) for (y in listOf(from.y, to.y)) {
                        val inX = if (x == from.x) arm else -arm
                        val inY = if (y == from.y) arm else -arm
                        drawLine(frame, Offset(x, y), Offset(x + inX, y), 6.dp.toPx(), StrokeCap.Round)
                        drawLine(frame, Offset(x, y), Offset(x, y + inY), 6.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
    }
}

private const val LEFT = 1
private const val TOP = 2
private const val RIGHT = 4
private const val BOTTOM = 8
private const val SMALLEST = 0.05f

/** Moves the given sides, which keep a distance and stay on the page. All of them together move the frame as it is. */
private fun Crop.dragged(sides: Int, x: Float, y: Float): Crop {
    if (sides == LEFT or RIGHT or TOP or BOTTOM) {
        val dx = x.coerceIn(-left, 1 - right)
        val dy = y.coerceIn(-top, 1 - bottom)
        return Crop(left + dx, top + dy, right + dx, bottom + dy)
    }
    return Crop(
        if (sides and LEFT != 0) (left + x).coerceIn(0f, right - SMALLEST) else left,
        if (sides and TOP != 0) (top + y).coerceIn(0f, bottom - SMALLEST) else top,
        if (sides and RIGHT != 0) (right + x).coerceIn(left + SMALLEST, 1f) else right,
        if (sides and BOTTOM != 0) (bottom + y).coerceIn(top + SMALLEST, 1f) else bottom,
    )
}
