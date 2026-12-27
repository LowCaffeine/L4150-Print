/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.l4150print.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the APK contains and the licence it comes under. The texts are in the assets. */
private enum class Licence(@param:StringRes val part: Int, @param:StringRes val licence: Int, val file: String) {
    APP(R.string.app_name, R.string.licence_gpl, "licenses/GPL-3.0.txt"),
    PDFIUM(R.string.part_pdfium, R.string.licence_several, "licenses/PDFium.txt"),
    PDFIUM_ANDROID(R.string.part_pdfium_android, R.string.licence_apache, "licenses/PdfiumAndroidKt.txt"),
    PADDLE(R.string.part_paddle, R.string.licence_apache, "licenses/PaddleOCR.txt"),
    ONNX(R.string.part_onnx, R.string.licence_mit, "licenses/ONNX-Runtime.txt"),
    ANDROIDX(R.string.part_androidx, R.string.licence_apache, "licenses/Apache-2.0.txt"),
    FIGTREE(R.string.part_figtree, R.string.licence_ofl, "Figtree-OFL.txt"),
}

@Composable
fun LicencesScreen(onBack: () -> Unit) {
    var open by rememberSaveable { mutableStateOf<Licence?>(null) }
    val shown = open
    if (shown != null) {
        BackHandler { open = null }
        LicenceText(shown) { open = null }
        return
    }
    NarrowPage {
        TitleBar(stringResource(R.string.licences), onBack)
        Card {
            Text(stringResource(R.string.licence_notice))
            Text(stringResource(R.string.licence_epson))
            Text(stringResource(R.string.licence_credits))
            Text(
                stringResource(R.string.not_epson),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Card { for (licence in Licence.entries) Link(licence.part, licence.licence) { open = licence } }
    }
}

@Composable
private fun LicenceText(licence: Licence, onBack: () -> Unit) {
    val context = LocalContext.current
    val paragraphs by produceState(emptyList<String>(), licence) {
        value = withContext(Dispatchers.IO) { context.paragraphs(licence.file) }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 700.dp).fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TitleBar(stringResource(licence.part), onBack, large = false)
            SelectionContainer(Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(paragraphs) { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}

/** The texts have line breaks for a wide screen. Long lines are joined here, so that they fit any width. */
private fun Context.paragraphs(file: String): List<String> =
    assets.open(file).bufferedReader().use { it.readText() }.split(Regex("\\n[ \\t]*\\n")).mapNotNull { block ->
        buildString {
            var joins = false
            for (line in block.lines().map(String::trim).filter(String::isNotEmpty)) {
                if (isNotEmpty()) append(if (joins && !BULLET.containsMatchIn(line)) ' ' else '\n')
                append(line)
                joins = line.length > 45
            }
        }.takeIf(String::isNotEmpty)
    }

private val BULLET = Regex("^([*#=-]|\\(?[0-9a-z]{1,2}[.)] )|^Copyright ")
