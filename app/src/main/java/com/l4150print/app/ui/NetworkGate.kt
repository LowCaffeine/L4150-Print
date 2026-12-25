/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.l4150print.app.print.LOCAL_NETWORK_PERMISSION

/** Returns a function that runs an action once the app may use the local network, asking if needed. */
@Composable
fun rememberNetworkGate(onRefused: () -> Unit) = rememberPermissionGate(LOCAL_NETWORK_PERMISSION, onRefused)

/** Returns a function that runs an action once [permission] is granted. Null means none is needed. */
@Composable
fun rememberPermissionGate(permission: String?, onRefused: () -> Unit): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) waiting?.invoke() else onRefused()
        waiting = null
    }
    return { action ->
        if (permission == null || context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            action()
        } else {
            waiting = action
            ask.launch(permission)
        }
    }
}

/**
 * Returns a function that asks once more for notifications if they are off, then runs an action either
 * way: without them, printing still works and can be cancelled inside the app.
 */
@Composable
fun rememberNotificationRequest(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var waiting by remember { mutableStateOf<(() -> Unit)?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        waiting?.invoke()
        waiting = null
    }
    return { action ->
        if (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            action()
        } else {
            waiting = action
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
