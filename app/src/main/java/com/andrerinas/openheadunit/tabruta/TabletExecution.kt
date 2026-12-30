package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.connection.self.SelfLaunchRoutePolicy
import com.andrerinas.openheadunit.connection.self.SelfLauncherManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The selected transport is the source of truth. A local run uses the same projection,
 * audio and input service as a phone, with Android Auto on this device as its peer.
 * All mutations, including service callbacks, run on Main.
 */
internal object TabletExecution {
    private const val WIFI_BEFORE_LOCAL = "execution-previous-wifi"
    private const val REQUEST = "tabruta.local.request"
    private val self = setOf(Settings.ConnectionMode.SELF)
    fun local(settings: Settings) = settings.connectionModes == self
    fun local(ctx: Context) = local(App.provide(ctx).settings)

    enum class Stage { IDLE, PREPARING, QUEUED, STARTING, RECOVERING, RECONFIGURING, LIVE, SETUP }
    private val mutable = MutableStateFlow(Stage.IDLE)
    val stage = mutable.asStateFlow()
    val connecting get() = when (mutable.value) {
        Stage.IDLE, Stage.LIVE, Stage.SETUP -> false
        else -> true
    }
    @Volatile private var generation = 0L
    var problem: LocalProblem? = null
        private set
    private var accepted = false
    private var retried = false
    private var recovery: Job? = null
    private var controlFailure: LocalProblem? = null

    fun activeRequest(): Long? = generation.takeIf { mutable.value == Stage.STARTING }
    fun current(token: Long) = generation == token && mutable.value == Stage.STARTING

    /** Check ownership through publication. A new source, parking or cancel retires this token. */
    @Synchronized fun publishIfCurrent(token: Long, publish: () -> Unit): Boolean {
        if (!current(token)) return false
        publish()
        return true
    }

    fun serverAccepted(token: Long) {
        if (current(token)) {
            accepted = true
            // From TCP acceptance allow the version exchange and user setup, once.
            main.removeCallbacks(expired)
            main.postDelayed(expired, 42_000L)
        }
    }

    fun failRequest(token: Long, cause: LocalProblem) {
        if (!current(token)) return
        val serverUnavailable = cause == LocalProblem.SERVER_OFF || cause == LocalProblem.NO_RESPONSE
        needsSetup(if (serverUnavailable) controlFailure ?: cause else cause)
    }

    fun missingRole(ctx: Context): Boolean {
        val sdk = Build.VERSION.SDK_INT
        if (sdk < 33) return false
        val s = App.provide(ctx).settings
        val reads = SelfLauncherManager.aaRoleReads(ctx)
        return SelfLaunchRoutePolicy.lacksProjectionRole(sdk, reads) &&
            !SelfLaunchRoutePolicy.formedBefore(reads, sdk, s.selfModeFormedAaUpdateTime, s.selfModeFormedSdk)
    }

    private fun failure(ctx: Context?): LocalProblem = when {
        !accepted -> LocalProblem.NO_RESPONSE
        ctx != null && missingRole(ctx) -> LocalProblem.ROLE
        else -> LocalProblem.SESSION
    }

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val expired = Runnable {
        if (connecting) {
            val started = mutable.value == Stage.STARTING || mutable.value == Stage.RECONFIGURING
            needsSetup(if (started) failure(AapService.instance) else LocalProblem.RECEIVER)
            // A stalled TCP peer must not keep the tablet in a permanent connecting state.
            if (started) AapService.instance?.takeIf { !it.isStopping && local(it) }?.let {
                it.parkForCharge()
                AapProjectionActivity.finishForCharge()
                ChargeToConnect.startReceiver(it)
            }
        }
    }

    /** Keep the proven phone, route and pairing. The engine's USB and radio gates read connectionModes. */
    fun select(ctx: Context, native: Boolean, choosePhone: Boolean = false) {
        val s = App.provide(ctx).settings
        val wasNative = local(s)
        if (wasNative == native && !choosePhone) return
        val prefs = ctx.getSharedPreferences("tabruta", Context.MODE_PRIVATE)
        val wifi = if (wasNative) prefs.getBoolean(WIFI_BEFORE_LOCAL, false) else s.showsWifi()
        if (native) prefs.edit().putBoolean(WIFI_BEFORE_LOCAL, wifi).apply()
        reset()
        PhoneServer.cancel()
        WirelessSession.park()
        s.connectionModes = when {
            native -> self
            wifi && !choosePhone -> setOf(Settings.ConnectionMode.USB, Settings.ConnectionMode.WIFI)
            else -> setOf(Settings.ConnectionMode.USB)
        }
        // Retire the entire old receiver before arming the other source. An old Wi-Fi
        // teardown cannot close a new loopback session or take over the picker.
        val service = AapService.instance
        if (service != null && !service.isStopping) service.parkForCharge()
        AapProjectionActivity.finishForCharge()
        if (!ChargeToConnect.blocked(ctx)) ChargeToConnect.startReceiver(ctx)
    }

    fun request(ctx: Context) {
        val app = App.provide(ctx)
        if (!local(app.settings) || connecting || ChargeToConnect.blocked(ctx)) return
        if (!app.settings.hasAcceptedDisclaimer || AndroidAutoPackage.read(ctx).state != AndroidAutoPackage.State.READY) {
            needsSetup(LocalProblem.APP)
            return
        }
        if (app.commManager.isBusy && AapService.instance?.isStopping != true) return
        generation++
        accepted = false
        retried = false
        controlFailure = null
        problem = null
        val owner = generation
        val context = ctx.applicationContext
        mutable.value = Stage.PREPARING
        ServerControl.afterStop {
            if (owner == generation && mutable.value == Stage.PREPARING) prepare(context, owner)
        }
    }

    private fun prepare(ctx: Context, owner: Long) {
        if (owner != generation || mutable.value !in setOf(Stage.PREPARING, Stage.RECOVERING)) return
        if (ChargeToConnect.blocked(ctx) || !local(ctx)) return reset()
        if (!ServerControl.ready(ctx)) {
            if (ServerControl.enabled(ctx)) controlFailure = LocalProblem.ACCESS
            return queue(ctx)
        }
        main.removeCallbacks(expired)
        main.postDelayed(expired, 10_000L)
        ServerControl.start(ctx, restart = retried) { result ->
            if (owner != generation || mutable.value !in setOf(Stage.PREPARING, Stage.RECOVERING)) return@start
            if (ChargeToConnect.blocked(ctx) || !local(ctx)) return@start reset()
            // An already running server can work even if the menu is unavailable.
            controlFailure = when (result) {
                ServerResult.DONE -> null
                ServerResult.ACCESS -> LocalProblem.ACCESS
                ServerResult.LOCKED -> LocalProblem.LOCKED
                ServerResult.MENU -> LocalProblem.MENU
                ServerResult.INTERRUPTED -> return@start needsSetup(LocalProblem.MENU)
            }
            // Give MainActivity a frame to return from Settings before starting the
            // foreground receiver on Android 12+. Keep a cancelled command retired.
            main.postDelayed({
                if (owner == generation && mutable.value in setOf(Stage.PREPARING, Stage.RECOVERING)) {
                    if (!local(ctx) || ChargeToConnect.blocked(ctx)) reset() else queue(ctx)
                }
            }, 250L)
        }
    }

    private fun queue(ctx: Context) {
        mutable.value = Stage.QUEUED
        main.removeCallbacks(expired)
        main.postDelayed(expired, 15_000L)
        ChargeToConnect.startReceiver(ctx)
    }

    fun command(ctx: Context): Intent? {
        if (mutable.value != Stage.QUEUED || !local(ctx)) return null
        return Intent(ctx, AapService::class.java).setAction(AapService.ACTION_START_SELF_MODE)
            .putExtra(REQUEST, generation)
    }

    /** A queued start is single-use, and ceases to count after a power cut or source change. */
    fun admit(ctx: Context, intent: Intent): Boolean {
        val app = App.provide(ctx)
        if (mutable.value != Stage.QUEUED || intent.getLongExtra(REQUEST, -1) != generation ||
            !local(app.settings) || ChargeToConnect.blocked(ctx)) return false
        if (!app.settings.hasAcceptedDisclaimer || AndroidAutoPackage.read(ctx).state != AndroidAutoPackage.State.READY) {
            needsSetup(LocalProblem.APP)
            return false
        }
        mutable.value = Stage.STARTING
        main.removeCallbacks(expired)
        main.postDelayed(expired, 35_000L)
        return true
    }

    fun observed(service: AapService, state: CommManager.ConnectionState) {
        if (AapService.instance !== service || service.isStopping) return
        if (!local(service)) return PhoneServer.observed(service, state)
        val comm = App.provide(service).commManager
        if (state !== comm.connectionState.value) return
        when {
            state is CommManager.ConnectionState.TransportStarted && comm.isLoopbackSession &&
                mutable.value in setOf(Stage.STARTING, Stage.RECONFIGURING, Stage.LIVE) -> {
                main.removeCallbacks(expired)
                problem = null
                mutable.value = Stage.LIVE
            }
            // Error is immediately followed by Disconnected on handshake failure.
            // Only the terminal snapshot owns the endpoint and the retry decision.
            state is CommManager.ConnectionState.Error && !accepted &&
                mutable.value == Stage.STARTING -> needsSetup(failure(service))
            state is CommManager.ConnectionState.Disconnected && state.wasLoopbackSession -> {
                when {
                    state.isSettingsRestart && mutable.value == Stage.LIVE -> {
                        mutable.value = Stage.RECONFIGURING
                        main.removeCallbacks(expired)
                        main.postDelayed(expired, 45_000L)
                    }
                    state.isUserExit -> if (mutable.value in setOf(Stage.STARTING, Stage.LIVE, Stage.RECONFIGURING)) reset()
                    mutable.value == Stage.STARTING || mutable.value == Stage.RECONFIGURING -> {
                        if (state.silentServer != null) recover(service, state)
                        else needsSetup(failure(service))
                    }
                    mutable.value == Stage.LIVE -> reset()
                }
            }
        }
    }

    /** Never use a second probe or redial before the previous connection is physically closed. */
    private fun recover(service: AapService, ended: CommManager.ConnectionState.Disconnected) {
        if (missingRole(service)) return needsSetup(LocalProblem.ROLE)
        if (retried) return needsSetup(controlFailure ?: LocalProblem.SILENT)
        retried = true
        val owner = ++generation
        accepted = false
        mutable.value = Stage.RECOVERING
        main.removeCallbacks(expired)
        main.postDelayed(expired, 15_000L)
        val comm = App.provide(service).commManager
        recovery = service.serviceScope.launch {
            comm.awaitDisconnectComplete()
            delay(3_000L)
            if (owner != generation || mutable.value != Stage.RECOVERING) return@launch
            if (AapService.instance !== service || service.isStopping || !local(service) ||
                ChargeToConnect.blocked(service) || comm.connectionState.value !== ended || comm.isBusy) {
                reset()
                return@launch
            }
            prepare(service.applicationContext, owner)
        }
    }

    fun failed(service: AapService) {
        if (AapService.instance === service && !service.isStopping && local(service) &&
            mutable.value == Stage.STARTING) needsSetup(failure(service))
    }

    @Synchronized fun needsSetup(cause: LocalProblem = LocalProblem.RECEIVER) {
        generation++
        recovery?.cancel()
        recovery = null
        problem = cause
        main.removeCallbacks(expired)
        mutable.value = Stage.SETUP
        ServerControl.release()
        ChargeLaunch.needsHelp()
    }

    @Synchronized fun reset() {
        generation++
        recovery?.cancel()
        recovery = null
        accepted = false
        retried = false
        controlFailure = null
        problem = null
        main.removeCallbacks(expired)
        mutable.value = Stage.IDLE
        ServerControl.release()
    }

    fun receiverStopped() {
        PhoneServer.cancel()
        if (mutable.value !in setOf(Stage.PREPARING, Stage.QUEUED, Stage.SETUP)) reset()
    }
}
