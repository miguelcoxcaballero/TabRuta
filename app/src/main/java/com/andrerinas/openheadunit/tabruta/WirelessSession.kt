package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.ConnectionStageTracker
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.connection.wifi.modes.WifiLauncherNative
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy
import com.andrerinas.openheadunit.utils.ConnectionIssue
import com.andrerinas.openheadunit.utils.ConnectionIssues
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One explicit phone choice survives an activity recreation and at most one network change.
 * All mutations run on Main. No Activity, BluetoothDevice or network secret is held here.
 */
internal object WirelessSession {
    private const val PREFS = "tabruta"
    private const val LAST_PHONE = "phone-choice"
    private const val WORKING_PHONE = "successful-phone"
    private const val WORKING_ROUTE = "successful-route"
    private val current = MutableStateFlow(LinkState())
    val state = current.asStateFlow()
    private var running: Attempt? = null
    private var lastReturn = -1L
    private var lastTiming: LinkTimings? = null
    private var directAddressHidden = false

    fun diagnostics() = lastTiming?.report().orEmpty()

    fun isJoining(): Boolean {
        val radio = AapService.instance?.wifiLauncherManager?.active as? WifiLauncherNative
        val handshake = radio?.handshakeManager ?: return false
        return handshake.isHandshakeInFlight() || handshake.isHandoffSettling()
    }

    fun preferred(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LAST_PHONE, null)
            ?: App.provide(ctx).settings.lastConnectedNativeMac.takeIf { it.isNotBlank() }

    fun start(context: Context, phone: PhoneItem, assisted: Boolean = false) {
        val ctx = context.applicationContext
        val app = App.provide(ctx)
        if (TabletExecution.local(app.settings)) return
        if (ChargeToConnect.blocked(ctx) || !phone.bonded || app.commManager.isBusy || isJoining()) return
        if (running?.phone?.address.equals(phone.address, true) && running?.assisted == assisted) return
        close()
        val s = app.settings
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val working = if (prefs.getString(WORKING_PHONE, null).equals(phone.address, true))
            NativeStrategy.entries.firstOrNull { it.id == prefs.getInt(WORKING_ROUTE, -1) } else null
        val plan = WirelessPolicy.routes(ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT),
            working, directAddressHidden || s.connectionIssueBssidAtEpochMs > 0L, assisted)
        if (plan.isEmpty()) {
            current.value = LinkState(phone, LinkStep.FAILED, detail = "Esta tablet no ofrece Wi-Fi Direct.")
            return
        }
        // Check before replacing the list: the existing radio must already belong to this phone.
        val service = AapService.instance
        val existing = (service?.wifiLauncherManager?.active as? WifiLauncherNative)?.takeIf {
            TabletLinkPolicy.canReuse(
                sameTarget = s.nativeOnlyListedPhones && s.nativePhonesList.singleOrNull().equals(phone.address, true),
                sameNetwork = s.showsWifi() && s.wifiConnectionMode == WifiLauncherMode.NATIVE &&
                    it.strategy == plan.first(),
                live = it.hasLiveNetwork() == true, creating = it.networkComingUp() == true,
                active = it.handshakeManager?.isActive() == true,
                paused = service == null || service.userExitedAA || service.wirelessCancelledByUser() ||
                    it.handshakeManager?.canResumeSelectedPhone() == false,
                assisted = assisted
            )
        }
        // Never auto-wake a speaker or a different household member during the handoff.
        s.nativePhonesList = listOf(phone.address)
        s.nativeOnlyListedPhones = true
        prefs.edit().putString(LAST_PHONE, phone.address).apply()
        val a = Attempt(ctx, phone, plan, assisted, reuse = existing)
        running = a
        a.begin(0)
    }

    /** Stops just the observer. The caller decides if an established receiver must stay up. */
    fun close() {
        running?.bond?.close()
        running?.scope?.cancel()
        running = null
        current.value = LinkState()
    }

    /** The next power cycle can reuse the proven route even after a short stop. */
    fun park() {
        close()
        lastReturn = -1L
    }

    fun hasReturnTarget(ctx: Context): Boolean {
        val s = App.provide(ctx).settings
        val working = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(WORKING_PHONE, null)
        return !working.isNullOrBlank() && s.hasAcceptedDisclaimer && s.showsWifi() &&
            s.wifiConnectionMode == WifiLauncherMode.NATIVE && s.nativeOnlyListedPhones &&
            working.equals(preferred(ctx), true) && working.equals(s.nativePhonesList.singleOrNull(), true)
    }

    /** A cut during fallback must not replace the route of the last real projection. */
    fun restoreForPower(ctx: Context) {
        if (running != null || !hasReturnTarget(ctx)) return
        val app = App.provide(ctx)
        if (app.commManager.isBusy) return
        val id = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(WORKING_ROUTE, -1)
        val route = NativeStrategy.entries.firstOrNull { it.id == id } ?: return
        val supported = WirelessPolicy.routes(ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT),
            route, earlierDirectFailure = false, assisted = false).first()
        if (app.settings.nativeApStrategy != supported) app.settings.nativeApStrategy = supported
    }

    fun canAutoStart(service: AapService) = savedPhone(service) != null

    fun stop(ctx: Context) {
        running?.timings?.cancelled(SystemClock.elapsedRealtime())
        close()
        val app = App.provide(ctx)
        if (app.commManager.isConnected || TabletExecution.local(app.settings)) return
        if (app.settings.showsWifi() || app.settings.wifiConnectionMode != WifiLauncherMode.NATIVE) {
            TabletProfile.select(app.settings, Link.USB)
            if (AapService.instance != null) command(ctx, AapService.ACTION_STOP_WIRELESS)
        }
    }

    fun command(ctx: Context, action: String): Boolean = try {
        ContextCompat.startForegroundService(ctx, Intent(ctx, AapService::class.java).setAction(action))
        true
    } catch (_: IllegalStateException) { false }
      catch (_: SecurityException) { false }

    fun checking(launcher: WifiLauncherNative) {
        running?.takeIf { it.applies(launcher) && !it.sent }?.change(LinkStep.CHECKING)
    }

    fun assistance(launcher: WifiLauncherNative, ssid: String): String? {
        val a = running?.takeIf { it.applies(launcher) && it.assisted && !it.sent } ?: return null
        if (!WirelessPolicy.ours(ssid)) return null
        a.change(LinkStep.ASSISTING, ssid)
        return a.phone.address
    }

    fun issue(launcher: WifiLauncherNative, issue: ConnectionIssue) {
        running?.takeIf { it.applies(launcher) }?.problem(issue)
    }

    /** True means a user-selected attempt owns the wake, including duplicate credential callbacks. */
    fun ready(launcher: WifiLauncherNative): Boolean {
        val a = running ?: return false
        if (!a.applies(launcher)) return true
        a.ready(launcher)
        // The engine applies its own cancellation, cooldown and handoff policies for
        // automatic wakes. Explicit selections alone take ownership of the wake.
        return !a.automatic
    }

    fun success() {
        val attempt = running ?: return
        val comm = App.provide(attempt.ctx).commManager
        attempt.observeSignals()
        // Keep showing progress while a real socket is negotiating Android Auto.
        if (comm.acceptedWirelessSession != null &&
            comm.connectionState.value !is CommManager.ConnectionState.TransportStarted) {
            attempt.change(LinkStep.SECURING)
        } else close()
    }

    fun projected(service: AapService) {
        val app = App.provide(service)
        val s = app.settings
        val radio = service.wifiLauncherManager.active as? WifiLauncherNative ?: return
        if (app.commManager.acceptedWirelessSession == null || !s.showsWifi() ||
            !s.nativeOnlyListedPhones || s.wifiConnectionMode != WifiLauncherMode.NATIVE) return
        val target = s.nativePhonesList.singleOrNull() ?: return
        if (!target.equals(preferred(service), true)) return
        if (s.lastConnectedNativeMac.isNotBlank() && !target.equals(s.lastConnectedNativeMac, true)) return
        running?.observeSignals()
        lastTiming?.projected(SystemClock.elapsedRealtime())
        if (radio.strategy == NativeStrategy.WIFI_DIRECT) directAddressHidden = false
        service.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(WORKING_PHONE, target).putInt(WORKING_ROUTE, radio.strategy.id).apply()
        WirelessPolicy.handled.forEach { ConnectionIssues.clear(service, it) }
        success()
    }

    /** A radio event alone must never initiate a new pairing or lift a deliberate pause. */
    @android.annotation.SuppressLint("MissingPermission")
    private fun savedPhone(service: AapService): PhoneItem? {
        val ctx = service.applicationContext
        val app = App.provide(ctx)
        val s = app.settings
        if (ChargeToConnect.blocked(ctx) || service.isStopping ||
            current.value.step != LinkStep.IDLE || running != null || !s.hasAcceptedDisclaimer ||
            service.userExitedAA || service.wirelessCancelledByUser() || app.commManager.isBusy ||
            !s.showsWifi() || s.wifiConnectionMode != WifiLauncherMode.NATIVE ||
            com.andrerinas.openheadunit.utils.Settings.isWirelessPausedByBootLoop(ctx)) return null
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val working = prefs.getString(WORKING_PHONE, null) ?: return null
        val permitted = TabletProfile.requiredRadioPermissions(android.os.Build.VERSION.SDK_INT).all {
            ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
        }
        if (!permitted || !OwnWifiAddress.enabled(ctx) ||
            ctx.getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled != true) return null
        val devices = runCatching {
            ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
                ?.takeIf { it.isEnabled }?.bondedDevices?.associateBy { it.address }
        }.getOrNull() ?: return null
        val address = WirelessPolicy.autoTarget(
            working, preferred(ctx), s.nativeOnlyListedPhones, s.nativePhonesList, devices.keys,
            s.showsWifi() && s.wifiConnectionMode == WifiLauncherMode.NATIVE, permitted,
            app.commManager.isBusy, service.userExitedAA || service.wirelessCancelledByUser()
        ) ?: return null
        val device = devices[address] ?: return null
        val label = runCatching { device.phoneLabel() }.getOrNull().orEmpty()
        return PhoneItem(address, label, true, proven = true)
    }

    /** Foreground and adapter-restored paths join the engine's existing receiver. */
    fun onAvailable(ctx: Context) {
        val service = AapService.instance ?: return
        if (ctx.applicationContext !== service.applicationContext) return
        val now = SystemClock.elapsedRealtime()
        if (lastReturn >= 0L && now - lastReturn < 12_000L) return
        val phone = savedPhone(service) ?: return
        val manager = service.wifiLauncherManager
        val launcher = manager.active as? WifiLauncherNative
        val link = launcher?.handshakeManager
        if (link?.canResumeSelectedPhone() == false || link?.selectedWakeRunning() == true) return
        lastReturn = now
        if (launcher == null || link?.isStarted() != true) {
            manager.setActiveFromSettings(force = true)
            return
        }
        follow(launcher, phone)
        if (!App.provide(service).commManager.isBusy && !isJoining()) launcher.refreshAfterWake()
    }

    /** Never start a second connection on top of a service start. */
    fun observeReturn(launcher: WifiLauncherNative) {
        if (launcher.manager.active !== launcher ||
            launcher.handshakeManager?.canResumeSelectedPhone() == false) return
        val phone = savedPhone(launcher.manager.service) ?: return
        lastReturn = SystemClock.elapsedRealtime()
        follow(launcher, phone)
    }

    fun warmUp(launcher: WifiLauncherNative) {
        val a = running?.takeIf { it.applies(launcher) && !it.sent } ?: return
        val service = launcher.manager.service
        val prefs = a.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = NativeStrategy.entries.firstOrNull { it.id == prefs.getInt(WORKING_ROUTE, -1) }
        val app = App.provide(service)
        val manager = launcher.handshakeManager ?: return
        if (!app.settings.nativeOnlyListedPhones ||
            !app.settings.nativePhonesList.singleOrNull().equals(a.phone.address, true) ||
            service.userExitedAA || service.wirelessCancelledByUser() || launcher.hasLiveNetwork() == true) return
        if (!TabletLinkPolicy.canWarmUp(prefs.getString(WORKING_PHONE, null), a.phone.address,
                previous, launcher.strategy, a.route == a.plan.first(), a.assisted,
                manager.isActive() && manager.canResumeSelectedPhone(),
                app.commManager.isBusy || manager.selectedWakeRunning())) return
        if (a.automatic) manager.triggerEarlyWake(service.userExitedAA)
        else manager.selectDriver(a.phone.address, explicit = true, prepareInParallel = true)
    }

    private fun follow(launcher: WifiLauncherNative, phone: PhoneItem) {
        val ctx = launcher.manager.service.applicationContext
        val plan = WirelessPolicy.routes(ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT),
            launcher.strategy, earlierDirectFailure = false, assisted = false)
        if (plan.firstOrNull() != launcher.strategy) return
        val attempt = Attempt(ctx, phone, plan, assisted = false, automatic = true)
        running = attempt
        attempt.begin(0)
    }

    private class Attempt(
        val ctx: Context, val phone: PhoneItem, val plan: List<NativeStrategy>, val assisted: Boolean,
        val automatic: Boolean = false,
        private val reuse: WifiLauncherNative? = null
    ) {
        val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
        private val startedAt = SystemClock.elapsedRealtime()
        val timings = LinkTimings(startedAt)
        val bond = BondWatch(ctx, phone.address) { listed ->
            if (running === this && !app.commManager.isBusy && !isJoining() && !moving) {
                if (listed) fail("El móvil ya no reconoce esta vinculación. Abre Bluetooth en la tablet, desvincula solo este móvil y vuelve a elegirlo en TabRuta.",
                    checkPairing = true)
                else fail("Se perdió la vinculación. Pulsa «Vincular de nuevo» y confirma el código en las dos pantallas.",
                    lostPairing = true)
            }
        }
        private val app get() = App.provide(ctx)
        private val settings get() = app.settings
        private val radio get() = AapService.instance?.wifiLauncherManager?.active as? WifiLauncherNative
        private var index = 0
        val route get() = plan[index]
        var sent = false
        private var began = 0L
        private var since = 0L
        private var watch: Job? = null
        private var masked = false
        private var recovery = LinkRecovery()
        private var latestIssue: ConnectionIssue? = null
        private var moving = false

        fun applies(launcher: WifiLauncherNative) =
            running === this && !moving && launcher === radio && launcher.strategy == route &&
                current.value.step != LinkStep.FAILED && settings.showsWifi() &&
                settings.wifiConnectionMode == WifiLauncherMode.NATIVE

        fun change(step: LinkStep, detail: String = "") {
            if (running !== this || current.value.step == step && current.value.detail == detail) return
            since = SystemClock.elapsedRealtime()
            timings.step(step, since)
            current.value = LinkState(phone, step, route, detail, startedAt = startedAt)
        }

        fun observeSignals() {
            val launcher = radio?.takeIf { applies(it) } ?: return
            val signals = launcher.handshakeManager?.tabletSignals ?: return
            timings.frequency(launcher.tabletFrequencyMhz())
            timings.step(LinkStep.HANDS_FREE, signals.lastHandsFree)
            timings.step(LinkStep.ANSWERED, signals.lastAnswer)
            timings.step(LinkStep.JOINING, signals.lastSent)
            if (signals.joinedRecently(SystemClock.elapsedRealtime()) || signals.tcpRecently(SystemClock.elapsedRealtime()))
                timings.step(LinkStep.ASSOCIATED, SystemClock.elapsedRealtime())
        }

        fun begin(next: Int) {
            if (running !== this || app.commManager.isBusy || ChargeToConnect.blocked(ctx)) return
            index = next
            sent = false
            moving = false
            recovery = LinkRecovery()
            latestIssue = null
            val start = SystemClock.elapsedRealtime()
            lastTiming = timings
            timings.network(route, start)
            if (next == 0) bond.open()
            val oldIssues = ConnectionIssues.standing(ctx).associate { it.issue to it.raisedAtEpochMs }
            began = start
            if (route == NativeStrategy.WIFI_DIRECT &&
                (settings.wifiDirectGroupIdentity == null ||
                    ((assisted || settings.nativeProvenPhones.isEmpty()) &&
                        !WirelessPolicy.ours(settings.wifiDirectGroupIdentity?.networkName.orEmpty())))) {
                if (!settings.wifiDirectIdentityUserSet) settings.wifiDirectGroupIdentity = WirelessPolicy.identity()
            }
            TabletProfile.select(settings, Link.WIRELESS, route)
            change(if (next == 0) LinkStep.STARTING else LinkStep.SWITCHING)
            // Automatic attempts attach to the launch already in progress. A network
            // change must not lift a user cancellation or the engine's reconnect backoff.
            if (next == 0 && reuse != null && applies(reuse)) {
                if (reuse.hasLiveNetwork() == true) reuse.refreshAfterWake()
                else warmUp(reuse)
            } else if (automatic && next > 0) {
                val service = AapService.instance
                if (service == null || service.userExitedAA || service.wirelessCancelledByUser()) {
                    close()
                    return
                }
                service.wifiLauncherManager.setActiveFromSettings()
            } else if (!automatic && !command(ctx, AapService.ACTION_START_WIRELESS_SCAN)) {
                fail("Abre TabRuta en primer plano y revisa los permisos de conexión.")
                return
            }
            watch?.cancel()
            watch = scope.launch {
                var refreshed = false
                while (isActive && running === this@Attempt && index == next) {
                    delay(450L)
                    if (app.commManager.isConnected) {
                        success()
                        if (running !== this@Attempt) return@launch
                        continue
                    }
                    if (!settings.showsWifi() || settings.wifiConnectionMode != WifiLauncherMode.NATIVE) {
                        close()
                        return@launch
                    }
                    if (automatic && (AapService.instance?.userExitedAA == true ||
                            AapService.instance?.wirelessCancelledByUser() == true)) {
                        close()
                        return@launch
                    }
                    val now = SystemClock.elapsedRealtime()
                    val launcher = radio?.takeIf { applies(it) }
                    observeSignals()
                    val changes = ConnectionIssues.standing(ctx).filter { it.raisedAtEpochMs != oldIssues[it.issue] }
                    changes.firstOrNull { it.issue in LinkRecovery.bluetoothIssues }?.let { latestIssue = it.issue }
                    val relevant = if (route == NativeStrategy.WIFI_DIRECT)
                        WirelessPolicy.directFailures else WirelessPolicy.localFailures
                    val issue = changes.firstOrNull { it.issue in relevant }?.issue
                    if (!sent && issue != null && launcher != null) {
                        problem(issue)
                        if (moving || running !== this@Attempt) return@launch
                    }
                    if (!sent && !refreshed && now - start > 4500 && launcher != null &&
                        launcher.networkComingUp() != true &&
                        current.value.step != LinkStep.ASSISTING) {
                        refreshed = true
                        launcher.triggerWifiDirectRefresh()
                    }
                    val elapsed = now - since
                    if (current.value.step == LinkStep.ASSISTING) {
                        if (elapsed > 120_000L) fail("Se agotó el tiempo de enlace con el móvil. Vuelve a intentarlo.")
                    } else if (sent) {
                        if (launcher != null) {
                            watchExchange(launcher, now)
                        } else if (elapsed > 15_000L && !app.commManager.isBusy) {
                            fail("Se interrumpió el servicio de conexión. Activa Bluetooth y Wi-Fi y vuelve a intentarlo.")
                            return@launch
                        }
                    } else if (now - began > if (route == NativeStrategy.WIFI_DIRECT) 26_000L else 37_000L) {
                        problem(if (route == NativeStrategy.HOTSPOT) ConnectionIssue.LOCAL_HOTSPOT_FAILED
                            else ConnectionIssue.WIFI_DIRECT_GROUP_REFUSED)
                    }
                }
            }
        }

        private fun watchExchange(launcher: WifiLauncherNative, now: Long) {
            val exchange = launcher.handshakeManager
            val allowed = exchange?.canResumeSelectedPhone() != false
            if (!allowed && automatic) { close(); return }
            val action = recovery.sample(LinkRecovery.Sample(
                now = now, active = exchange?.isActive() == true,
                inFlight = exchange?.selectedWakeRunning() == true,
                exchanging = exchange?.isHandshakeInFlight() == true,
                joining = exchange?.isHandoffSettling() == true,
                handsFree = exchange?.tabletSignals?.hasHandsFree == true,
                associated = exchange?.tabletSignals?.let { it.joinedRecently(now) || it.tcpRecently(now) } == true,
                busy = app.commManager.isBusy, awake = allowed,
                stage = ConnectionStageTracker.stage.value, anotherNetwork = index < plan.lastIndex
            ))
            if (!app.commManager.isBusy) change(recovery.step)
            if (action == LinkRecovery.Action.WAIT || !applies(launcher) ||
                app.commManager.isBusy || exchange?.selectedWakeRunning() == true ||
                exchange?.canResumeSelectedPhone() == false) return
            when (action) {
                LinkRecovery.Action.WAIT -> Unit
                LinkRecovery.Action.CHECK_LISTENERS -> {
                    if (exchange?.isStarted() == true) launcher.reopenListeners()
                    else launcher.manager.setActiveFromSettings(force = true)
                }
                LinkRecovery.Action.RETRY_BLUETOOTH -> {
                    // The handoff may have outlived its original endpoint. Revalidate it first.
                    sent = false
                    began = now
                    launcher.refreshAfterWake()
                }
                LinkRecovery.Action.CHANGE_WIFI -> switchTo(index + 1)
                LinkRecovery.Action.END_BLUETOOTH, LinkRecovery.Action.END_WIFI -> {
                    if (automatic && action == LinkRecovery.Action.END_BLUETOOTH && latestIssue == null) close()
                    else fail(LinkRecovery.explain(latestIssue, action == LinkRecovery.Action.END_WIFI))
                }
            }
        }

        private fun switchTo(next: Int) {
            if (moving || next !in plan.indices || isJoining() || app.commManager.isBusy) return
            moving = true
            scope.launch {
                yield()
                if (running !== this@Attempt) return@launch
                if (app.commManager.isBusy || isJoining()) {
                    moving = false
                    return@launch
                }
                if (automatic && (AapService.instance?.userExitedAA == true ||
                    AapService.instance?.wirelessCancelledByUser() == true ||
                    radio?.handshakeManager?.canResumeSelectedPhone() == false)) {
                    close()
                    return@launch
                }
                begin(next)
            }
        }

        fun ready(launcher: WifiLauncherNative) {
            if (sent || app.commManager.isBusy) return
            sent = true
            change(LinkStep.WAITING)
            if (automatic) return
            val manager = launcher.handshakeManager
            if (manager?.selectedWakeRunning() == true) return
            if (manager != null && manager.isActive()) {
                manager.selectDriver(phone.address, explicit = true)
            } else {
                // A restart while a previous session is retiring can leave the listeners closed.
                val intent = Intent(ctx, AapService::class.java).apply {
                    action = AapService.ACTION_NATIVE_AA_POKE
                    putExtra(AapService.EXTRA_MAC, phone.address)
                    putExtra(AapService.EXTRA_EXPLICIT_PICK, true)
                }
                try { ContextCompat.startForegroundService(ctx, intent) }
                catch (_: IllegalStateException) { fail("Abre TabRuta y vuelve a elegir tu móvil.") }
                catch (_: SecurityException) { fail("Revisa los permisos de Bluetooth y ubicación y vuelve a intentarlo.") }
            }
        }

        fun problem(issue: ConnectionIssue) {
            if (running !== this || sent || moving || app.commManager.isBusy) return
            if (issue == ConnectionIssue.BSSID_UNAVAILABLE) {
                masked = true
                if (route == NativeStrategy.WIFI_DIRECT && !assisted) directAddressHidden = true
            }
            val next = WirelessPolicy.next(plan, index, issue,
                radio?.handshakeManager?.isHandoffSettling() == true, app.commManager.isBusy)
            if (next != null) {
                switchTo(next)
            } else if (!isJoining()) {
                fail(when {
                    assisted -> "El móvil no pudo confirmar la red. Abre TabRuta en el móvil y comprueba la ubicación precisa y el Wi-Fi."
                    masked -> "La tablet no ha podido identificar su red. Puedes completarlo desde el móvil sin escribir ninguna dirección."
                    else -> "Android no pudo crear una red local. Comprueba el Wi-Fi y desactiva el punto de acceso de la tablet si está encendido."
                })
            }
        }

        private fun fail(detail: String, lostPairing: Boolean = false, checkPairing: Boolean = false) {
            if (running !== this) return
            observeSignals()
            timings.step(LinkStep.FAILED, SystemClock.elapsedRealtime())
            bond.close()
            running = null
            scope.cancel()
            if (!app.commManager.isBusy && !isJoining()) {
                if (!automatic) TabletProfile.select(settings, Link.USB)
                if (AapService.instance != null) command(ctx, AapService.ACTION_STOP_WIRELESS)
            }
            current.value = LinkState(if (lostPairing) phone.copy(bonded = false) else phone,
                LinkStep.FAILED, route, detail, !lostPairing && !checkPairing && (masked || assisted), checkPairing)
        }
    }
}
