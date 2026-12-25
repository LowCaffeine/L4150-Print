/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.print

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The permission Android 17 needs for reaching devices on the local network, or null before that. */
val LOCAL_NETWORK_PERMISSION: String? =
    if (Build.VERSION.SDK_INT >= 37) Manifest.permission.ACCESS_LOCAL_NETWORK else null

fun Context.canUseLocalNetwork(): Boolean =
    LOCAL_NETWORK_PERMISSION?.let { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } ?: true

/**
 * Runs [block] with the Wi-Fi network, or Ethernet on devices that have it, so printer traffic never
 * goes over mobile data. Returns null if there is no such network. Blocking.
 */
fun <T : Any> Context.onLocalNetwork(waitMs: Long = 4_000, block: (Network) -> T): T? {
    val manager = getSystemService(ConnectivityManager::class.java)
    val request = NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
        .build()
    val found = CompletableFuture<Network>()
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            found.complete(network)
        }
    }
    manager.requestNetwork(request, callback)
    try {
        val network = try {
            found.get(waitMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            return null
        }
        return block(network)
    } finally {
        manager.unregisterNetworkCallback(callback)
    }
}

/** Runs [block] with the processor and Wi-Fi kept awake, for the length of a job. */
fun <T> Context.awake(block: () -> T): T {
    val cpu = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "l4150print:job")
    // Newer Android versions replace this mode with their own; there is no other one to ask for.
    @Suppress("DEPRECATION")
    val wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
        .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "l4150print:job")
    @Suppress("WakelockTimeout") // waiting for paper has no limit, and the job always ends here
    cpu.acquire()
    wifi.acquire()
    try {
        return block()
    } finally {
        wifi.release()
        cpu.release()
    }
}
