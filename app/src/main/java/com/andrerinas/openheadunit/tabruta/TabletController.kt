package com.andrerinas.openheadunit.tabruta

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.andrerinas.openheadunit.connection.ConnectionPriorityPolicy
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.main.HomePrimaryPolicy
import com.andrerinas.openheadunit.utils.Settings
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Owns the home view only while the host fragment has a view. */
class TabletController(
    private val host: Fragment,
    private val usb: () -> Unit,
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
    private var panel: WirelessPanel? = null
    private var phones: BluetoothPhones? = null
    private var updates: TabletUpdates? = null
    private var wasPairing = false
    private var selectedForRetry: PhoneItem? = null
    private var retryAssist = false
    private var openingRadio = false
    private var reopeningHotspot = false
    private val radioSettings = host.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (!attached || !openingRadio) return@registerForActivityResult
        openingRadio = false
        if (reopeningHotspot) {
            reopeningHotspot = false
            phoneHotspot()
        } else prepareWireless()
    }
    private val discoverable = host.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        phones?.invitationResult(it.resultCode > 0)
    }
    private val returnHome = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (ChargeLaunch.reveal()) return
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
        openingRadio = saved?.getBoolean("radioSettings") == true
        reopeningHotspot = saved?.getBoolean("hotspot") == true
        val restorePicker = saved?.getBoolean("picker") == true
        val restore = saved?.getString("destination")?.let(Destination::valueOf)
        registry.unregisterSavedStateProvider("tabruta.link")
        registry.registerSavedStateProvider("tabruta.link") {
            Bundle().apply {
                putString("pending", pending?.name)
                putBoolean("radioSettings", openingRadio)
                putBoolean("hotspot", reopeningHotspot)
                putBoolean("picker", screen?.showingWireless == true)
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
            { wireless() },
            ::phoneHotspot,
        )
        val owner = host.viewLifecycleOwner
        updates = TabletUpdates(host.requireActivity()).also { owner.lifecycle.addObserver(it) }
        owner.lifecycle.addObserver(TabletRejoin(ctx.applicationContext) {
            val home = screen
            !TabletExecution.local(settings) && !ChargeToConnect.blocked(ctx) && home != null && home.destination == Destination.CONNECT && !home.showingWireless &&
                !openingRadio && !usbSeen && pending == null && popup?.isShowing != true
        })
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                WirelessSession.state.collect { p ->
                    val home = screen ?: return@collect
                    if (TabletExecution.local(settings) || home.destination != Destination.CONNECT) return@collect
                    if (p.step == LinkStep.FAILED) ChargeLaunch.needsHelp()
                    if (p.step != LinkStep.IDLE) {
                        phones?.close()
                        phones = null
                        wirelessPanel().progress(p)
                    } else if (home.showingWireless && phones == null && !openingRadio) {
                        home.showConnection()
                    }
                }
            }
        }
        // The activity installs its exit callback after inflating the navigation
        // host. Give the visible panel priority only while this view is resumed.
        host.viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                host.requireActivity().onBackPressedDispatcher.addCallback(returnHome)
                if (!ChargeToConnect.blocked(ctx)) phones?.resume()
                ServerControl.resumed(ctx)
                if (screen?.destination == Destination.POWER) options?.power()
                if (screen?.destination == Destination.EXECUTION) execution()
                if (TabletExecution.local(settings)) {
                    screen?.localReady = AndroidAutoPackage.read(ctx).state == AndroidAutoPackage.State.READY
                    refresh()
                }
                screen?.let(ChargeCover::resume)
            }

            override fun onPause(owner: LifecycleOwner) {
                returnHome.remove()
            }
        })
        return panel.also { home ->
            screen = home
            home.onDestinationChanged = { inSettings ->
                if (wasPairing && !home.showingWireless) {
                    phones?.close()
                    phones = null
                    this@TabletController.panel = null
                    if (!ChargeToConnect.blocked(ctx) && WirelessSession.state.value.step != LinkStep.IDLE) {
                        if ((home.destination == Destination.POWER || home.destination == Destination.EXECUTION) &&
                            WirelessSession.hasReturnTarget(ctx))
                            WirelessSession.close()
                        else WirelessSession.stop(ctx)
                    }
                }
                wasPairing = home.showingWireless
                updateAvailability()
                returnHome.isEnabled = inSettings
                options?.silence()
            }
            home.onUsb = { choose(Link.USB) }
            home.onWireless = ::wireless
            home.onExecution = ::execution
            home.onLocal = ::localStart
            home.onPhone = { changeSource(false) }
            home.onTablet = { changeSource(true) }
            home.onAnotherPhone = { changeSource(false, another = true) }
            home.onOtherConnections = { options?.connections() }
            home.onUpdates = { TabletUpdates.settings(home.context) }
            home.onAssist = { host.startActivity(Intent(ctx, PhoneAssistActivity::class.java)) }
            home.onSettings = { options?.screen() }
            home.onAudio = { options?.audio() }
            home.onPower = { options?.power() }
            home.onHelp = { options?.help() }
            home.onAbout = { options?.about() }
            home.onExit = {
                val close = {
                    PhoneServer.cancel()
                    if (TabletExecution.local(settings) && ServerControl.owned(ctx) && App.provide(ctx).commManager.isConnected)
                        service(AapService.ACTION_DISCONNECT)
                    TabletExecution.reset()
                    ServerControl.afterStop { if (attached) exit() }
                }
                if (App.provide(ctx).commManager.isConnected) {
                    confirm("¿Cerrar TabRuta?", "Se interrumpirán la proyección y el audio.", "Cerrar", close)
                } else close()
            }
            home.onCancel = {
                PhoneServer.cancel()
                if (TabletExecution.local(settings)) {
                    TabletExecution.reset()
                    AapService.instance?.parkForCharge()
                    ChargeToConnect.startReceiver(ctx)
                } else {
                    WirelessSession.close()
                    cancel()
                }
            }
            home.onProject = project
            home.onDisconnect = {
                PhoneServer.cancel()
                if (TabletExecution.local(settings)) TabletExecution.reset()
                service(AapService.ACTION_DISCONNECT)
            }
            home.onStopRadio = ::disableWireless
            if (restore != null) home.navigate(restore)
            owner.lifecycleScope.launch {
                ServerControl.changes.collect {
                    if (screen === home) {
                        if (home.destination == Destination.EXECUTION) execution()
                        if (home.destination == Destination.POWER) options?.power()
                        refresh()
                    }
                }
            }
            owner.lifecycleScope.launch {
                PhoneServer.status.collect { if (screen === home && !TabletExecution.local(settings)) refresh() }
            }
            owner.lifecycleScope.launch {
                TabletExecution.stage.collect {
                    if (screen === home && TabletExecution.local(settings)) {
                        if (home.destination == Destination.EXECUTION) execution()
                        refresh()
                    }
                }
            }
            owner.lifecycleScope.launch {
                ChargeLaunch.screen.collect {
                    if (screen !== home) return@collect
                    if (ChargeLaunch.covering) {
                        popup?.dismiss()
                        options?.destroy()
                    }
                    this@TabletController.panel?.showChargeProgress(WirelessSession.state.value.step)
                    updateAvailability()
                    refresh()
                }
            }
            owner.lifecycleScope.launch {
                var waiting = ChargeToConnect.phase.value.waiting
                ChargeToConnect.phase.collect { phase ->
                    if (screen !== home) return@collect
                    if (phase.waiting) {
                        pending = null
                        openingRadio = false
                        reopeningHotspot = false
                        selectedForRetry = null
                        phones?.close()
                        phones = null
                        popup?.dismiss()
                        if (home.showingWireless) home.showConnection()
                        options?.silence()
                        updates?.idle(false)
                    }
                    if (waiting && phase == ChargePhase.POWERED && !home.showingWireless) {
                        home.showConnection()
                    }
                    waiting = phase.waiting
                    if (home.destination == Destination.POWER) options?.power()
                    refresh()
                }
            }
            if (restorePicker && !ChargeToConnect.blocked(ctx) && !openingRadio && WirelessSession.state.value.step == LinkStep.IDLE && pending == null) {
                home.post { if (screen === home && !App.provide(ctx).commManager.isConnected) prepareWireless() }
            }
        }
    }

    fun render(decision: HomePrimaryPolicy.Decision, found: Boolean) {
        usbSeen = found
        if (App.provide(ctx).commManager.isConnected) {
            if (!TabletExecution.local(settings)) WirelessSession.success()
            if (screen?.showingWireless == true && WirelessSession.state.value.step == LinkStep.IDLE)
                screen?.showConnection()
        }
        updateAvailability()
        screen?.update(decision, found, settings)
    }

    private fun updateAvailability() {
        updates?.idle(!TabletExecution.connecting && !ChargeLaunch.covering && !ChargeToConnect.blocked(ctx) &&
            screen?.showingWireless != true && !App.provide(ctx).commManager.isBusy)
    }

    private fun execution() {
        val home = screen ?: return
        ExecutionPage(home, ::localStart, ::downloadLatest, ::manageServer).show()
    }

    private fun manageServer() {
        if (ServerControl.enabled(ctx)) {
            confirm("¿Desactivar el servidor automático?", "Se retirará el acceso de TabRuta. Si el servidor sigue encendido, podrás pararlo desde Android Auto.", "Desactivar") {
                if (TabletExecution.stage.value in setOf(TabletExecution.Stage.PREPARING, TabletExecution.Stage.RECOVERING))
                    TabletExecution.reset()
                ServerControl.disable(ctx)
            }
            return
        }
        confirm("Servidor automático",
            "Solo en esta tablet. Primero activa las opciones de desarrollador de Android Auto tocando diez veces «Versión». Usa una red privada.\n\n" +
            "Accesibilidad permite leer la pantalla y pulsar botones. TabRuta solo busca el menú de Android Auto para iniciar su servidor al conectar, reiniciarlo una vez si no responde y pararlo al terminar, aunque ya estuviera encendido. También al conectar o quitar el cargador si activas esa opción.\n\n" +
            "Verás los ajustes unos segundos. La tablet debe estar desbloqueada. TabRuta no guarda ni envía el contenido de la pantalla. Puedes desactivarlo aquí.",
            if (ServerControl.bound) "Activar" else "Aceptar y abrir Accesibilidad") {
            ServerControl.enable(ctx)
        }
    }

    private fun downloadLatest() {
        val home = screen ?: return
        val sdk = Build.VERSION.SDK_INT
        val density = ctx.resources.displayMetrics.densityDpi
        popup?.dismiss()
        val dialog = MaterialAlertDialogBuilder(home.context).setTitle("Buscando Android Auto…")
            .setMessage("Buscando la versión estable más reciente para esta tablet en APKMirror.")
            .setNegativeButton("Cancelar", null).show()
        popup = dialog
        val work = host.viewLifecycleOwner.lifecycleScope.launch {
            val page = withContext(Dispatchers.IO) {
                runCatching { AndroidAutoReleases.latest(sdk, density) }.getOrDefault(AndroidAutoReleases.INDEX)
            }
            if (popup !== dialog || !dialog.isShowing) return@launch
            dialog.setOnDismissListener(null)
            dialog.dismiss()
            popup = null
            if (screen !== home || !host.isResumed || home.destination != Destination.EXECUTION ||
                !TabletExecution.local(settings) || ChargeLaunch.covering) return@launch
            if (page == AndroidAutoReleases.INDEX) Toast.makeText(ctx,
                "No se pudo elegir una versión. Se abrirá la lista de Android Auto.", Toast.LENGTH_LONG).show()
            AndroidAutoPackage.download(ctx, page)
        }
        dialog.setOnDismissListener { work.cancel() }
    }

    private fun changeSource(native: Boolean, another: Boolean = false) {
        val home = screen ?: return
        val apply = {
            pending = null
            openingRadio = false
            reopeningHotspot = false
            selectedForRetry = null
            phones?.close()
            phones = null
            panel = null
            TabletExecution.select(ctx, native, choosePhone = another)
            if (native) execution() else home.showConnection()
            refresh()
            if (another) {
                host.viewLifecycleOwner.lifecycleScope.launch {
                    val done = withTimeoutOrNull(8_000) {
                        while (AapService.instance?.isStopping == true) delay(100)
                        true
                    }
                    if (screen !== home || home.destination != Destination.CONNECT ||
                        TabletExecution.local(settings) || !host.isResumed) return@launch
                    if (done == true) wireless()
                    else Toast.makeText(ctx, "La sesión anterior sigue cerrándose. Vuelve a elegir el móvil.", Toast.LENGTH_LONG).show()
                }
            }
            Unit
        }
        if (App.provide(ctx).commManager.isBusy || TabletExecution.connecting || WirelessSession.isJoining()) {
            confirm(if (another) "¿Cambiar de móvil?" else "¿Cambiar el origen de Android Auto?",
                "Se cerrará la conexión actual. Los móviles vinculados se conservarán.", "Cambiar", apply)
        } else apply()
    }

    private fun localStart() {
        if (!attached || !TabletExecution.local(settings)) return
        if (AndroidAutoPackage.read(ctx).state != AndroidAutoPackage.State.READY) return execution()
        screen?.showConnection()
        if (!TabletExecution.connecting) choose(Link.LOCAL)
    }

    fun wireless() {
        selectedForRetry = null
        retryAssist = false
        choose(Link.WIRELESS)
    }

    private fun choose(link: Link) {
        if (!attached || pending != null || (link == Link.LOCAL) != TabletExecution.local(settings)) return
        PhoneServer.cancel()
        if (ChargeToConnect.blocked(ctx)) {
            options?.power()
            return
        }
        if (App.provide(ctx).commManager.isConnected) {
            project()
            return
        }
        if (!settings.hasAcceptedDisclaimer) {
            confirm(
                "Configura la tablet con el vehículo parado",
                "Fíjala sin tapar la vista y respeta las normas de circulación. TabRuta es un receptor independiente, sin certificación de Google.\n\n" +
                    (if (link != Link.WIRELESS) "" else if (Build.VERSION.SDK_INT < 31)
                        "Android pide ubicación precisa para buscar el móvil y crear la red Wi-Fi. TabRuta no consulta tu posición GPS.\n\n"
                    else "Dispositivos cercanos permite vincular el móvil. Android puede pedir ubicación precisa para reconocer la red Wi-Fi. TabRuta no consulta tu posición GPS.\n\n") +
                    "El micrófono y las notificaciones son opcionales.",
                "Aceptar y continuar"
            ) {
                TabletProfile.accept(ctx, settings)
                request(link)
            }
        } else request(link)
    }

    private fun request(link: Link) {
        val missing = TabletProfile.permissions(ctx, settings, link).filterNot(::granted).toMutableList()
        if (Manifest.permission.ACCESS_FINE_LOCATION in missing &&
            Manifest.permission.ACCESS_COARSE_LOCATION !in missing) {
            // Asking to upgrade approximate access also requires both entries on Android 12+.
            missing.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (missing.isEmpty()) connect(link)
        else {
            pending = link
            grant.launch(missing.toTypedArray())
        }
    }

    private fun connect(link: Link) {
        if (!attached || ChargeToConnect.blocked(ctx)) return
        if ((link == Link.LOCAL) != TabletExecution.local(settings)) return
        // Android can withdraw a one-time microphone grant between two connections.
        if (!granted(Manifest.permission.RECORD_AUDIO)) settings.useHeadUnitMicrophone = false
        refresh()
        when (link) {
            Link.USB -> {
                disableWireless()
                if (usbSeen) usb() else confirm(
                    "Conecta un cable de datos",
                    "Desbloquea el móvil y conéctalo al USB-C de la tablet. En las preferencias USB, la tablet debe controlar la conexión. Elige Android Auto en el móvil y acepta el permiso en la tablet.\n\nSi no se detecta, prueba otro cable o un adaptador OTG en la tablet.",
                    "Buscar por USB", usb
                )
            }
            Link.LOCAL -> {
                screen?.showConnection()
                TabletExecution.request(ctx)
            }
            Link.WIRELESS -> prepareWireless()
            Link.SERVER -> {
                service(AapService.ACTION_STOP_WIRELESS)
                TabletProfile.select(settings, Link.SERVER)
                networkList()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun prepareWireless() {
        if (!attached || openingRadio || TabletExecution.local(settings) || ChargeToConnect.blocked(ctx) || App.provide(ctx).commManager.isConnected) return
        if (App.provide(ctx).commManager.isBusy) {
            Toast.makeText(ctx, "Ya hay una conexión en curso. Espera a que termine.", Toast.LENGTH_SHORT).show()
            return
        }
        val missing = TabletProfile.requiredRadioPermissions(Build.VERSION.SDK_INT).filterNot(::granted)
        if (missing.isNotEmpty()) {
            val required = when {
                Build.VERSION.SDK_INT < 31 -> "Ubicación precisa"
                Build.VERSION.SDK_INT < 33 -> "Dispositivos cercanos y Ubicación precisa"
                else -> "Dispositivos cercanos"
            }
            confirm("Revisa los permisos", "Permite $required para buscar tu móvil. También puedes usar un cable de datos.",
                "Abrir ajustes") {
                configureRadio(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            }
            return
        }
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null) {
            confirm("Bluetooth no disponible", "Puedes usar el punto de acceso del móvil o un cable USB-C.",
                "Usar el móvil", ::phoneHotspot)
            return
        }
        if (!runCatching { adapter.isEnabled }.getOrDefault(false)) {
            confirm("Activa Bluetooth", "Es necesario para vincular y reconocer tu móvil.", "Activar") {
                configureRadio(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            }
            return
        }
        if (ctx.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled != true) {
            confirm("Activa el Wi-Fi", "La tablet crea una red local para la proyección. No hace falta un router.", "Abrir Wi-Fi") {
                configureRadio(Intent(AndroidSettings.Panel.ACTION_WIFI))
            }
            return
        }
        if (!OwnWifiAddress.enabled(ctx)) {
            confirm("Activa la ubicación", "Android puede ocultar la dirección de la red Wi-Fi si este ajuste está apagado. Actívalo y vuelve aquí. TabRuta no lee tu posición GPS.", "Abrir ubicación") {
                configureRadio(Intent(AndroidSettings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            return
        }
        val retry = selectedForRetry
        selectedForRetry = null
        if (retry != null && runCatching { adapter.bondedDevices.any { it.address == retry.address } }.getOrDefault(false)) {
            if (WirelessSession.isJoining()) return
            WirelessSession.start(ctx, retry.copy(bonded = true), retryAssist)
            return
        }
        if (WirelessSession.state.value.step != LinkStep.IDLE) WirelessSession.stop(ctx)
        phones?.close()
        val ui = wirelessPanel()
        phones = BluetoothPhones(ctx, adapter, settings.nativeProvenPhones.toSet(),
            WirelessSession.preferred(ctx), ui::phones) { device ->
            phones = null
            if (App.provide(ctx).commManager.isBusy) screen?.showConnection()
            else WirelessSession.start(ctx, device)
        }.also {
            it.open()
            if (retry != null && !retry.bonded) it.repair(retry)
        }
    }

    private fun wirelessPanel(): WirelessPanel {
        panel?.let { return it }
        val home = requireNotNull(screen)
        return WirelessPanel(
            home, { phones?.pick(it) }, { phones?.search() },
            {
                phones?.invite()
                try {
                    discoverable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                        .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
                } catch (_: RuntimeException) {
                    phones?.invitationResult(false)
                    openSettings(AndroidSettings.ACTION_BLUETOOTH_SETTINGS)
                }
            },
            { phones?.toggleUnclassified() },
            { disableWireless(); wireless() }, { retry(false) }, { retry(true) },
            ::phoneHotspot, { home.showConnection(); choose(Link.USB) }, { home.showConnection() }
        ).also { panel = it; it.open() }
    }

    private fun retry(assisted: Boolean) {
        if (WirelessSession.state.value.step != LinkStep.FAILED || WirelessSession.isJoining()) return
        if (WirelessSession.state.value.checkPairing) {
            screen?.showConnection()
            openSettings(AndroidSettings.ACTION_BLUETOOTH_SETTINGS)
            return
        }
        val phone = WirelessSession.state.value.phone ?: return wireless()
        selectedForRetry = phone
        retryAssist = assisted
        if (Build.VERSION.SDK_INT >= 33 && !OwnWifiAddress.precise(ctx) && !assisted &&
            WirelessSession.state.value.offerAssist) {
            confirm("Permite ubicación precisa", "One UI puede ocultar la red de la tablet sin este permiso. En Permisos → Ubicación, selecciona Mientras se usa la aplicación y activa Usar ubicación precisa.", "Abrir ajustes") {
                configureRadio(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            }
        } else prepareWireless()
    }

    private fun configureRadio(intent: Intent) {
        openingRadio = true
        try { radioSettings.launch(intent) }
        catch (_: RuntimeException) {
            openingRadio = false
            reopeningHotspot = false
            Toast.makeText(ctx, "Revisa este ajuste en Android y vuelve a Sin cables.", Toast.LENGTH_LONG).show()
        }
    }

    private fun phoneHotspot() {
        if (!attached || TabletExecution.local(settings) || ChargeToConnect.blocked(ctx)) return
        phones?.close()
        phones = null
        screen?.showConnection()
        disableWireless()
        popup?.dismiss()
        popup = MaterialAlertDialogBuilder(screen?.context ?: ctx)
            .setTitle("Punto de acceso del móvil")
            .setMessage("Conecta la tablet al punto de acceso de tu móvil.\n\n" +
                "En Android Auto del móvil, toca diez veces «Versión» y abre ⋮ → Iniciar servidor de la unidad principal.\n\n" +
                "Usa una red privada y detén el servidor al terminar. Con «Sin cables» puedes dejarlo apagado.")
            .setNeutralButton("Abrir Wi-Fi") { _, _ ->
                reopeningHotspot = true
                configureRadio(Intent(AndroidSettings.Panel.ACTION_WIFI))
            }
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Conectar") { _, _ -> connectGateway() }.show()
    }

    private fun connectGateway() {
        if (!attached || TabletExecution.local(settings) || ChargeToConnect.blocked(ctx) || App.provide(ctx).commManager.isBusy) return
        val manager = ctx.getSystemService(ConnectivityManager::class.java)
        val gateway = manager?.let { runCatching { PhoneServer.gateway(it) }.getOrNull() }
        if (gateway == null) {
            confirm("Elige la red del móvil", "Conecta la tablet al punto de acceso de tu móvil y vuelve aquí.", "Abrir Wi-Fi") {
                reopeningHotspot = true
                configureRadio(Intent(AndroidSettings.Panel.ACTION_WIFI))
            }
            return
        }
        val app = App.provide(ctx)
        TabletProfile.select(settings, Link.SERVER)
        service(AapService.ACTION_CONNECT_SOCKET)
        host.viewLifecycleOwner.lifecycleScope.launch {
            if (!TabletExecution.local(settings) && !ChargeToConnect.blocked(ctx)) app.commManager.connect(gateway, 5277, ConnectionPriorityPolicy.Tier.USER)
        }
    }

    private fun disableWireless() {
        WirelessSession.stop(ctx)
        refresh()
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

    fun pause() { options?.silence(); phones?.pause() }
    fun destroy() {
        phones?.close()
        phones = null
        panel = null
        updates = null
        wasPairing = false
        returnHome.isEnabled = false
        returnHome.remove()
        options?.destroy()
        options = null
        popup?.dismiss()
        popup = null
        screen = null
    }
}
