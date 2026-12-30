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
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.l4150print.app.Appearance
import com.l4150print.app.CancelAt
import com.l4150print.app.JobView
import com.l4150print.app.R
import com.l4150print.app.Settings
import com.l4150print.app.print.PrintState
import com.l4150print.app.print.Reading
import com.l4150print.app.printer.SavedPrinter
import com.l4150print.core.net.RAW_PRINT_PORT
import java.text.NumberFormat

@Composable
fun SettingsScreen(
    printer: SavedPrinter?,
    reading: Reading?,
    settings: Settings,
    state: PrintState,
    onSettings: ((Settings) -> Settings) -> Unit,
    onTestPage: () -> Unit,
    onChangePrinter: () -> Unit,
    onForget: () -> Unit,
    onLicences: () -> Unit,
    onBack: () -> Unit,
    maintenance: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var askTest by rememberSaveable { mutableStateOf(false) }

    NarrowPage {
        TitleBar(stringResource(R.string.settings), onBack)
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.printer_name), Modifier.weight(1f), fontWeight = FontWeight.Bold)
                if (printer != null && state !is PrintState.Printing) reading?.let { ConditionPill(it.condition) }
            }
            if (printer == null) {
                SecondButton(stringResource(R.string.find_printer), !state.busy, onClick = onChangePrinter)
            } else {
                Value(stringResource(R.string.ip_address), printer.ip)
                Value(stringResource(R.string.mac_address), printer.mac.ifEmpty { stringResource(R.string.not_yet) })
                Value(stringResource(R.string.connection), stringResource(R.string.connection_value, RAW_PRINT_PORT))
                reading?.pageCount?.let { Value(stringResource(R.string.pages_printed), NumberFormat.getIntegerInstance().format(it)) }
                Value(stringResource(R.string.last_checked), timeText(reading?.at))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondButton(stringResource(R.string.test_page), !state.busy, Modifier.weight(1f)) { askTest = true }
                    SecondButton(stringResource(R.string.change_printer), !state.busy, Modifier.weight(1f), onClick = onChangePrinter)
                }
            }
        }
        JobCards(state)
        Card {
            Text(stringResource(R.string.appearance), fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((value, label) in listOf(
                    Appearance.SYSTEM to R.string.system, Appearance.LIGHT to R.string.light, Appearance.DARK to R.string.dark,
                )) {
                    Choice(stringResource(label), settings.appearance == value, Modifier.weight(1f)) {
                        onSettings { it.copy(appearance = value) }
                    }
                }
            }
            Text(stringResource(R.string.job_view), Modifier.padding(top = 4.dp), fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((value, label) in listOf(JobView.SIDE_ROW to R.string.job_view_row, JobView.PAGE to R.string.job_view_page)) {
                    Choice(stringResource(label), settings.jobView == value, Modifier.weight(1f)) {
                        onSettings { it.copy(jobView = value) }
                    }
                }
            }
            Text(
                stringResource(if (settings.jobView == JobView.SIDE_ROW) R.string.job_view_row_note else R.string.job_view_page_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Card {
            Text(stringResource(R.string.defaults), fontWeight = FontWeight.Bold)
            Pick(R.string.colour, listOf(R.string.colour, R.string.mono), if (settings.mono) 1 else 0) { i ->
                onSettings { it.copy(mono = i == 1) }
            }
            Pick(R.string.quality, listOf(R.string.draft, R.string.normal), if (settings.draft) 0 else 1) { i ->
                onSettings { it.copy(draft = i == 0) }
            }
            Value(stringResource(R.string.paper), stringResource(R.string.paper_value), Modifier.heightIn(min = 44.dp))
        }
        Card {
            Text(stringResource(R.string.cancel_setting), fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(stringResource(R.string.cancel_midway), settings.cancelAt == CancelAt.MIDWAY, Modifier.weight(1f)) {
                    onSettings { it.copy(cancelAt = CancelAt.MIDWAY) }
                }
                Choice(stringResource(R.string.cancel_full_page), settings.cancelAt == CancelAt.FULL_PAGE, Modifier.weight(1f)) {
                    onSettings { it.copy(cancelAt = CancelAt.FULL_PAGE) }
                }
            }
            Text(
                stringResource(
                    if (settings.cancelAt == CancelAt.MIDWAY) R.string.cancel_midway_note else R.string.cancel_full_page_note,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        maintenance()
        Card {
            // Both can change while the user is in Android's own settings.
            var notifications by remember { mutableStateOf(notificationsOn(context)) }
            var unrestricted by remember { mutableStateOf(batteryUnrestricted(context)) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                notifications = notificationsOn(context)
                unrestricted = batteryUnrestricted(context)
            }
            Text(stringResource(R.string.background), fontWeight = FontWeight.Bold)
            Link(R.string.notifications, if (notifications) R.string.on else R.string.off) {
                context.open(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, context.packageName))
            }
            Link(R.string.battery, if (unrestricted) R.string.unrestricted else R.string.optimised) {
                // The app's own page in Android's settings, where the battery entry is.
                context.open(Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            }
        }
        PrintServiceCard()
        Card { Link(R.string.licences, R.string.licence_gpl, onLicences) }
        if (printer != null) SecondButton(stringResource(R.string.forget_printer), !state.busy, danger = true, onClick = onForget)
        Text(
            stringResource(R.string.version, remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }),
            Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }

    if (askTest) {
        AlertDialog(
            onDismissRequest = { askTest = false },
            title = { Text(stringResource(R.string.test_question)) },
            text = { Text(stringResource(R.string.test_detail)) },
            confirmButton = { TextButton({ askTest = false; onTestPage() }) { Text(stringResource(R.string.print)) } },
            dismissButton = { TextButton({ askTest = false }) { Text(stringResource(R.string.not_now)) } },
        )
    }
}

@Composable
private fun timeText(at: Long?): String {
    if (at == null) return stringResource(R.string.not_yet)
    val now = System.currentTimeMillis()
    if (now - at < DateUtils.MINUTE_IN_MILLIS) return stringResource(R.string.just_now)
    return DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
}

private fun notificationsOn(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled()

private fun batteryUnrestricted(context: Context) =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

private fun Context.open(intent: Intent) = try {
    startActivity(intent)
} catch (_: ActivityNotFoundException) {
    // Some devices leave out a settings page. There is nothing better to open instead.
}
