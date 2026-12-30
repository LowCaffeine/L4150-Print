/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.scan

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.l4150print.app.PrintApp
import com.l4150print.app.R
import com.l4150print.app.print.PrintService
import com.l4150print.app.print.appIsVisible
import com.l4150print.app.print.notification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps the app running during a scan. The work itself is done by [ScanController]. */
class ScanService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val controller by lazy { (application as PrintApp).scanner }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var following: Job? = null
    private var page = 0
    private var card = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) controller.cancel() else notifications.cancel(RESULT_ID)
        // Android requires this after every start, even if the scan is already over.
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, SCAN_ID, scanning(controller.state.value), type)
        if (following == null) following = scope.launch { controller.state.collect(::show) }
        return START_NOT_STICKY
    }

    override fun onDestroy() = scope.cancel()

    private fun show(state: ScanState) {
        if (state is ScanState.Scanning) {
            page = state.page
            card = state.card
            notifications.notify(SCAN_ID, scanning(state))
            return
        }
        if (!appIsVisible()) {
            val text = if (state is ScanState.Failed) getString(state.message) else getString(R.string.scan_over)
            notifications.notify(
                RESULT_ID,
                notification(PrintService.ALERT_CHANNEL, getString(R.string.scan), text).setAutoCancel(true).build(),
            )
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun scanning(state: ScanState): Notification {
        val now = state as? ScanState.Scanning
        val doing = if (now?.card ?: card) R.string.id_scanning else R.string.scanning_page
        val title = getString(if (now?.cancelling == true) R.string.cancelling else doing, now?.page ?: page)
        return notification(PrintService.PROGRESS_CHANNEL, title, null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (now?.cancelling == false) {
                    val cancel = Intent(this@ScanService, ScanService::class.java).setAction(ACTION_CANCEL)
                    addAction(
                        0, getString(R.string.cancel),
                        PendingIntent.getForegroundService(this@ScanService, 2, cancel, PendingIntent.FLAG_IMMUTABLE),
                    )
                }
            }
            .build()
    }

    companion object {
        private const val SCAN_ID = 3
        private const val RESULT_ID = 4
        private const val ACTION_CANCEL = "cancel"

        /** Call while the app is on screen: Android does not allow it from the background. */
        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, ScanService::class.java))
    }
}
