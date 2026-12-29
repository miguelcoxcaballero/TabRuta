package com.andrerinas.openheadunit.tabruta

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.main.HomePrimaryPolicy
import com.andrerinas.openheadunit.utils.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Owns the home view only while the host fragment has a view. */
class TabletController(
    private val host: Fragment,
    private val usb: () -> Unit,
    private val wifi: () -> Unit,
    private val networkList: () -> Unit,
    private val cancel: () -> Unit,
    private val project: () -> Unit,
    private val exit: () -> Unit,
    private val refresh: () -> Unit,
) {
    private val ctx get() = host.requireContext()
    private val settings get() = App.provide(ctx).settings
    private var screen: TabletHome? = null
    val attached get() = screen != null
    private var popup: AlertDialog? = null
    private var options: TabletOptions? = null
    private var pending: Link? = null
    private var usbSeen = false
    private val returnHome = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            screen?.showConnection()
        }
    }

    private val grant = host.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val link = pending
        pending = null
        if (!attached || link == null) return@registerForActivityResult
        TabletProfile.rememberRequests(ctx, result.keys)
        connect(link)
    }

    private val grantMicrophone = host.registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!attached) return@registerForActivityResult
        settings.useHeadUnitMicrophone = allowed
        refresh()
        options?.audio()
        if (!allowed) appPermissionHelp("Para usar el asistente de voz, permite el micrófono en los ajustes de TabRuta.")
    }

    fun create(inflater: LayoutInflater, container: ViewGroup?): View {
        val registry = host.savedStateRegistry
        val saved = registry.consumeRestoredStateForKey("tabruta.link")
        pending = saved?.getString("pending")?.let(Link::valueOf)
        val restore = saved?.getString("destination")?.let(Destination::valueOf)
        registry.unregisterSavedStateProvider("tabruta.link")
        registry.registerSavedStateProvider("tabruta.link") {
            Bundle().apply {
                putString("pending", pending?.name)
                putString("destination", screen?.destination?.name)
            }
        }
        val panel = TabletHome(inflater.context)
        options = TabletOptions(
            host,
            panel,
            refresh,
            { grantMicrophone.launch(Manifest.permission.RECORD_AUDIO) },
            { choose(Link.SERVER) },
            { openSettings(AndroidSettings.ACTION_BLUETOOTH_SETTINGS) },
            { disableWireless() },
        )
        // The activity installs its exit callback after inflating the navigation
        // host. Give the visible panel priority only while this view is resumed.
        host.viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                host.requireActivity().onBackPressedDispatcher.addCallback(returnHome)
            }

            override fun onPause(owner: LifecycleOwner) {
                returnHome.remove()
            }
        })
        return panel.also { home ->
            screen = home
            home.onDestinationChanged = { inSettings ->
                returnHome.isEnabled = inSettings
                options?.silence()
            }
            home.onUsb = { choose(Link.USB) }
            home.onWireless = ::wireless
            home.onSettings = { options?.screen() }
            home.onAudio = { options?.audio() }
            home.onHelp = { options?.help() }
            home.onAbout = { options?.about() }
            home.onExit = {
                if (App.provide(ctx).commManager.isConnected) {
                    confirm("¿Cerrar TabRuta?", "Se interrumpirán la proyección y el audio.", "Cerrar", exit)
                } else exit()
            }
            home.onCancel = cancel
            home.onProject = project
            home.onDisconnect = { service(AapService.ACTION_DISCONNECT) }
            home.onStopRadio = ::disableWireless
            if (restore != null) home.navigate(restore)
        }
    }

    fun render(decision: HomePrimaryPolicy.Decision, found: Boolean) {
        usbSeen = found
        screen?.update(decision, found, settings)
    }

    fun wireless() = choose(Link.WIRELESS)

    private fun choose(link: Link) {
        if (!attached || pending != null) return
        if (App.provide(ctx).commManager.isConnected) {
            project()
            return
        }
        if (!settings.hasAcceptedDisclaimer) {
            confirm(
                "Configura la tablet con el vehículo parado",
                "Fíjala sin tapar la vista y respeta las normas de circulación. TabRuta es un receptor independiente, sin certificación de Google.\n\n" +
                    "El micrófono sirve para hablar con el asistente y las notificaciones permiten gestionar la sesión. Puedes rechazarlos y seguir usando la pantalla.",
                "Aceptar y continuar"
            ) {
                TabletProfile.accept(ctx, settings)
                request(link)
            }
        } else request(link)
    }

    private fun request(link: Link) {
        val missing = TabletProfile.permissions(ctx, settings, link).filterNot(::granted)
        if (missing.isEmpty()) connect(link)
        else {
            pending = link
            grant.launch(missing.toTypedArray())
        }
    }

    private fun connect(link: Link) {
        if (!attached) return
        // Android can withdraw a one-time microphone grant between two connections.
        if (!granted(Manifest.permission.RECORD_AUDIO)) settings.useHeadUnitMicrophone = false
        refresh()
        when (link) {
            Link.USB -> {
                disableWireless()
                if (usbSeen) usb() else confirm(
                    "Conecta un cable de datos",
                    "Desbloquea el móvil y conéctalo al USB-C de la Tab S8. En las preferencias USB, la tablet debe controlar la conexión. Elige Android Auto en el móvil y acepta el permiso en la tablet.\n\nSi no se detecta, prueba otro cable o un adaptador OTG en la tablet.",
                    "Buscar por USB", usb
                )
            }
            Link.WIRELESS -> prepareWireless()
            Link.SERVER -> {
                service(AapService.ACTION_STOP_WIRELESS)
                TabletProfile.select(settings, Link.SERVER)
                networkList()
            }
        }
    }

    @SuppressLint("MissingPermission") // Each permission is checked again after the Android dialog.
    private fun prepareWireless() {
        val missing = TabletProfile.wirelessPermissions(Build.VERSION.SDK_INT).filterNot(::granted)
        if (missing.isNotEmpty()) {
            val more = if (Build.VERSION.SDK_INT < 33) " y Ubicación precisa" else ""
            appPermissionHelp("Permite Dispositivos cercanos$more para enlazar el móvil por Bluetooth y Wi-Fi Direct. También puedes usar un cable de datos.")
            return
        }
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)) {
            confirm("Enlace inalámbrico no disponible", "Este dispositivo no ofrece Bluetooth y Wi-Fi Direct. Prueba la conexión por USB.", "Usar USB") { choose(Link.USB) }
            return
        }
        if (ctx.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled != true) {
            confirm("Activa la Wi-Fi", "Activa la Wi-Fi de la tablet y del móvil. Vuelve y pulsa Sin cables. La conexión directa no necesita un router.", "Abrir Wi-Fi") {
                openSettings(AndroidSettings.ACTION_WIFI_SETTINGS)
            }
            return
        }
        if (Build.VERSION.SDK_INT < 33 && ctx.getSystemService(LocationManager::class.java)?.isLocationEnabled != true) {
            confirm("Activa la ubicación", "Android 12 la necesita para descubrir dispositivos Wi-Fi Direct. Vuelve y pulsa Sin cables.", "Abrir ubicación") {
                openSettings(AndroidSettings.ACTION_LOCATION_SOURCE_SETTINGS)
            }
            return
        }
        try {
            if (!adapter.isEnabled) {
                pairingHelp()
                return
            }
            TabletProfile.select(settings, Link.WIRELESS)
            // Advertise the receiver before the first pairing, not only after bonding.
            service(AapService.ACTION_START_WIRELESS)
            refresh()
            if (adapter.bondedDevices.isEmpty()) pairingHelp() else wifi()
        } catch (_: SecurityException) {
            appPermissionHelp("Android no ha permitido leer los dispositivos vinculados. Revisa Dispositivos cercanos.")
        }
    }

    private fun pairingHelp() = confirm(
        "Vincula el móvil por Bluetooth",
        "En la tablet, abre Bluetooth y elige tu móvil. Confirma el mismo código en ambos dispositivos. Regresa a TabRuta y pulsa Sin cables de nuevo. Acepta Android Auto en el móvil.",
        "Abrir Bluetooth"
    ) { openSettings(AndroidSettings.ACTION_BLUETOOTH_SETTINGS) }

    private fun disableWireless() {
        if (settings.showsWifi() || settings.wifiConnectionMode != WifiLauncherMode.NATIVE) {
            TabletProfile.select(settings, Link.USB)
            service(AapService.ACTION_STOP_WIRELESS)
            refresh()
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    private fun service(action: String) {
        ContextCompat.startForegroundService(ctx, Intent(ctx, AapService::class.java).setAction(action))
    }

    private fun openSettings(action: String) {
        val intent = Intent(action)
        if (action == AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS) intent.data = Uri.parse("package:" + ctx.packageName)
        if (intent.resolveActivity(ctx.packageManager) != null) host.startActivity(intent)
        else Toast.makeText(ctx, "Abre Ajustes en la tablet y vuelve a TabRuta.", Toast.LENGTH_LONG).show()
    }

    private fun appPermissionHelp(message: String) = confirm("Revisa los permisos", message, "Abrir ajustes") {
        openSettings(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS)
    }

    private fun confirm(title: String, message: String, accept: String, action: () -> Unit) {
        popup?.dismiss()
        popup = MaterialAlertDialogBuilder(screen?.context ?: ctx).setTitle(title).setMessage(message)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton(accept) { _, _ -> if (attached) action() }
            .show()
    }

    fun pause() { options?.silence() }
    fun destroy() {
        returnHome.isEnabled = false
        returnHome.remove()
        options?.destroy()
        options = null
        popup?.dismiss()
        popup = null
        screen = null
    }
}
