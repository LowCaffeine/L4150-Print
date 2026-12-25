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
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.l4150print.app.OpenDocument
import com.l4150print.app.PrintOptions
import com.l4150print.app.R
import com.l4150print.core.pages.PageChoice
import com.l4150print.core.pages.PageRanges
import com.l4150print.core.pages.formatPageRanges
import com.l4150print.core.pages.parsePageRanges

/** The text field is the single source of truth; the chips and thumbnails write to it. */
@Composable
fun PagePickerScreen(
    document: OpenDocument,
    options: PrintOptions,
    onUse: (PageChoice, List<Int>) -> Unit,
    onBack: () -> Unit,
) {
    val count = document.pageCount
    var choice by rememberSaveable { mutableStateOf(options.choice) }
    var text by rememberSaveable { mutableStateOf(formatPageRanges(options.choice.pages(count, options.customPages))) }
    var lastValid by rememberSaveable { mutableStateOf(text) }
    val ranges = remember(text) { parsePageRanges(text, count) }
    // While the text has a mistake, the thumbnails keep showing the last selection that made sense.
    val selected = remember(ranges, lastValid) {
        when (ranges) {
            is PageRanges.Valid -> ranges.pages
            PageRanges.Empty -> emptyList()
            else -> (parsePageRanges(lastValid, count) as? PageRanges.Valid)?.pages.orEmpty()
        }.toSortedSet()
    }
    val focus = LocalFocusManager.current

    fun write(new: String) {
        text = new
        if (parsePageRanges(new, count).let { it is PageRanges.Valid || it == PageRanges.Empty }) lastValid = new
    }

    fun choose(new: PageChoice) {
        choice = new
        if (new != PageChoice.CUSTOM) write(formatPageRanges(new.pages(count)))
        focus.clearFocus()
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 900.dp).fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TitleBar(stringResource(R.string.pages), onBack)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(stringResource(R.string.all), choice == PageChoice.ALL) { choose(PageChoice.ALL) }
                Choice(stringResource(R.string.odd), choice == PageChoice.ODD) { choose(PageChoice.ODD) }
                Choice(stringResource(R.string.even), choice == PageChoice.EVEN) { choose(PageChoice.EVEN) }
                Choice(stringResource(R.string.custom), choice == PageChoice.CUSTOM) { choose(PageChoice.CUSTOM) }
            }
            val message = problem(ranges, count)
            Text(
                stringResource(R.string.pages_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val label = stringResource(R.string.pages_label)
            OutlinedTextField(
                value = text,
                onValueChange = { choice = PageChoice.CUSTOM; write(it) },
                supportingText = message?.let { { Text(it) } },
                isError = message != null,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = fieldColours(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
            LazyVerticalGrid(
                GridCells.Adaptive(100.dp),
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items((1..count).toList(), key = { it }) { page ->
                    Thumbnail(document, page, page in selected) { on ->
                        choice = PageChoice.CUSTOM
                        write(formatPageRanges(if (on) selected + page else selected - page))
                        focus.clearFocus()
                    }
                }
            }
            if (selected.isNotEmpty()) {
                Text(
                    selectedText(selected.toList()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            MainButton(
                pluralStringResource(R.plurals.use_pages, selected.size, selected.size),
                enabled = ranges is PageRanges.Valid,
            ) { onUse(choice, selected.toList()) }
        }
    }
}

@Composable
private fun selectedText(pages: List<Int>): String = when {
    pages.size == 1 -> stringResource(R.string.selected_one, pages[0])
    pages.size <= 8 -> stringResource(R.string.selected_few, pages.dropLast(1).joinToString(), pages.last())
    else -> stringResource(R.string.selected, formatPageRanges(pages).replace(",", ", "))
}

@Composable
private fun problem(ranges: PageRanges, pageCount: Int): String? = when (ranges) {
    is PageRanges.Valid -> null
    PageRanges.Empty -> stringResource(R.string.pages_none)
    is PageRanges.NotUnderstood ->
        if (ranges.part.isEmpty()) stringResource(R.string.pages_gap) else stringResource(R.string.pages_unclear, ranges.part)
    is PageRanges.NoSuchPage -> pluralStringResource(R.plurals.pages_missing, pageCount, ranges.page, pageCount)
    is PageRanges.Backwards -> stringResource(R.string.pages_backwards, ranges.part)
}

@Composable
private fun Thumbnail(document: OpenDocument, page: Int, selected: Boolean, onChange: (Boolean) -> Unit) {
    val colours = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val description = stringResource(R.string.page_number, page)
    Column(
        Modifier.clip(shape)
            .background(if (selected) colours.secondaryContainer else colours.surface)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colours.primary else colours.outline), shape)
            .toggleable(selected, role = Role.Checkbox, onValueChange = onChange)
            .semantics { contentDescription = description }
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SheetPicture(document, page, THUMBNAIL_SIZE, mono = false, Modifier.fillMaxWidth().aspectRatio(0.707f))
        Text(
            if (selected) "$page ✓" else "$page",
            color = if (selected) colours.primary else colours.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

private const val THUMBNAIL_SIZE = 400
