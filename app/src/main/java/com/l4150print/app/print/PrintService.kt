/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.print

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.Notification
import android.app.NotificationChannel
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
import com.l4150print.app.CancelAt
import com.l4150print.app.MainActivity
import com.l4150print.app.PrintApp
import com.l4150print.app.R
import com.l4150print.core.status.Condition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the app running during a job, also after it is swiped away, and shows the job as a
 * notification. The work itself is done by [PrintController].
 */
class PrintService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val controller by lazy { (application as PrintApp).controller }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var following: Job? = null
    private var alert: JobTexts? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            controller.cancel()
        } else {
            notifications.cancel(ALERT_ID)
            alert = null
        }
        // Android requires this after every start, even if the job is already over.
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, JOB_ID, jobNotification(controller.state.value), type)
        if (following == null) {
            following = scope.launch {
                controller.state.collect {
                    show(it)
                    delay(UPDATE_MS) // Android drops notification updates that come too fast
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() = scope.cancel()

    private fun show(state: PrintState) {
        if (state is PrintState.Printing) {
            notifications.notify(JOB_ID, jobNotification(state))
            val problem = if (state.progress?.condition?.problem == true) jobTexts(this, state) else null
            if (problem != alert) {
                alert = problem
                if (problem == null) notifications.cancel(ALERT_ID)
                else notifications.notify(ALERT_ID, alert(problem.title, problem.detail.orEmpty()))
            }
            return
        }
        if (controller.state.value is PrintState.Printing) return // the next job has already begun
        notifications.cancel(ALERT_ID)
        if (!appIsVisible()) {
            when (state) {
                is PrintState.Done -> alert(getString(R.string.app_name), getString(state.message))
                is PrintState.Failed -> alert(getString(R.string.problem_title), getString(state.message))
                is PrintState.TurnOver -> alert(getString(R.string.turn_title), getString(state.problem ?: R.string.turn_notification))
                else -> null
            }?.let { notifications.notify(ALERT_ID, it) }
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun jobNotification(state: PrintState): Notification {
        val text = jobTexts(this, state, withProblem = false) // problems get a notification of their own
        // A maintenance task has no percentage, so its bar just moves.
        val percent = (state as? PrintState.Printing)?.takeIf { it.job.task == null }?.progress?.percent
        return notification(PROGRESS_CHANNEL, text.title, text.detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent ?: 0, percent == null)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (state is PrintState.Printing && !state.cancelling && state.job.task == null) {
                    val cancel = Intent(this@PrintService, PrintService::class.java).setAction(ACTION_CANCEL)
                    addAction(
                        0, getString(R.string.cancel),
                        PendingIntent.getForegroundService(this@PrintService, 1, cancel, PendingIntent.FLAG_IMMUTABLE),
                    )
                }
            }
            .build()
    }

    private fun alert(title: String, text: String) = notification(ALERT_CHANNEL, title, text).setAutoCancel(true).build()

    companion object {
        const val PROGRESS_CHANNEL = "progress"
        const val ALERT_CHANNEL = "alerts"
        private const val JOB_ID = 1
        private const val ALERT_ID = 2
        private const val ACTION_CANCEL = "cancel"
        private const val UPDATE_MS = 500L

        fun createChannels(context: Context) = context.getSystemService(NotificationManager::class.java)
            .createNotificationChannels(
                listOf(
                    NotificationChannel(PROGRESS_CHANNEL, context.getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW),
                    NotificationChannel(ALERT_CHANNEL, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT),
                ),
            )

        /**
         * Android 12 and later may not allow this while the app is off screen, as for a job from another
         * app. That job runs without the notification: the system's print service keeps the process alive.
         */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, PrintService::class.java))
            } catch (_: IllegalStateException) { // ForegroundServiceStartNotAllowedException
            }
        }
    }
}

/** A notification that opens the app. */
fun Context.notification(channel: String, title: String, text: String?): NotificationCompat.Builder {
    val open = Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return NotificationCompat.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_print)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
}

fun appIsVisible(): Boolean {
    val info = RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
    return info.importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND
}

/** The words for a running job, shared by the notification and the screens. */
data class JobTexts(val title: String, val detail: String?)

fun jobTexts(context: Context, state: PrintState, withProblem: Boolean = true): JobTexts {
    val progress = (state as? PrintState.Printing)?.progress
    val problem = progress?.condition?.takeIf { it.problem }
    fun text(id: Int) = context.getString(id)
    fun explain(problem: Condition): String = listOfNotNull(
        text(problem.explanationInJob),
        // Only these two states have been seen on the L4150, so the others show what it really said.
        progress?.code?.takeIf { problem != Condition.OUT_OF_PAPER && problem != Condition.OFFLINE }
            ?.let { context.getString(R.string.printer_code, it) },
    ).joinToString(" ")
    return when {
        state !is PrintState.Printing -> JobTexts(text(R.string.contacting), null)
        state.job.task != null -> when {
            progress == null -> JobTexts(text(R.string.contacting), null)
            problem != null && withProblem -> JobTexts(text(problem.title), explain(problem))
            else -> JobTexts(
                text(if (state.job.task == MaintenanceTask.HEAD_CLEANING) R.string.head_cleaning_running else R.string.nozzle_check_running),
                text(R.string.maintenance_wait),
            )
        }
        state.cancelling && problem != null && withProblem ->
            JobTexts(context.getString(R.string.cancelling_problem, text(problem.title)), explain(problem) + " " + text(R.string.cancelling_held))
        state.cancelling && problem != null -> JobTexts(text(R.string.cancelling), null)
        progress == null -> JobTexts(text(if (state.cancelling) R.string.cancelling else R.string.contacting), null)
        state.cancelling -> JobTexts(
            text(R.string.cancelling),
            text(
                when {
                    progress.pageSent -> R.string.cancelling_page_sent
                    !progress.pageOpen -> R.string.cancelling_between
                    state.cancel == CancelAt.FULL_PAGE -> R.string.cancelling_full_page
                    else -> R.string.cancelling_detail
                },
            ),
        )
        problem != null && withProblem -> JobTexts(text(problem.title), explain(problem))
        else -> JobTexts(
            context.getString(
                when (state.job.side) {
                    null -> R.string.printing
                    Side.FRONT -> R.string.printing_front
                    Side.BACK -> R.string.printing_back
                },
                progress.sheet, progress.sheets, progress.percent,
            ),
            if (problem != null) null else text(if (progress.allSent) R.string.all_sent else R.string.stay_on_wifi),
        )
    }
}
