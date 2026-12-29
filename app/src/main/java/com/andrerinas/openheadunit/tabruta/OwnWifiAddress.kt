package com.andrerinas.openheadunit.tabruta

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Public Android discovery only. No location coordinates, logs or retained lists of networks. */
internal object OwnWifiAddress {
    fun precise(ctx: Context) = ContextCompat.checkSelfPermission(
        ctx, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    fun enabled(ctx: Context) = ctx.getSystemService(LocationManager::class.java)?.isLocationEnabled == true

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    suspend fun find(context: Context, group: String, timeoutMs: Long): String? = withContext(Dispatchers.IO) {
        if (!WirelessPolicy.ours(group) || !precise(context) || !enabled(context)) return@withContext null
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return@withContext null
        val start = SystemClock.elapsedRealtime()
        val deadline = start + timeoutMs
        // Results before this request may belong to a prior group with the same SSID.
        try {
            if (!wifi.isWifiEnabled) return@withContext null
            wifi.startScan() // Android can throttle this. A platform scan during this wait is also usable.
            while (SystemClock.elapsedRealtime() < deadline) {
                delay(550)
                val matches = wifi.scanResults.orEmpty().asSequence().filter { it.SSID == group }.map {
                    WirelessPolicy.Beacon(group, it.BSSID, it.timestamp, it.capabilities.orEmpty().contains("PSK"))
                }
                val match = WirelessPolicy.match(group, start * 1000, SystemClock.elapsedRealtime() * 1000, matches)
                if (match != null) return@withContext match
            }
        } catch (_: SecurityException) {
            // Access was withdrawn after the check.
        } catch (_: IllegalStateException) {
            // Wi-Fi was switched off during the request.
        }
        null
    }
}
