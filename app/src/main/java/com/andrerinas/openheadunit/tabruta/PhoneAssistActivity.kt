package com.andrerinas.openheadunit.tabruta

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.andrerinas.openheadunit.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Optional foreground screen on the phone. It does not host a projection service or run at boot. */
@SuppressLint("MissingPermission")
class PhoneAssistActivity : AppCompatActivity() {
    private lateinit var ui: TabletDesign
    private lateinit var body: LinearLayout
    private var work: Job? = null
    private var done = false
    private var asked = false
    private var error: String? = null
    private val permissions = buildList {
        if (android.os.Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
    }.toTypedArray()
    private val grant: androidx.activity.result.ActivityResultLauncher<Array<String>> = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = TabletDesign(this)
        body = ui.vertical().apply { gravity = Gravity.CENTER_HORIZONTAL }
        val root = ui.scroll(body).apply { setBackgroundColor(ui.surface) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            windowInsets
        }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (work?.isActive != true) show()
    }

    private fun showPage(note: String): LinearLayout {
        body.removeAllViews()
        return ui.page("Ayudar a mi tablet").also {
            body.addView(it, ui.lp(if (ui.width > 710) 680 else FULL))
            it.addView(ui.note(note))
        }
    }

    private fun configure(action: Intent) {
        try { startActivity(action) }
        catch (_: android.content.ActivityNotFoundException) {
            error = "Abre Ajustes en el móvil para revisar este permiso."
            show()
        }
    }

    private fun show(): Unit = with(ui) {
        if (isFinishing || isDestroyed) return@with
        val content = showPage(if (done) "Dirección enviada. Vuelve a la tablet y acepta Android Auto en este móvil."
            else "En la tablet, pulsa «Completar desde el móvil». Elige aquí tu tablet vinculada para compartir únicamente la dirección de su red de TabRuta.")
        this@PhoneAssistActivity.error?.let { content.addView(label(it, 15, ui.error), lp()) }
        fun addButton(name: String, icon: Int, click: () -> Unit) =
            content.addView(ui.button(name, icon, click), lp().apply { topMargin = dp(10) })
        if (!done) {
            val radio = getSystemService(BluetoothManager::class.java)?.adapter
            when {
                permissions.any { ContextCompat.checkSelfPermission(this@PhoneAssistActivity, it) != PackageManager.PERMISSION_GRANTED } -> {
                    val required = if (android.os.Build.VERSION.SDK_INT >= 31)
                        "Dispositivos cercanos y Ubicación precisa" else "Ubicación precisa"
                    content.addView(note("Android pide $required para reconocer la red Wi-Fi de la tablet. TabRuta no consulta tu posición GPS."))
                    addButton(if (asked) "Revisar permisos" else "Continuar", R.drawable.ruta_settings_bluetooth) {
                        if (asked) configure(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName"))) else grant.launch(permissions)
                    }
                }
                !OwnWifiAddress.enabled(this@PhoneAssistActivity) -> addButton("Activar ubicación", R.drawable.ruta_troubleshoot) {
                    configure(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
                applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled != true ->
                    addButton("Activar Wi-Fi", R.drawable.ruta_network_wifi) { configure(Intent(Settings.Panel.ACTION_WIFI)) }
                radio == null -> content.addView(note("Este móvil necesita Bluetooth."))
                !runCatching { radio.isEnabled }.getOrDefault(false) ->
                    addButton("Activar Bluetooth", R.drawable.ruta_bluetooth) { configure(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                else -> {
                    val tablets = runCatching { radio.bondedDevices.filter { device ->
                        device.type != BluetoothDevice.DEVICE_TYPE_LE && device.bluetoothClass?.majorDeviceClass !in
                            setOf(BluetoothClass.Device.Major.AUDIO_VIDEO, BluetoothClass.Device.Major.WEARABLE,
                                BluetoothClass.Device.Major.PERIPHERAL, BluetoothClass.Device.Major.HEALTH)
                    }.sortedByDescending { it.name?.contains("Tab", ignoreCase = true) == true } }.getOrDefault(emptyList())
                    for (device in tablets) {
                        val name = runCatching { device.alias ?: device.name }.getOrNull() ?: "Tablet · ${device.address.takeLast(5)}"
                        content.addView(Action(R.drawable.ruta_tablet, name, "Confirmar la red de esta tablet") {
                            send(device)
                        }.view, lp())
                    }
                    if (tablets.isEmpty()) content.addView(note("Primero vincula la tablet y el móvil por Bluetooth."))
                    addButton("Abrir Bluetooth", R.drawable.ruta_bluetooth) { configure(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                }
            }
        }
        addButton(if (done) "Listo" else "Volver", R.drawable.ruta_devices) { finish() }
    }

    private fun send(device: BluetoothDevice) {
        if (work?.isActive == true) return
        val content = showPage("Conectando con la tablet…")
        content.addView(ui.button("Cancelar", R.drawable.ruta_pause) { finish() })
        work = lifecycleScope.launch {
            done = PhoneRelay.help(applicationContext, device) { ssid ->
                content.addView(ui.note("Comprobando «$ssid»…"))
            }
            error = if (done) null else "No se pudo confirmar la red. Acerca los equipos, vuelve a pulsar «Completar desde el móvil» en la tablet e inténtalo otra vez."
            show()
        }
    }
}
