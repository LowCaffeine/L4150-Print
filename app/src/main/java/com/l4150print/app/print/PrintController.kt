/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.print

import android.app.Application
import android.net.Network
import android.os.SystemClock
import androidx.annotation.StringRes
import com.l4150print.app.CancelAt
import com.l4150print.app.R
import com.l4150print.app.SettingsStore
import com.l4150print.app.document.DocumentStore
import com.l4150print.app.document.PrintDocument
import com.l4150print.app.document.StoredFile
import com.l4150print.app.printer.PrinterStore
import com.l4150print.core.escpr.ColourMode
import com.l4150print.core.escpr.PageLayout
import com.l4150print.core.escpr.PageNotDrawnException
import com.l4150print.core.escpr.PageSource
import com.l4150print.core.escpr.Quality
import com.l4150print.core.escpr.encodeJob
import com.l4150print.core.escpr.JobChunk
import com.l4150print.core.escpr.headCleaningJob
import com.l4150print.core.escpr.nozzleCheckJob
import com.l4150print.core.job.MaintenanceEnd
import com.l4150print.core.job.MaintenanceTracker
import com.l4150print.core.job.JobEnd
import com.l4150print.core.job.JobProgress
import com.l4150print.core.job.JobTracker
import com.l4150print.core.net.PrinterUnreachableException
import com.l4150print.core.net.RawPrintClient
import com.l4150print.core.pages.DoubleSided
import com.l4150print.core.pages.SheetGrid
import com.l4150print.core.status.Condition
import com.l4150print.core.status.PrinterStatus
import com.l4150print.core.status.StatusClient
import com.l4150print.core.status.StatusTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Which half of a double-sided job is being printed. */
enum class Side { FRONT, BACK }

/** What the printer can be asked to do besides printing pages. */
enum class MaintenanceTask { NOZZLE_CHECK, HEAD_CLEANING }

@get:StringRes
val MaintenanceTask.title: Int
    get() = if (this == MaintenanceTask.NOZZLE_CHECK) R.string.nozzle_check else R.string.head_cleaning

/** What a job was started with, for showing it. [task] is set if it is not a normal print. */
data class JobInfo(
    val name: String,
    val mono: Boolean,
    val draft: Boolean,
    val copies: Int = 1,
    val side: Side? = null,
    val task: MaintenanceTask? = null,
)

sealed interface PrintState {
    data object Idle : PrintState

    /** [progress] is null until the printer has answered, and [cancel] until the user cancels. */
    data class Printing(val job: JobInfo, val progress: JobProgress? = null, val cancel: CancelAt? = null) : PrintState {
        val cancelling get() = cancel != null
    }

    /**
     * The fronts of a double-sided job are printed and the user has to turn the [sheets] over.
     * [missing] means the printer counted too few pages. [problem] says why the backs could not be started.
     */
    data class TurnOver(
        val sheets: Int,
        val missing: Boolean,
        @param:StringRes val problem: Int? = null,
    ) : PrintState

    data class Done(@param:StringRes val message: Int) : PrintState
    data class Failed(@param:StringRes val message: Int) : PrintState

    /** No other job can start. */
    val busy get() = this is Printing || this is TurnOver
}

/** What the printer said last, and when (by the clock on the wall). */
class Reading(val condition: Condition, val pageCount: Long?, val at: Long?)

/**
 * Runs jobs, one at a time. Lives as long as the app's process, which [PrintService] keeps alive
 * during a job, so every screen can close meanwhile.
 */
class PrintController(
    private val app: Application,
    private val printers: PrinterStore,
    private val settings: SettingsStore,
    private val documents: DocumentStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saved = SavedSecondPass(app)

    /** The backs of the double-sided job in progress. Also survives the end of the process. */
    @Volatile private var secondPass: SecondPass? = saved.read()?.takeIf { documents.find(it.file, it.job.name) != null }

    private val _state = MutableStateFlow<PrintState>(secondPass?.turnOver() ?: PrintState.Idle)
    val state = _state.asStateFlow()

    private val _followUp = MutableStateFlow<MaintenanceTask?>(null)

    /** The task that ended well and whose question the user has not answered yet. Kept here, so it outlives the screens. */
    val followUp = _followUp.asStateFlow()

    fun followUpAnswered() {
        _followUp.value = null
    }

    private val _searching = MutableStateFlow(false)

    /** Whether the remembered printer is being looked for at other addresses. */
    val searching = _searching.asStateFlow()

    /** The stored file that a double-sided job still needs. */
    val waitingFile: String? get() = secondPass?.file

    @Volatile private var cancelAt: CancelAt? = null
    @Volatile private var searchNow = false

    /** How far a job came. */
    private class Run {
        @Volatile var sending = false
        var finished = false
        var missing = false
    }

    fun printTestPage(mono: Boolean) {
        val job = JobInfo(app.getString(R.string.test_page), mono, draft = false)
        start(job) { network, run -> runJob(network, run, listOf(CanvasPageSource(draw = TestPage()::draw)), job) }
    }

    /**
     * Prints what [sheets] draws, each at 360 dpi in the printable area of [PageLayout.A4]. [sheets] is called in
     * the background. [onEnd] gets the result once nothing is drawn any more, so its files can be deleted then.
     * Returns false, without calling either, if another job is in progress.
     */
    fun printSheets(job: JobInfo, onEnd: (PrintState) -> Unit = {}, sheets: () -> List<PageSource>): Boolean =
        start(job, then = { result, _ -> onEnd(result); result }) { network, run -> runJob(network, run, sheets(), job) }

    /** Runs a nozzle check or a head cleaning. It counts as a job, so nothing else can start meanwhile. */
    fun maintain(task: MaintenanceTask) {
        val job = JobInfo(app.getString(task.title), mono = false, draft = false, task = task)
        if (start(job) { network, run -> runMaintenance(network, run, task) }) _followUp.value = null
    }

    /** [sides] are the page numbers (from 1) on each sheet, placed as [grid] says, in printing order. */
    fun print(file: StoredFile, sides: List<List<Int>>, job: JobInfo, grid: SheetGrid = SheetGrid.SINGLE): Boolean =
        start(job) { network, run -> runDocument(network, run, file, sides, grid, job) }

    /** Prints the fronts, then waits in [PrintState.TurnOver] for [printBacks]. */
    @Synchronized
    fun printDoubleSided(file: StoredFile, sides: DoubleSided<List<Int>>, job: JobInfo, grid: SheetGrid = SheetGrid.SINGLE) {
        if (_state.value.busy) return
        secondPass = SecondPass(file.file.name, job.copy(side = Side.BACK), sides.backs.map { it.orEmpty() }, grid)
        val fronts = job.copy(side = Side.FRONT)
        start(fronts, then = { result, run ->
            val pass = secondPass
            if (run.finished && pass != null) {
                val now = pass.copy(missing = run.missing)
                secondPass = now
                saved.write(now)
                now.turnOver()
            } else {
                secondPass = null
                result
            }
        }) { network, run -> runDocument(network, run, file, sides.fronts, grid, fronts) }
    }

    /** The user has turned the stack over. */
    @Synchronized
    fun printBacks() {
        if (_state.value !is PrintState.TurnOver) return
        val pass = secondPass ?: return skipBacks()
        val file = documents.find(pass.file, pass.job.name)
        if (file == null) {
            skipBacks()
            _state.value = PrintState.Failed(R.string.file_gone)
            return
        }
        _state.value = PrintState.Idle
        start(pass.job, then = { result, run ->
            if (!run.sending) {
                // Nothing reached the printer, so the prompt comes back and the user can try again.
                pass.turnOver((result as? PrintState.Failed)?.message)
            } else {
                secondPass = null
                if (run.finished && !run.missing) PrintState.Done(R.string.finished_both) else result
            }
        }) { network, run -> runDocument(network, run, file, pass.backs, pass.grid, pass.job) }
    }

    /** Ends a double-sided job after its fronts. */
    @Synchronized
    fun skipBacks() {
        if (_state.value !is PrintState.TurnOver) return
        secondPass = null
        saved.write(null)
        _state.value = PrintState.Idle
    }

    /** Ends the job properly at the printer. It stays in progress until the printer is at rest. */
    @Synchronized
    fun cancel() {
        val now = _state.value as? PrintState.Printing ?: return
        if (now.cancelling || now.job.task != null) return // a maintenance command cannot be taken back
        cancelAt = settings.settings.value.cancelAt
        _state.value = now.copy(cancel = cancelAt)
    }

    /** Removes the result of the last job, but not a job in progress. */
    @Synchronized
    fun clearResult() {
        if (!_state.value.busy) _state.value = PrintState.Idle
    }

    /** Shows why a job was not started. */
    @Synchronized
    fun refuse(@StringRes reason: Int) {
        val now = _state.value
        if (now is PrintState.TurnOver) _state.value = now.copy(problem = reason)
        else if (!now.busy) _state.value = PrintState.Failed(reason)
    }

    fun permissionRefused() = refuse(R.string.no_permission)

    /** Looks for an offline printer at other addresses at once, instead of at the next turn. */
    fun searchAgain() {
        searchNow = true
    }

    /**
     * What the printer is doing, asked every few seconds while collected and no job of ours is running.
     * Null while unknown. [Condition.PRINTING] means a job from another device. If the printer is gone,
     * or another device has its address now, it is looked for on the network once a minute.
     */
    fun watch(): Flow<Reading?> = flow {
        var ip: String? = null
        var tracker = StatusTracker()
        var answeredAt: Long? = null
        var searchedAt = 0L
        searchNow = true
        while (true) {
            val printer = printers.saved.value
            if (ip != printer?.ip) {
                ip = printer?.ip
                tracker = StatusTracker()
                answeredAt = null
                searchNow = true
                emit(null)
            }
            val address = ip
            if (_state.value is PrintState.Printing || address == null || !app.canUseLocalNetwork()) {
                delay(RETRY_MS)
                continue
            }
            // Without Wi-Fi this counts as a miss, like any other missing reply.
            val look = app.onLocalNetwork { network -> Look(printers.client(network, address).ask(), printers) }
            if (_state.value is PrintState.Printing) continue
            val condition = if (look?.otherDevice == true) Condition.OFFLINE else tracker.add(look?.answer, now())
            if (look?.answer != null) answeredAt = System.currentTimeMillis()
            emit(condition?.let { Reading(it, tracker.last?.pageCount, answeredAt) })
            if (condition == Condition.OFFLINE && look != null && (searchNow || now() - searchedAt >= SEARCH_MS)) {
                searchNow = false
                _searching.value = true
                try {
                    app.onLocalNetwork { network -> printers.findAgain(network) }
                } finally {
                    _searching.value = false
                }
                searchedAt = now()
            } else {
                delay(if (look?.answer == null) RETRY_MS else WATCH_MS)
            }
        }
    }.flowOn(Dispatchers.IO)

    /** One question to the saved address. [answer] is only set if the remembered printer gave it. */
    private class Look(reply: PrinterStatus?, printers: PrinterStore) {
        val otherDevice = reply != null && !printers.isOurs(reply)
        val answer = reply.takeUnless { otherDevice }
    }

    /** Runs [action] in the background, or returns false if a job is in progress. [then] turns its result into the state that follows. */
    @Synchronized
    private fun start(
        job: JobInfo,
        then: (PrintState, Run) -> PrintState = { result, _ -> result },
        action: (Network, Run) -> PrintState,
    ): Boolean {
        if (_state.value.busy) return false
        cancelAt = null
        _state.value = PrintState.Printing(job)
        PrintService.start(app)
        scope.launch {
            val run = Run()
            val result = try {
                app.awake { app.onLocalNetwork { network -> action(network, run) } } ?: PrintState.Failed(R.string.no_wifi)
            } catch (e: Exception) {
                failure(e)
            } catch (_: OutOfMemoryError) {
                PrintState.Failed(R.string.no_memory)
            }
            synchronized(this@PrintController) { _state.value = then(result, run) }
        }
        return true
    }

    private fun failure(e: Throwable) = PrintState.Failed(
        when (e) {
            is PrinterUnreachableException -> R.string.unreachable
            is PageNotDrawnException -> R.string.page_failed
            is OutOfMemoryError -> R.string.no_memory
            is IOException -> R.string.interrupted
            else -> throw e
        },
    )

    private fun runDocument(
        network: Network,
        run: Run,
        file: StoredFile,
        sides: List<List<Int>>,
        grid: SheetGrid,
        job: JobInfo,
    ): PrintState {
        val document = try {
            PrintDocument.open(file.file, PrintDocument.PRINT_SIZE)
        } catch (_: IOException) {
            return PrintState.Failed(R.string.file_gone)
        }
        return document.use {
            val sheets = if (grid.perSheet == 1) documentSheets(it, sides.map(List<Int>::firstOrNull)) else groupSheets(it, sides, grid)
            runJob(network, run, sheets, job)
        }
    }

    private class Contact(val ip: String, val client: StatusClient, val tracker: StatusTracker)

    /** Waits for the printer's first answer, and looks for it elsewhere if it is not at its old address. */
    private fun contact(network: Network): Contact? {
        var searched = false
        while (true) {
            val ip = printers.saved.value?.ip ?: return null
            val client = printers.client(network, ip)
            val tracker = StatusTracker()
            while (tracker.condition == null) {
                if (cancelAt != null) return null
                val look = Look(client.ask(), printers)
                if (look.otherDevice) break
                tracker.add(look.answer, now())
                if (look.answer == null) Thread.sleep(RETRY_MS)
            }
            if (tracker.condition != null && tracker.condition != Condition.OFFLINE) return Contact(ip, client, tracker)
            if (searched || !printers.findAgain(network)) return null
            searched = true
        }
    }

    /** Sends the command, then waits until the printer is at rest again. */
    private fun runMaintenance(network: Network, run: Run, task: MaintenanceTask): PrintState {
        val contact = contact(network) ?: return PrintState.Failed(R.string.offline)
        val tracker = contact.tracker
        when (val condition = tracker.condition) {
            Condition.PRINTING -> return PrintState.Failed(R.string.busy_retry)
            null, Condition.READY, Condition.PREPARING -> Unit
            else -> return PrintState.Failed(condition.explanation)
        }

        val cleaning = task == MaintenanceTask.HEAD_CLEANING
        val bytes = if (cleaning) headCleaningJob() else nozzleCheckJob()
        RawPrintClient(network.socketFactory, contact.ip).send(sequenceOf(JobChunk(bytes, 1, 1f)))
        run.sending = true

        val job = MaintenanceTracker(now(), tracker.last?.pageCount, if (cleaning) CLEANING_GRACE_MS else CHECK_GRACE_MS)
        var condition = tracker.condition
        while (true) {
            publish(JobProgress(1, 1, 0, allSent = true, condition = condition, code = tracker.last?.code))
            Thread.sleep(POLL_MS)
            val answer = contact.client.ask()
            condition = tracker.add(answer, now())
            when (job.status(condition, answer, now())) {
                MaintenanceEnd.FINISHED -> {
                    _followUp.value = task
                    return PrintState.Done(if (cleaning) R.string.head_cleaning_done else R.string.nozzle_check_done)
                }
                MaintenanceEnd.LOST -> return PrintState.Failed(R.string.maintenance_lost)
                MaintenanceEnd.TIMED_OUT -> return PrintState.Failed(
                    condition?.takeIf { it.problem }?.explanation ?: R.string.maintenance_too_long,
                )
                null -> Unit
            }
        }
    }

    private fun runJob(network: Network, run: Run, sheets: List<PageSource>, info: JobInfo): PrintState {
        val contact = contact(network)
        if (cancelAt != null) return PrintState.Done(R.string.cancelled_early)
        if (contact == null) return PrintState.Failed(R.string.offline)
        val tracker = contact.tracker
        when (val condition = tracker.condition) {
            Condition.PRINTING -> return PrintState.Failed(R.string.busy_retry)
            null, Condition.READY, Condition.PREPARING -> Unit
            else -> return PrintState.Failed(condition.explanation)
        }

        val job = JobTracker(sheets.size, tracker.last?.pageCount)
        val client = RawPrintClient(network.socketFactory, contact.ip)
        val colour = if (info.mono) ColourMode.MONO else ColourMode.COLOUR
        val quality = if (info.draft) Quality.DRAFT else Quality.NORMAL
        var error: Throwable? = null
        val lost = AtomicBoolean()
        fun waitForPaper() {
            while (cancelAt == null && !lost.get() && !job.mayStartSheet(now())) Thread.sleep(GATE_MS)
        }
        val commands = encodeJob(
            sheets, colour, quality,
            cancelled = { cancelAt != null },
            finishPage = { cancelAt == CancelAt.FULL_PAGE },
            beforeSheet = ::waitForPaper,
        )
        val sender = thread(name = "print-sender") {
            try {
                client.send(commands) {
                    if (!run.sending) {
                        run.sending = true
                        if (info.side == Side.BACK) saved.write(null) // from here on it must not be offered again
                    }
                    job.sent(it, now())
                    publish(job)
                }
                job.allSent(now())
            } catch (e: Exception) {
                error = e
            } catch (e: OutOfMemoryError) {
                error = e
            }
        }
        while (true) {
            val answer = contact.client.ask()
            val condition = tracker.add(answer, now())
            if (cancelAt != null) job.cancel()
            val end = job.status(condition, answer, now())
            publish(job)
            if (end == JobEnd.LOST) {
                lost.set(true)
                client.abandon()
            }
            // The pages are drawn from a file that is closed after this function, so the sender goes first.
            if (end != null) sender.join()
            if (!sender.isAlive) error?.let { if (end != JobEnd.LOST) return failure(it) }
            when (end) {
                JobEnd.FINISHED -> {
                    run.finished = true
                    run.missing = job.pagesMissing()
                    return if (run.missing) PrintState.Failed(R.string.finished_missing) else PrintState.Done(R.string.finished)
                }
                JobEnd.CANCELLED -> return PrintState.Done(R.string.cancelled)
                JobEnd.CANCELLED_TOO_LATE -> return PrintState.Done(R.string.cancelled_too_late)
                JobEnd.LOST -> return PrintState.Failed(R.string.lost)
                null -> Thread.sleep(POLL_MS)
            }
        }
    }

    private fun publish(job: JobTracker) = publish(job.progress())

    @Synchronized
    private fun publish(progress: JobProgress) {
        val now = _state.value as? PrintState.Printing ?: return
        _state.value = now.copy(progress = progress)
    }

    private fun now() = SystemClock.elapsedRealtime()

    private companion object {
        const val POLL_MS = 500L // also decides how soon the next page follows
        const val GATE_MS = 50L
        const val RETRY_MS = 1_000L
        const val WATCH_MS = 4_000L
        const val SEARCH_MS = 60_000L

        // How long the printer may take to report that it is busy. The L4150 has not been timed, and a
        // cleaning that was wrongly taken as over would let the next job in too early.
        const val CHECK_GRACE_MS = 20_000L
        const val CLEANING_GRACE_MS = 90_000L
    }
}
