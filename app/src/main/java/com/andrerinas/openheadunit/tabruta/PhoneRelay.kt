package com.andrerinas.openheadunit.tabruta

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import kotlinx.coroutines.*
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * Optional, user-initiated assistance when neither tablet radio reports its own BSSID.
 * One authenticated Bluetooth connection to the selected, already-bonded device. The
 * request is limited to a TabRuta group name. The reply never includes Wi-Fi keys,
 * location, network lists or any unrelated SSID. The relay closes before the AA wake.
 */
@SuppressLint("MissingPermission")
internal object PhoneRelay {
    private val id = UUID.fromString("50a71d5e-1b9a-456b-99d8-a8cf43d34003")
    private const val VERSION = 0x54520101

    internal fun request(out: DataOutputStream, name: String) {
        require(WirelessPolicy.ours(name))
        out.writeInt(VERSION)
        out.writeUTF(name)
        out.flush()
    }

    internal fun readRequest(input: DataInputStream): String? =
        if (input.readInt() != VERSION) null else input.readUTF().takeIf(WirelessPolicy::ours)

    internal fun respond(out: DataOutputStream, name: String, address: String?) {
        require(WirelessPolicy.ours(name))
        out.writeInt(VERSION)
        out.writeUTF(name)
        out.writeUTF(WirelessPolicy.address(address).orEmpty())
        out.flush()
    }

    internal fun readResponse(input: DataInputStream, expected: String): String? {
        if (input.readInt() != VERSION || !WirelessPolicy.ours(expected) || input.readUTF() != expected) return null
        return WirelessPolicy.address(input.readUTF())
    }

    private class Resources {
        private val server = AtomicReference<Closeable?>()
        private val link = AtomicReference<Closeable?>()
        fun listen(value: Closeable) { server.set(value) }
        fun connected(value: Closeable) { link.set(value) }
        fun close() {
            runCatching { server.getAndSet(null)?.close() }
            runCatching { link.getAndSet(null)?.close() }
        }
    }

    /** Closing the socket interrupts both accept() and blocking Bluetooth reads on cancellation. */
    private suspend fun exchange(timeout: Long, run: suspend Resources.() -> String?): String? =
        withTimeoutOrNull(timeout) {
            coroutineScope {
                val sockets = Resources()
                val worker = async(Dispatchers.IO) {
                    try {
                        sockets.run()
                    } catch (_: IOException) { null }
                      catch (_: SecurityException) { null }
                      catch (_: IllegalStateException) { null }
                      catch (_: IllegalArgumentException) { null }
                    finally { sockets.close() }
                }
                try { worker.await() } finally { sockets.close() }
            }
        }

    suspend fun awaitAddress(ctx: Context, selected: String, group: String): String? {
        if (!WirelessPolicy.ours(group)) return null
        return exchange(115_000L) {
            val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return@exchange null
            val phone = adapter.bondedDevices.singleOrNull { it.address == selected } ?: return@exchange null
            val listener = adapter.listenUsingRfcommWithServiceRecord("TabRuta", id)
            listen(listener)
            currentCoroutineContext().ensureActive()
            while (currentCoroutineContext().isActive) {
                val socket = listener.accept()
                connected(socket)
                currentCoroutineContext().ensureActive()
                if (socket.remoteDevice != phone || socket.remoteDevice.bondState != BluetoothDevice.BOND_BONDED) {
                    socket.close()
                    continue
                }
                listener.close()
                val result = socket.use {
                    request(DataOutputStream(it.outputStream), group)
                    readResponse(DataInputStream(it.inputStream), group)
                }
                return@exchange result
            }
            null
        }
    }

    suspend fun help(ctx: Context, tablet: BluetoothDevice, onGroup: (String) -> Unit): Boolean {
        return exchange(38_000L) {
            if (tablet.bondState != BluetoothDevice.BOND_BONDED) return@exchange null
            val socket = tablet.createRfcommSocketToServiceRecord(id)
            connected(socket)
            currentCoroutineContext().ensureActive()
            socket.use {
                it.connect()
                val group = readRequest(DataInputStream(it.inputStream)) ?: return@exchange null
                withContext(Dispatchers.Main) { onGroup(group) }
                val address = OwnWifiAddress.find(ctx, group, 15_000L)
                respond(DataOutputStream(it.outputStream), group, address)
                address
            }
        } != null
    }
}
