/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.printer

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.l4150print.core.status.FoundPrinter
import com.l4150print.core.status.PrinterFinder
import com.l4150print.core.status.PrinterStatus
import com.l4150print.core.status.StatusClient
import com.l4150print.core.status.neighbours
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress

/** [mac] is empty until the printer has answered once; versions before 0.4 did not save it. */
data class SavedPrinter(val ip: String, val mac: String)

/** The remembered printer, and the ways to find it on the network. Nothing here prints. */
class PrinterStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("printer", 0)

    private val _saved = MutableStateFlow(
        prefs.getString("ip", null)?.takeIf { it.isNotEmpty() }?.let { SavedPrinter(it, prefs.getString("mac", "").orEmpty()) },
    )
    val saved = _saved.asStateFlow()

    fun save(ip: String, mac: String) {
        _saved.value = SavedPrinter(ip, mac)
        prefs.edit().putString("ip", ip).putString("mac", mac).apply()
    }

    fun forget() {
        _saved.value = null
        prefs.edit().remove("ip").remove("mac").apply()
    }

    fun client(network: Network, ip: String) =
        StatusClient(InetAddress.getByName(ip)) { DatagramSocket().also(network::bindSocket) }

    /** Whether [answer] comes from the remembered printer. Also saves its MAC address the first time. */
    fun isOurs(answer: PrinterStatus): Boolean {
        val printer = _saved.value ?: return false
        if (!answer.isL4150) return false
        if (printer.mac.isEmpty()) answer.mac?.let { save(printer.ip, it) }
        return printer.mac.isEmpty() || answer.mac == null || answer.mac == printer.mac
    }

    /** Looks for all L4150 printers around this device. [onFound] returns whether to go on. */
    fun search(network: Network, onProgress: (Float) -> Unit = {}, onFound: (FoundPrinter) -> Boolean) {
        val own = context.getSystemService(ConnectivityManager::class.java).getLinkProperties(network)
            ?.linkAddresses?.firstOrNull { it.address is Inet4Address } ?: return
        PrinterFinder { DatagramSocket().also(network::bindSocket) }
            .search(neighbours(own.address.hostAddress ?: return, own.prefixLength), onProgress) {
                if (it.status.isL4150) onFound(it) else true
            }
    }

    /** Looks for the remembered printer at another address, and remembers that one. */
    fun findAgain(network: Network): Boolean {
        val printer = _saved.value?.takeIf { it.mac.isNotEmpty() } ?: return false
        var found = false
        search(network) {
            if (it.status.mac != printer.mac) return@search true
            // Only an address that also answers a direct question is worth remembering.
            val client = client(network, it.address)
            if ((1..3).none { client.ask()?.mac == printer.mac }) return@search true
            // The user may have chosen or forgotten a printer meanwhile.
            if (_saved.value == printer) save(it.address, printer.mac)
            found = true
            false
        }
        return found
    }
}
