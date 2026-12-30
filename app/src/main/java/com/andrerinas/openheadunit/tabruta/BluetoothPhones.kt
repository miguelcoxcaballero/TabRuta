package com.andrerinas.openheadunit.tabruta

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/** Android 10 exposes the Bluetooth name but has no public alias API. */
@SuppressLint("MissingPermission")
internal fun BluetoothDevice.phoneLabel(bonded: Boolean = true, foundName: String? = null): String? {
    if (bonded && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        alias?.takeIf(String::isNotBlank)?.let { return it }
    }
    return foundName?.takeIf(String::isNotBlank) ?: name
}

/** Only exists during a user-initiated pairing screen. No background Bluetooth discovery. */
@SuppressLint("MissingPermission")
internal class BluetoothPhones(
    private val context: Context,
    private val radio: BluetoothAdapter,
    private val proven: Set<String>,
    private val preferred: String?,
    private val render: (PhoneList) -> Unit,
    private val connect: (PhoneItem) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var registered = false
    private var resumed = false
    private var ownsSearch = false
    private var searching = false
    private var inviting = false
    private var pending: String? = null
    private var message: String? = null
    private val visible = linkedMapOf<String, PhoneItem>()
    private var saved = emptyList<PhoneItem>()
    private var initial = emptySet<String>()
    private var showUnclassified = false
    private var last: PhoneList? = null
    private val searchExpired = Runnable { stopSearch(); refresh() }
    private val inviteExpired = Runnable {
        inviting = false
        if (pending == null) {
            message = "La tablet ya no está visible. Puedes volver a buscar tu móvil."
            refresh()
        }
    }
    private val pairExpired = Runnable {
        refresh()
        if (pending != null && registered) {
            pending = null
            message = "No se confirmó la vinculación. Toca tu móvil para volver a intentarlo."
            draw()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!registered) return
            try {
                when (intent.action) {
                    BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_NAME_CHANGED,
                    BluetoothDevice.ACTION_CLASS_CHANGED -> {
                        if (!resumed || !searching) return
                        val d = intent.device() ?: return
                        val row = describe(d, false, intent.getStringExtra(BluetoothDevice.EXTRA_NAME),
                            intent.parcelable<BluetoothClass>(BluetoothDevice.EXTRA_CLASS))
                        visible[row.address] = row
                        draw()
                    }
                    BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                        if (radio.isDiscovering) return
                        ownsSearch = false
                        searching = false
                        main.removeCallbacks(searchExpired)
                        refresh()
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        // Never trust a broadcast as proof of pairing. Re-read Android's bond list.
                        val address = intent.device()?.address
                        if (address != null && pending == address &&
                            intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1) == BluetoothDevice.BOND_NONE &&
                            intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1) == BluetoothDevice.BOND_BONDING) {
                            message = "No se ha vinculado. Comprueba el código en las dos pantallas y vuelve a tocar el móvil."
                            pending = null
                        }
                        refresh()
                        if (registered) main.postDelayed({ refresh() }, 600)
                    }
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        if (!radio.isEnabled) {
                            pending = null
                            stopSearch()
                            message = "Se ha desactivado el Bluetooth. Actívalo y vuelve a buscar."
                        }
                        refresh()
                    }
                }
            } catch (_: SecurityException) {
                lostPermission()
            }
        }
    }

    fun open() {
        if (registered) return
        try {
            saved = readPaired()
            initial = saved.mapTo(mutableSetOf()) { it.address }
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothDevice.ACTION_NAME_CHANGED)
                addAction(BluetoothDevice.ACTION_CLASS_CHANGED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            }
            // Bluetooth broadcasts come from a privileged component outside the system UID.
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            registered = true
            resumed = true
            if (PhonePickerPolicy.phones(saved, emptyList(), preferred).isEmpty()) search() else draw()
        } catch (_: SecurityException) {
            lostPermission()
        }
    }

    fun resume() {
        if (!registered) return
        resumed = true
        refresh()
    }

    fun pause() {
        resumed = false
        stopSearch()
    }

    fun close() {
        resumed = false
        stopSearch()
        main.removeCallbacksAndMessages(null)
        if (registered) {
            registered = false
            runCatching { context.unregisterReceiver(receiver) }
        }
        pending = null
        visible.clear()
    }

    private fun lostPermission() {
        stopSearch()
        pending = null
        val access = if (Build.VERSION.SDK_INT < 31) "Ubicación precisa" else "Dispositivos cercanos"
        message = "Permite $access en los ajustes de TabRuta para buscar tu móvil."
        draw()
    }

    private fun readPaired() = radio.bondedDevices.orEmpty().map { describe(it, true) }

    @Suppress("DEPRECATION")
    private inline fun <reified T : android.os.Parcelable> Intent.parcelable(key: String): T? =
        if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(key, T::class.java) else getParcelableExtra(key)

    private fun Intent.device() = parcelable<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)

    private fun describe(
        d: BluetoothDevice, bonded: Boolean, foundName: String? = null, foundClass: BluetoothClass? = null
    ): PhoneItem {
        val c = foundClass ?: d.bluetoothClass
        val name = d.phoneLabel(bonded, foundName).orEmpty()
        return PhoneItem(d.address, name.filterNot { it.isISOControl() }.trim().take(80), bonded,
            c?.majorDeviceClass, c?.deviceClass, d.type,
            if (bonded) d.uuids.orEmpty().map { it.uuid.toString() } else emptyList(),
            d.address in proven)
    }

    fun search() {
        if (!registered || !resumed || searching || pending != null) return
        visible.clear()
        message = null
        try {
            if (!radio.isEnabled) {
                message = "Activa el Bluetooth y vuelve a buscar."
            } else {
                val existing = radio.isDiscovering
                ownsSearch = !existing && radio.startDiscovery()
                searching = existing || ownsSearch
                if (searching) main.postDelayed(searchExpired, 19_000L)
                else message = "Android no pudo iniciar la búsqueda. Vuelve a buscar o haz visible la tablet."
            }
        } catch (_: SecurityException) { lostPermission(); return }
        refresh()
    }

    private fun stopSearch() {
        main.removeCallbacks(searchExpired)
        if (ownsSearch) runCatching { radio.cancelDiscovery() }
        ownsSearch = false
        searching = false
    }

    fun invite() {
        stopSearch()
        initial = saved.mapTo(mutableSetOf()) { it.address }
        inviting = true
        message = "Abre Bluetooth en el móvil y toca «${radioName()}». Confirma el mismo código en ambos."
        draw()
    }

    fun invitationResult(visible: Boolean) {
        inviting = visible
        main.removeCallbacks(inviteExpired)
        if (visible && registered) main.postDelayed(inviteExpired, 120_000L)
        if (!visible) message = "Puedes buscar el móvil desde aquí."
        refresh()
    }

    private fun radioName() = runCatching { radio.name }.getOrNull()?.ifBlank { null } ?: "tu tablet"

    fun toggleUnclassified() {
        showUnclassified = !showUnclassified
        draw()
    }

    fun pick(item: PhoneItem) {
        if (!resumed || !registered || pending != null) return
        if (last?.items?.none { it.address == item.address } != false) return
        connectOrPair(item)
    }

    /** Only after the user taps the repair action for the phone whose bond just disappeared. */
    fun repair(item: PhoneItem) {
        if (!resumed || !registered || pending != null || item.bonded) return
        if (item.address != preferred) return
        visible[item.address] = item
        connectOrPair(item)
    }

    private fun connectOrPair(item: PhoneItem) {
        stopSearch()
        try {
            val current = radio.bondedDevices.firstOrNull { it.address == item.address }
            if (current != null) {
                selected(matchBond(describe(current, true)))
                return
            }
            val device = radio.getRemoteDevice(item.address)
            pending = item.address
            message = "Confirma el mismo código en la tablet y en ${PhonePickerPolicy.label(item)}."
            if (device.bondState == BluetoothDevice.BOND_BONDING || device.createBond()) {
                main.removeCallbacks(pairExpired)
                main.postDelayed(pairExpired, 45_000L)
            } else {
                pending = null
                message = "No se inició la vinculación. Mantén abierto Bluetooth en el móvil y vuelve a buscar."
            }
        } catch (_: SecurityException) { lostPermission(); return }
        catch (_: IllegalArgumentException) {
            pending = null
            message = "El teléfono ya no está disponible. Vuelve a buscar."
        }
        draw()
    }

    // A Samsung bond can enter BONDED before Android republishes the device name and class.
    // Reuse only discovery data with the exact same Bluetooth address as the system's bond.
    private fun matchBond(paired: PhoneItem): PhoneItem {
        val scan = visible[paired.address] ?: return paired
        return paired.copy(
            name = paired.name.ifBlank { scan.name },
            major = paired.major?.takeUnless { it == BluetoothClass.Device.Major.UNCATEGORIZED || it == 0 }
                ?: scan.major ?: paired.major,
            deviceClass = paired.deviceClass ?: scan.deviceClass
        )
    }

    private fun selected(item: PhoneItem) {
        if (!registered || !resumed) return
        if (!PhonePickerPolicy.isPhone(item) && !PhonePickerPolicy.unspecified(item)) {
            message = "Android identifica ese equipo como un accesorio. Elige un teléfono."
            pending = null
            draw()
            return
        }
        close()
        connect(item)
    }

    private fun refresh() {
        if (!registered) return
        try {
            saved = readPaired()
            if (!resumed) return
            val joined = saved.map(::matchBond).filter { PhonePickerPolicy.mayContinue(pending, it, initial, inviting) }
            if (joined.size == 1) {
                selected(joined.first())
                return
            }
            draw()
        } catch (_: SecurityException) { lostPermission() }
    }

    private fun draw() {
        val phones = PhonePickerPolicy.phones(saved, visible.values.toList(), preferred)
        val unclassified = PhonePickerPolicy.phones(saved, visible.values.toList(), preferred, true)
        val state = PhoneList(
            phones + if (showUnclassified) unclassified else emptyList(), searching, pending, message,
            unclassified.isNotEmpty(), showUnclassified, preferred
        )
        if (last != state) {
            last = state
            render(state)
        }
    }
}

internal data class PhoneList(
    val items: List<PhoneItem>,
    val searching: Boolean = false,
    val pairing: String? = null,
    val message: String? = null,
    val other: Boolean = false,
    val expanded: Boolean = false,
    val preferred: String? = null
)
