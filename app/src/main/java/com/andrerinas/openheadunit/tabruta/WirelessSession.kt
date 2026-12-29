package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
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

    fun preferred(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LAST_PHONE, null)
            ?: App.provide(ctx).settings.lastConnectedNativeMac.takeIf { it.isNotBlank() }

    fun start(context: Context, phone: PhoneItem, assisted: Boolean = false) {
        val ctx = context.applicationContext
        val app = App.provide(ctx)
        if (!phone.bonded || app.commManager.isBusy) return
        close()
        val s = app.settings
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val working = if (prefs.getString(WORKING_PHONE, null) == phone.address)
            NativeStrategy.entries.firstOrNull { it.id == prefs.getInt(WORKING_ROUTE, -1) } else null
        val plan = WirelessPolicy.routes(ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT),
            working, s.connectionIssueBssidAtEpochMs > 0L, assisted)
        if (plan.isEmpty()) {
            current.value = LinkState(phone, LinkStep.FAILED, detail = "Esta tablet no ofrece Wi-Fi Direct.")
            return
        }
        // Never auto-wake a speaker or a different household member during the handoff.
        s.nativePhonesList = listOf(phone.address)
        s.nativeOnlyListedPhones = true
        prefs.edit().putString(LAST_PHONE, phone.address).apply()
        val a = Attempt(ctx, phone, plan, assisted)
        running = a
        a.begin(0)
    }

    /** Stops just the observer. The caller decides if an established receiver must stay up. */
    fun close() {
        running?.scope?.cancel()
        running = null
        current.value = LinkState()
    }

    fun stop(ctx: Context) {
        close()
        val app = App.provide(ctx)
        if (app.commManager.isConnected) return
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
        if (a.applies(launcher)) a.ready(launcher)
        return true
    }

    fun success() {
        val a = running ?: return
        val app = App.provide(a.ctx)
        if (app.commManager.isWirelessSession && a.sent) {
            a.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(WORKING_PHONE, a.phone.address).putInt(WORKING_ROUTE, a.route.id).apply()
            WirelessPolicy.handled.forEach { ConnectionIssues.clear(a.ctx, it) }
        }
        close()
    }

    private class Attempt(
        val ctx: Context, val phone: PhoneItem, val plan: List<NativeStrategy>, val assisted: Boolean
    ) {
        val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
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
        private var retried = false
        private var moving = false

        fun applies(launcher: WifiLauncherNative) =
            running === this && !moving && launcher === radio && launcher.strategy == route &&
                current.value.step != LinkStep.FAILED && settings.showsWifi() &&
                settings.wifiConnectionMode == WifiLauncherMode.NATIVE

        fun change(step: LinkStep, detail: String = "") {
            if (running !== this || current.value.step == step && current.value.detail == detail) return
            since = SystemClock.elapsedRealtime()
            current.value = LinkState(phone, step, route, detail)
        }

        fun begin(next: Int) {
            if (running !== this || app.commManager.isBusy) return
            index = next
            sent = false
            moving = false
            retried = false
            val start = SystemClock.elapsedRealtime()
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
            // This explicit action also lifts the engine's backoff and cancel flags.
            if (!command(ctx, AapService.ACTION_START_WIRELESS_SCAN)) {
                fail("Abre TabRuta en primer plano y revisa el permiso de Dispositivos cercanos.")
                return
            }
            watch?.cancel()
            watch = scope.launch {
                var refreshed = false
                while (isActive && running === this@Attempt && index == next) {
                    delay(450L)
                    if (app.commManager.isConnected) { success(); return@launch }
                    if (!settings.showsWifi() || settings.wifiConnectionMode != WifiLauncherMode.NATIVE) {
                        close()
                        return@launch
                    }
                    val now = SystemClock.elapsedRealtime()
                    val launcher = radio?.takeIf { applies(it) }
                    val issue = ConnectionIssues.standing(ctx).firstOrNull {
                        it.raisedAtEpochMs != oldIssues[it.issue] &&
                            it.issue in if (route == NativeStrategy.WIFI_DIRECT)
                                WirelessPolicy.directFailures else WirelessPolicy.localFailures
                    }?.issue
                    if (!sent && issue != null && launcher != null) {
                        problem(issue)
                        if (moving || running !== this@Attempt) return@launch
                    }
                    if (!sent && !refreshed && now - start > 4500 && launcher != null &&
                        current.value.step != LinkStep.ASSISTING) {
                        refreshed = true
                        launcher.triggerWifiDirectRefresh()
                    }
                    val elapsed = now - since
                    if (current.value.step == LinkStep.ASSISTING) {
                        if (elapsed > 120_000L) fail("Se agotó el tiempo de enlace con el móvil. Vuelve a intentarlo.")
                    } else if (sent) {
                        val exchange = launcher?.handshakeManager
                        if (elapsed > 20_000L && !retried && !app.commManager.isBusy &&
                            exchange != null && !exchange.isHandshakeInFlight() && !exchange.isHandoffSettling() &&
                            !exchange.hasPhoneOpenedAaChannelThisArming()) {
                            retried = true
                            exchange.selectDriver(phone.address, true)
                        }
                        if (elapsed > 56_000L && !app.commManager.isBusy && exchange?.isHandoffSettling() != true &&
                            exchange?.isHandshakeInFlight() != true) {
                            fail("El móvil aún no se ha conectado. Desbloquéalo, revisa los avisos de Android Auto y desconecta los auriculares si ocupan el manos libres.")
                        }
                    } else if (now - began > if (route == NativeStrategy.WIFI_DIRECT) 26_000L else 37_000L) {
                        problem(if (route == NativeStrategy.HOTSPOT) ConnectionIssue.LOCAL_HOTSPOT_FAILED
                            else ConnectionIssue.WIFI_DIRECT_GROUP_REFUSED)
                    }
                }
            }
        }

        fun ready(launcher: WifiLauncherNative) {
            if (sent || app.commManager.isBusy) return
            sent = true
            change(LinkStep.WAITING)
            val manager = launcher.handshakeManager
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
                catch (_: SecurityException) { fail("Permite Dispositivos cercanos y vuelve a intentarlo.") }
            }
        }

        fun problem(issue: ConnectionIssue) {
            if (running !== this || sent || moving || app.commManager.isBusy) return
            if (issue == ConnectionIssue.BSSID_UNAVAILABLE) masked = true
            val next = WirelessPolicy.next(plan, index, issue,
                radio?.handshakeManager?.isHandoffSettling() == true, app.commManager.isBusy)
            if (next != null) {
                moving = true
                // Leave the callback that raised the failure before swapping the launcher.
                scope.launch {
                    yield()
                    if (running !== this@Attempt) return@launch
                    if (!app.commManager.isBusy) begin(next) else close()
                }
            } else if (radio?.handshakeManager?.isHandoffSettling() != true) {
                fail(when {
                    assisted -> "El móvil no pudo confirmar la red. Abre TabRuta en el móvil y comprueba la ubicación precisa y el Wi-Fi."
                    masked -> "La tablet no ha podido identificar su red. Puedes completarlo desde el móvil sin escribir ninguna dirección."
                    else -> "Android no pudo crear una red local. Comprueba el Wi-Fi y desactiva el punto de acceso de la tablet si está encendido."
                })
            }
        }

        private fun fail(detail: String) {
            if (running !== this) return
            running = null
            scope.cancel()
            if (!app.commManager.isBusy) {
                TabletProfile.select(settings, Link.USB)
                if (AapService.instance != null) command(ctx, AapService.ACTION_STOP_WIRELESS)
            }
            current.value = LinkState(phone, LinkStep.FAILED, route, detail, masked || assisted)
        }
    }
}
