package com.andrerinas.openheadunit.tabruta

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner

/** Foreground only. Radio broadcasts are hints, never evidence of a bond or of projection. */
internal class TabletRejoin(
    private val context: Context,
    private val canReturn: () -> Boolean
) : DefaultLifecycleObserver {
    private val main = Handler(Looper.getMainLooper())
    private var registered = false
    private var resumed = false
    private val check = Runnable {
        if (resumed && canReturn()) WirelessSession.onAvailable(context.applicationContext)
    }

    private fun later() {
        main.removeCallbacks(check)
        // Let Samsung finish updating the services and the list of bonded peers.
        main.postDelayed(check, 1_600L)
    }

    @Suppress("DEPRECATION")
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (!resumed || !canReturn()) return
            val available = when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED ->
                    intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) == BluetoothAdapter.STATE_ON
                WifiManager.WIFI_STATE_CHANGED_ACTION ->
                    intent.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1) == WifiManager.WIFI_STATE_ENABLED
                LocationManager.MODE_CHANGED_ACTION -> OwnWifiAddress.enabled(ctx)
                BluetoothDevice.ACTION_ACL_CONNECTED -> runCatching {
                    val peer = if (Build.VERSION.SDK_INT >= 33)
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    else intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    peer != null && peer.address.equals(WirelessSession.preferred(ctx), true)
                }.getOrDefault(false)
                else -> false
            }
            if (available) later()
        }
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(LocationManager.MODE_CHANGED_ACTION)
            }
            registered = runCatching {
                // Bluetooth events originate from a separate privileged Android process.
                ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
                true
            }.getOrDefault(false)
        }
        later()
    }

    override fun onPause(owner: LifecycleOwner) {
        resumed = false
        main.removeCallbacksAndMessages(null)
        if (registered) runCatching { context.unregisterReceiver(receiver) }
        registered = false
    }

    override fun onDestroy(owner: LifecycleOwner) = onPause(owner)
}
