/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.system

import android.os.ParcelFileDescriptor
import android.print.PrintAttributes
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import com.l4150print.app.PrintApp
import com.l4150print.app.R
import com.l4150print.app.document.DamagedFileException
import com.l4150print.app.document.PasswordProtectedException
import com.l4150print.app.document.PrintDocument
import com.l4150print.app.print.JobInfo
import com.l4150print.app.print.PrintState
import com.l4150print.app.print.canUseLocalNetwork
import com.l4150print.app.print.documentSheets
import com.l4150print.app.print.jobTexts
import com.l4150print.app.scan.ScanState
import com.l4150print.core.pages.pagesInDocument
import com.l4150print.core.pages.printOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Prints what other apps hand to Android's Print command. The jobs take turns with the app's own, since
 * [com.l4150print.app.print.PrintController] runs one at a time. Not to be confused with
 * [com.l4150print.app.print.PrintService], which shows a running job as a notification.
 *
 * Every method of a [PrintJob] has to be called on the main thread.
 */
class SystemPrintService : PrintService() {
    private val app get() = application as PrintApp
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val folder by lazy { File(filesDir, "system-jobs") }

    /** Fair, so the waiting jobs print in the order they came in. */
    private val turn = Mutex()

    private class Waiting(val work: Job) {
        /** Set once the controller has taken the job. */
        var info: JobInfo? = null
        var cancelled = false
    }

    private val jobs = HashMap<Any, Waiting>()

    override fun onCreate() {
        super.onCreate()
        // Copies of jobs during which the process ended.
        folder.listFiles()?.forEach { it.delete() }
    }

    override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession = PrinterSession(this)

    override fun onPrintJobQueued(printJob: PrintJob) {
        val id = printJob.id
        // The data has to be asked for here, on the main thread, and is read later.
        val data = printJob.document.data
        val work = scope.launch(start = CoroutineStart.LAZY) {
            try {
                print(printJob, data)
            } catch (e: CancellationException) {
                throw e
            } catch (_: PasswordProtectedException) {
                printJob.fail(getString(R.string.open_password))
            } catch (_: DamagedFileException) {
                printJob.fail(getString(R.string.open_damaged))
            } catch (_: IOException) {
                printJob.fail(getString(R.string.system_unreadable))
            } catch (_: RuntimeException) {
                printJob.fail(getString(R.string.system_unreadable))
            } catch (_: OutOfMemoryError) {
                printJob.fail(getString(R.string.no_memory))
            } finally {
                jobs.remove(id)
            }
        }
        jobs[id] = Waiting(work)
        work.start()
    }

    override fun onRequestCancelPrintJob(printJob: PrintJob) {
        val job = jobs[printJob.id]
        val info = job?.info
        if (info == null) {
            job?.work?.cancel()
            printJob.cancel()
            return
        }
        job.cancelled = true
        // The job ends properly at the printer first; print() then reports the end.
        if ((app.controller.state.value as? PrintState.Printing)?.job === info) app.controller.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun print(printJob: PrintJob, data: ParcelFileDescriptor?) {
        val file = File(folder, UUID.randomUUID().toString())
        var document: PrintDocument? = null
        var handedOver = false
        try {
            // Copied at once, also while other jobs are still printing.
            val opened = withContext(Dispatchers.IO) {
                folder.mkdirs()
                ParcelFileDescriptor.AutoCloseInputStream(data ?: throw IOException("No document")).use { input ->
                    file.outputStream().use(input::copyTo)
                }
                PrintDocument.open(file, PrintDocument.PRINT_SIZE).also { document = it }
            }
            val info = printJob.info
            val pages = pagesInDocument(info.pages?.map { it.start..it.end }.orEmpty(), opened.pageCount)
            val order = printOrder(pages, info.copies.coerceAtLeast(1), reverse = false)
            val job = JobInfo(
                info.label,
                mono = info.attributes.colorMode == PrintAttributes.COLOR_MODE_MONOCHROME,
                draft = false,
                copies = info.copies.coerceAtLeast(1),
            )
            if (turn.isLocked || app.controller.state.value.busy || app.scanner.busy) {
                printJob.setStatus(getString(R.string.system_waiting))
            }
            turn.withLock {
                val end = CompletableDeferred<PrintState>()
                while (!handedOver) {
                    combine(app.controller.state, app.scanner.state) { print, scan -> !print.busy && scan !is ScanState.Scanning }
                        .first { it }
                    if (app.printers.saved.value == null) return fail(printJob, R.string.system_no_printer)
                    // A service cannot ask for the permission.
                    if (!canUseLocalNetwork()) return fail(printJob, R.string.system_no_permission)
                    handedOver = app.controller.printSheets(
                        job,
                        // In the background, once nothing is drawn any more.
                        onEnd = { result ->
                            opened.close()
                            file.delete()
                            end.complete(result)
                        },
                    ) {
                        // Android has already laid the pages out for this paper and its margins.
                        documentSheets(opened, order, actualSize = true)
                    }
                }
                printJob.start()
                val running = jobs[printJob.id]
                running?.info = job
                val mirror = scope.launch {
                    app.controller.state.collect { if (it is PrintState.Printing && it.job === job) mirror(printJob, it) }
                }
                val result = try {
                    end.await()
                } finally {
                    mirror.cancel()
                }
                report(printJob, result, running?.cancelled == true)
            }
        } finally {
            // Once the controller has the job, the files are its until it is over.
            if (!handedOver) {
                document?.close()
                file.delete()
            }
        }
    }

    private fun fail(printJob: PrintJob, reason: Int) {
        printJob.fail(getString(reason))
    }

    private fun mirror(printJob: PrintJob, state: PrintState.Printing) {
        val progress = state.progress ?: return
        val text = jobTexts(this, state).title
        printJob.setProgress(progress.percent / 100f)
        if (progress.condition?.problem == true && !state.cancelling) {
            if (!printJob.isBlocked) printJob.block(text)
        } else {
            if (printJob.isBlocked) printJob.start()
            printJob.setStatus(text)
        }
    }

    private fun report(printJob: PrintJob, result: PrintState, cancelled: Boolean) {
        if (printJob.isBlocked) printJob.start() // only a started job can be completed
        val message = when (result) {
            is PrintState.Done -> result.message
            is PrintState.Failed -> result.message
            else -> R.string.interrupted
        }
        when {
            // A cancel that came too late still printed everything.
            message == R.string.finished || message == R.string.cancelled_too_late -> printJob.complete()
            cancelled || result is PrintState.Done -> printJob.cancel()
            else -> printJob.fail(getString(message))
        }
    }
}
