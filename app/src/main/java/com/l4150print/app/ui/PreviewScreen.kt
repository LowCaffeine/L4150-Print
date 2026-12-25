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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.l4150print.app.MAX_COPIES
import com.l4150print.app.OpenDocument
import com.l4150print.app.PrintOptions
import com.l4150print.app.R
import com.l4150print.app.print.PrintState
import com.l4150print.core.pages.PageChoice
import com.l4150print.core.pages.formatPageRanges

@Composable
fun PreviewScreen(
    document: OpenDocument,
    options: PrintOptions,
    state: PrintState,
    onOptions: ((PrintOptions) -> PrintOptions) -> Unit,
    onPages: () -> Unit,
    onPrint: () -> Unit,
    onBack: () -> Unit,
) {
    val pages = options.choice.pages(document.pageCount, options.customPages)
    val pager = rememberPagerState { pages.size }

    @Composable
    fun Title() = TitleBar(document.stored.name.ifEmpty { stringResource(R.string.unnamed_file) }, onBack, large = false) {
        Text(
            stringResource(R.string.page_position, (pager.currentPage + 1).coerceAtMost(pages.size), pages.size),
            Modifier.padding(start = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    @Composable
    fun Preview(modifier: Modifier) = HorizontalPager(pager, modifier, pageSpacing = 16.dp) { index ->
        pages.getOrNull(index)?.let { SheetPicture(document, it, PREVIEW_SIZE, options.mono) }
    }

    @Composable
    fun Options() {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(R.string.colour), !options.mono) { onOptions { it.copy(mono = false) } }
            Choice(stringResource(R.string.mono), options.mono) { onOptions { it.copy(mono = true) } }
        }
        Card {
            if (document.pageCount > 1) {
                OptionRow(stringResource(R.string.pages)) { Choice(pagesLabel(options, document.pageCount), false, onClick = onPages) }
            }
            OptionRow(stringResource(R.string.copies)) {
                StepButton("−", stringResource(R.string.fewer_copies), options.copies > 1) {
                    onOptions { it.copy(copies = (it.copies - 1).coerceAtLeast(1)) }
                }
                Text("${options.copies}", Modifier.widthIn(min = 24.dp), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                StepButton("+", stringResource(R.string.more_copies), options.copies < MAX_COPIES) {
                    onOptions { it.copy(copies = (it.copies + 1).coerceAtMost(MAX_COPIES)) }
                }
            }
            OptionRow(stringResource(R.string.quality)) {
                Choice(stringResource(R.string.draft), options.draft) { onOptions { it.copy(draft = true) } }
                Choice(stringResource(R.string.normal), !options.draft) { onOptions { it.copy(draft = false) } }
            }
            if (document.pageCount > 1) {
                val doubleSided = options.isDoubleSided(document.pageCount)
                CheckRow(stringResource(R.string.double_sided), options.doubleSided, enabled = pages.size > 1) { on ->
                    onOptions { it.copy(doubleSided = on) }
                }
                CheckRow(stringResource(R.string.reverse), options.reverse && !doubleSided, enabled = !doubleSided) { on ->
                    onOptions { it.copy(reverse = on) }
                }
            }
        }
    }

    @Composable
    fun PrintArea() {
        val sides = pages.size * options.copies
        val label = if (options.isDoubleSided(document.pageCount)) {
            val sheets = (pages.size + 1) / 2 * options.copies
            pluralStringResource(R.plurals.print_on_sheets, sheets, sides, sheets)
        } else {
            pluralStringResource(R.plurals.print_pages, sides, sides)
        }
        JobCards(state)
        MainButton(label, !state.busy && sides > 0, onPrint)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp && maxWidth > maxHeight) {
            // Tablets and phones on their side: preview next to the options.
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Title()
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Preview(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(
                            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) { Options() }
                        PrintArea()
                    }
                }
            }
        } else {
            val previewHeight = (maxHeight * 0.36f).coerceAtLeast(220.dp)
            NarrowPage(bottom = { PrintArea() }) {
                Title()
                Preview(Modifier.fillMaxWidth().height(previewHeight))
                Options()
            }
        }
    }
}

@Composable
private fun pagesLabel(options: PrintOptions, pageCount: Int): String = when (options.choice) {
    PageChoice.ALL -> stringResource(R.string.pages_all, pageCount)
    PageChoice.ODD -> stringResource(R.string.pages_odd, options.choice.pages(pageCount).size)
    PageChoice.EVEN -> stringResource(R.string.pages_even, options.choice.pages(pageCount).size)
    PageChoice.CUSTOM -> formatPageRanges(options.customPages).let {
        stringResource(R.string.pages_custom, if (it.length > 16) it.take(15) + "…" else it)
    }
}

@Composable
private fun OptionRow(label: String, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        content()
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange).alpha(if (enabled) 1f else 0.45f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun StepButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick,
        Modifier.semantics { contentDescription = description },
        enabled,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) { Text(symbol) }
}

private const val PREVIEW_SIZE = 1400

/** The sheet as it will print, always on white paper. */
@Composable
fun SheetPicture(document: OpenDocument, page: Int, longSide: Int, mono: Boolean, modifier: Modifier = Modifier.fillMaxSize()) {
    val picture by produceState<Result<Bitmap?>?>(document.cachedPicture(page, longSide)?.let { Result.success(it) }, document, page) {
        value = Result.success(document.picture(page, longSide))
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val loaded = picture ?: return@Box
        val bitmap = loaded.getOrNull()
        if (bitmap == null) {
            Text(stringResource(R.string.page_not_shown, page), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Image(
                bitmap.asImageBitmap(),
                stringResource(R.string.preview_of_page, page),
                Modifier.border(1.dp, MaterialTheme.colorScheme.outline),
                contentScale = ContentScale.Fit,
                colorFilter = if (mono) GREY else null,
            )
        }
    }
}

private val GREY = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
