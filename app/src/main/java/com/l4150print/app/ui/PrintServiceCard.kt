/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings.ACTION_PRINT_SETTINGS
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.l4150print.app.R

/**
 * Leads to Android's printing settings, where printing from other apps can be turned on or off. No state is shown,
 * since Android does not tell an app whether its print service is on.
 */
@Composable
fun PrintServiceCard() {
    val context = LocalContext.current
    Card {
        Text(stringResource(R.string.service_title), fontWeight = FontWeight.Bold)
        Text(
            stringResource(R.string.service_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Link(R.string.service_settings, R.string.service_open) {
            try {
                context.startActivity(Intent(ACTION_PRINT_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                // Some devices leave out this settings page. There is nothing better to open instead.
            }
        }
    }
}
