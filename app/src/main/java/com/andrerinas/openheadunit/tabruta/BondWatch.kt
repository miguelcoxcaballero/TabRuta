package com.andrerinas.openheadunit.tabruta

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/** Watches only the chosen pairing during setup. Never removes a bond, approves a code or pairs. */
@SuppressLint("MissingPermission")
internal class BondWatch(private val ctx: Context, private val address: String,
                         private val lost: (stillListed: Boolean) -> Unit) {
    private val ui = Handler(Looper.getMainLooper())
    private var registered = false
    private var missing = false
    private val check = Runnable {
        if (!registered) return@Runnable
        runCatching {
            val radio = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return@Runnable
            if (radio.state != BluetoothAdapter.STATE_ON) return@Runnable
            val state = radio.getRemoteDevice(address).bondState
            val listed = radio.bondedDevices.any { it.address.equals(address, true) }
            val result = evaluate(state, listed, missing)
            if (result != null) lost(result)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        @Suppress("DEPRECATION")
        override fun onReceive(context: Context, intent: Intent) {
            if (!registered) return
            val peer = if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            else intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            if (peer == null || !peer.address.equals(address, true)) return
            when {
                Build.VERSION.SDK_INT >= 36 && intent.action == BluetoothDevice.ACTION_KEY_MISSING -> missing = true
                intent.action == BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    if (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1) == BluetoothDevice.BOND_BONDED)
                        missing = false
                }
                else -> return
            }
            ui.removeCallbacks(check)
            ui.postDelayed(check, if (missing) 3_000L else 1_000L)
        }
    }

    fun open() {
        if (registered) return
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 36) filter.addAction(BluetoothDevice.ACTION_KEY_MISSING)
        registered = runCatching {
            // Require a privileged sender. The receiver itself uses only normal nearby permissions.
            ContextCompat.registerReceiver(ctx, receiver, filter, "android.permission.BLUETOOTH_PRIVILEGED",
                ui, ContextCompat.RECEIVER_EXPORTED)
            true
        }.getOrDefault(false)
        if (registered) ui.postDelayed(check, 1_500L)
    }

    fun close() {
        ui.removeCallbacks(check)
        if (registered) runCatching { ctx.unregisterReceiver(receiver) }
        registered = false
    }

    companion object {
        /** Unknown or transitional state is never a reason to interrupt the phone. */
        fun evaluate(state: Int, listed: Boolean, missing: Boolean): Boolean? = when {
            state == BluetoothDevice.BOND_NONE && !listed -> false
            state == BluetoothDevice.BOND_BONDED && listed && missing -> true
            else -> null
        }
    }
}
