/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ShareCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.l4150print.app.print.PrintState
import com.l4150print.app.scan.STORAGE_PERMISSION
import com.l4150print.app.scan.ScanState
import com.l4150print.app.ui.AppTheme
import com.l4150print.app.ui.HomeScreen
import com.l4150print.app.ui.IdScanScreens
import com.l4150print.app.ui.JobDrawer
import com.l4150print.app.ui.JobPage
import com.l4150print.app.ui.JobStrip
import com.l4150print.app.ui.LicencesScreen
import com.l4150print.app.ui.MaintenanceDialogs
import com.l4150print.app.ui.MaintenanceSection
import com.l4150print.app.ui.PagePickerScreen
import com.l4150print.app.ui.PreviewScreen
import com.l4150print.app.ui.Rail
import com.l4150print.app.ui.ScanPageScreen
import com.l4150print.app.ui.ScanPagesScreen
import com.l4150print.app.ui.ScanSaveScreen
import com.l4150print.app.ui.ScanStartScreen
import com.l4150print.app.ui.SettingsScreen
import com.l4150print.app.ui.SetupScreen
import com.l4150print.app.ui.TurnOverDialog
import com.l4150print.app.ui.isDark
import com.l4150print.app.ui.rememberNetworkGate
import com.l4150print.app.ui.rememberNotificationRequest
import com.l4150print.app.ui.rememberPermissionGate

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()
    private val scans: ScanViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val settings by model.settings.settings.collectAsStateWithLifecycle()
            val dark = settings.appearance.isDark()
            // The system bars' symbols follow the app's own light or dark setting.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(style, style)
                onDispose {}
            }
            AppTheme(dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App(model, scans) }
            }
        }
        // Not again after a rotation, or when the app is reopened from the recents list.
        val reopened = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !reopened) openIncoming(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openIncoming(intent)
    }

    /** A file shared into the app, or a PDF opened with it from another app. */
    private fun openIncoming(intent: Intent) {
        val uri = when (intent.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW -> intent.data
            else -> return
        }
        if (uri != null) model.open(uri) else model.openFailed(R.string.open_unsupported)
    }
}

@Composable
private fun App(model: MainViewModel, scans: ScanViewModel) {
    val controller = model.controller
    val state by controller.state.collectAsStateWithLifecycle()
    val drawer by model.drawer.collectAsStateWithLifecycle()
    val whenAllowed = rememberNetworkGate(controller::permissionRefused)
    val withNotifications = rememberNotificationRequest()
    val toPrint = { action: () -> Unit -> whenAllowed { withNotifications(action) } }

    val settings by model.settings.settings.collectAsStateWithLifecycle()
    val screen by model.screen.collectAsStateWithLifecycle()
    // However ID Scan is left, its pictures go. Setup and the job page lead back to it.
    val ids: IdScanViewModel = viewModel()
    LaunchedEffect(screen) {
        if (screen != Screen.ID_SCAN && screen != Screen.SETUP && screen != Screen.JOB) ids.discard()
    }
    val job = state as? PrintState.Printing
    val sideRow = settings.jobView == JobView.SIDE_ROW && screen != Screen.JOB
    Column(Modifier.safeDrawingPadding()) {
        Row(Modifier.weight(1f)) {
            Box(Modifier.weight(1f)) { Screens(model, scans, state, toPrint) }
            if (job != null && sideRow && !drawer) Rail(if (job.job.task == null) job.progress?.percent ?: 0 else null) { model.showDrawer(true) }
        }
        if (job != null && !sideRow && screen != Screen.JOB) JobStrip(job, model::openJobPage)
    }
    JobDrawer(state, drawer && sideRow, onHide = { model.showDrawer(false) }, onCancel = controller::cancel)
    BackHandler(drawer && sideRow && job != null) { model.showDrawer(false) }
    (state as? PrintState.TurnOver)?.let {
        TurnOverDialog(it, onDone = { toPrint(model::printBacks) }, onSkip = controller::skipBacks)
    }
    MaintenanceDialogs(model, state, toPrint)
}

@Composable
private fun Screens(model: MainViewModel, scans: ScanViewModel, state: PrintState, toPrint: (() -> Unit) -> Unit) {
    val controller = model.controller
    val screen by model.screen.collectAsStateWithLifecycle()
    val document by model.document.collectAsStateWithLifecycle()
    val options by model.options.collectAsStateWithLifecycle()
    val printer by model.printers.saved.collectAsStateWithLifecycle()

    val back = {
        when (screen) {
            Screen.PAGES -> model.show(Screen.PREVIEW)
            Screen.SETUP -> model.leaveSetup()
            Screen.LICENCES -> model.show(Screen.SETTINGS)
            Screen.JOB -> model.leaveJobPage()
            Screen.SCAN_PAGE -> model.show(Screen.SCAN)
            Screen.SCAN_SAVE -> { scans.stopWaiting(); model.show(Screen.SCAN) }
            else -> model.show(Screen.HOME)
        }
    }
    BackHandler(screen != Screen.HOME, back)

    val opened = document
    when {
        screen == Screen.SETUP -> {
            val setup by model.setup.collectAsStateWithLifecycle()
            val whenAllowed = rememberNetworkGate(model::searchRefused)
            SetupScreen(
                printer?.ip.orEmpty(), setup,
                onSearch = { whenAllowed(model::search) },
                onUse = { address -> whenAllowed { model.usePrinter(address) } },
                onBack = back,
            )
        }
        screen == Screen.SETTINGS -> {
            val settings by model.settings.settings.collectAsStateWithLifecycle()
            val reading by model.reading.collectAsStateWithLifecycle()
            SettingsScreen(
                printer, reading, settings, state,
                onSettings = model.settings::change,
                onTestPage = { toPrint(model::printTestPage) },
                onChangePrinter = model::findPrinter,
                onForget = model::forgetPrinter,
                onLicences = { model.show(Screen.LICENCES) },
                onBack = back,
                maintenance = {
                    val scanState by scans.scanner.state.collectAsStateWithLifecycle()
                    MaintenanceSection(enabled = printer != null && !state.busy && scanState !is ScanState.Scanning) { task ->
                        toPrint { model.startJob { controller.maintain(task) } }
                    }
                },
            )
        }
        screen == Screen.LICENCES -> LicencesScreen(back)
        screen == Screen.PREVIEW && opened != null -> PreviewScreen(
            opened, options, state,
            onOptions = model::changeOptions,
            onPages = { model.show(Screen.PAGES) },
            onPrint = { if (printer == null) model.findPrinter() else toPrint(model::print) },
            onBack = back,
        )
        screen == Screen.PAGES && opened != null -> PagePickerScreen(
            opened, options,
            onUse = { choice, pages ->
                model.changeOptions { it.copy(choice = choice, customPages = pages) }
                model.show(Screen.PREVIEW)
            },
            onBack = back,
        )
        screen == Screen.JOB -> JobPage(state, onCancel = controller::cancel, onLeave = model::leaveJobPage)
        screen == Screen.ID_SCAN -> IdScanScreens(model, toPrint, back)
        screen == Screen.SCAN || screen == Screen.SCAN_PAGE || screen == Screen.SCAN_SAVE -> ScanScreens(model, scans, screen, back)
        else -> {
            val scanned by scans.pages.collectAsStateWithLifecycle()
            val scanState by scans.scanner.state.collectAsStateWithLifecycle()
            val reading by model.reading.collectAsStateWithLifecycle()
            val searching by controller.searching.collectAsStateWithLifecycle()
            val recent by model.recent.collectAsStateWithLifecycle()
            val opening by model.opening.collectAsStateWithLifecycle()
            val openError by model.openError.collectAsStateWithLifecycle()
            HomeScreen(
                printer, recent, opening, openError, state, reading?.condition, searching,
                scanned.size, (scanState as? ScanState.Scanning)?.card == false,
                onOpen = { model.open(it) },
                onOpenPerSheet = { model.open(it, perSheet = 2) },
                onRecent = model::open,
                onClearRecent = model::clearRecent,
                onPrinter = { if (printer == null) model.findPrinter() else model.show(Screen.SETTINGS) },
                onSettings = { model.show(Screen.SETTINGS) },
                onSearchAgain = controller::searchAgain,
                onScan = { scans.begin(); model.show(Screen.SCAN) },
                onIdScan = { scans.scanner.clearResult(); controller.clearResult(); model.show(Screen.ID_SCAN) },
            )
        }
    }
}

@Composable
private fun ScanScreens(model: MainViewModel, scans: ScanViewModel, screen: Screen, back: () -> Unit) {
    val scanner = scans.scanner
    val pages by scans.pages.collectAsStateWithLifecycle()
    val state by scanner.state.collectAsStateWithLifecycle()
    val settings by model.settings.settings.collectAsStateWithLifecycle()
    val printer by model.printers.saved.collectAsStateWithLifecycle()
    val selected by scans.selected.collectAsStateWithLifecycle()
    val whenAllowed = rememberNetworkGate { scanner.refuse(R.string.no_permission) }
    val withNotifications = rememberNotificationRequest()
    fun scan(replaces: String? = null) {
        if (printer == null) model.findPrinter() else whenAllowed { withNotifications { scanner.scan(replaces) } }
    }

    // Kept here, so that the pages are where they were after editing one.
    val grid = rememberLazyGridState()
    val adding = (state as? ScanState.Scanning)?.let { it.replaces == null } == true
    var count by remember { mutableIntStateOf(0) }
    val failed = state is ScanState.Failed // its message takes away some of the room
    LaunchedEffect(pages.size, adding, failed) {
        val more = pages.size > count
        count = pages.size
        // The place for the next page is what is needed now.
        if (pages.isNotEmpty() && (more || adding || failed)) grid.animateScrollToItem(pages.size)
    }

    val page = pages.find { it.id == selected }
    when {
        pages.isEmpty() -> {
            val reading by model.reading.collectAsStateWithLifecycle()
            ScanStartScreen(
                settings, state, reading?.condition,
                onSettings = model.settings::change,
                onScan = { scan() },
                onCancel = scanner::cancel,
                onBack = { model.show(Screen.HOME) },
            )
        }
        screen == Screen.SCAN_PAGE && page != null -> {
            val place = pages.indexOf(page)
            ScanPageScreen(
                page, place + 1, pages.size, scans.pictures, state,
                onTurn = { scans.turn(page.id) },
                onCrop = { scans.crop(page.id, it) },
                onRescan = { scan(page.id) },
                onCancel = scanner::cancel,
                onDelete = { scans.delete(page.id); back() },
                onBack = back,
            )
        }
        screen == Screen.SCAN_SAVE -> {
            val name by scans.name.collectAsStateWithLifecycle()
            val save by scans.save.collectAsStateWithLifecycle()
            val working by scans.working.collectAsStateWithLifecycle()
            val reading by scans.reading.collectAsStateWithLifecycle()
            val unread by scans.unread.collectAsStateWithLifecycle()
            val toShare by scans.toShare.collectAsStateWithLifecycle()
            val whenStorable = rememberPermissionGate(STORAGE_PERMISSION, scans::storageRefused)
            val context = LocalContext.current
            LaunchedEffect(toShare) {
                toShare?.let { scans.sharingStarted(); context.share(it) }
            }
            ScanSaveScreen(
                name, settings.scanAsPdf, pages.size, save, working, reading, unread,
                onName = scans::rename,
                onFormat = scans::changeFormat,
                onSave = { whenStorable { scans.save(model.openFile) } },
                onShare = scans::share,
                onPrint = { scans.print(model::open) },
                onDone = { scans.finish(); model.show(Screen.HOME) },
                onBack = back,
            )
        }
        else -> ScanPagesScreen(
            pages, scans.pictures, settings, state, grid,
            onSettings = model.settings::change,
            onScan = { scan() },
            onCancel = scanner::cancel,
            onPage = { scans.select(it.id); model.show(Screen.SCAN_PAGE) },
            onOrder = scans::order,
            onDiscard = scans::finish,
            onFinish = { scans.prepareSave(); model.show(Screen.SCAN_SAVE) },
            onBack = { model.show(Screen.HOME) },
        )
    }
}

private fun Context.share(shared: Shared) {
    val send = ShareCompat.IntentBuilder(this).setType(shared.type).apply { shared.files.forEach(::addStream) }
    startActivity(
        send.createChooserIntent()
            // This app has its own button for printing them.
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, MainActivity::class.java))),
    )
}
