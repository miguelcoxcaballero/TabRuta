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

    enum class Stage { IDLE, QUEUED, STARTING, LIVE, SETUP }
    private val mutable = MutableStateFlow(Stage.IDLE)
    val stage = mutable.asStateFlow()
    val connecting get() = mutable.value == Stage.QUEUED || mutable.value == Stage.STARTING
    @Volatile private var generation = 0L
    var problem: LocalProblem? = null
        private set
    private var answered = false

    fun activeRequest(): Long? = generation.takeIf { mutable.value == Stage.STARTING }
    fun current(token: Long) = generation == token && mutable.value == Stage.STARTING

    /** Check ownership through publication. A new source, parking or cancel retires this token. */
    @Synchronized fun publishIfCurrent(token: Long, publish: () -> Unit): Boolean {
        if (!current(token)) return false
        publish()
        return true
    }

    fun serverAccepted(token: Long) {
        if (current(token)) answered = true
    }

    fun failRequest(token: Long, cause: LocalProblem) {
        if (current(token)) needsSetup(cause)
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
        !answered -> LocalProblem.NO_RESPONSE
        ctx != null && missingRole(ctx) -> LocalProblem.ROLE
        else -> LocalProblem.SESSION
    }

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val expired = Runnable {
        if (connecting) {
            val started = mutable.value == Stage.STARTING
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
        answered = false
        problem = null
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
        if (AapService.instance !== service || service.isStopping || !local(service)) return
        val comm = App.provide(service).commManager
        when {
            state is CommManager.ConnectionState.TransportStarted && comm.isLoopbackSession -> {
                main.removeCallbacks(expired)
                problem = null
                mutable.value = Stage.LIVE
            }
            state is CommManager.ConnectionState.Error && mutable.value in setOf(Stage.STARTING, Stage.LIVE) -> needsSetup(failure(service))
            state is CommManager.ConnectionState.Disconnected && state.wasLoopbackSession ->
                if (mutable.value == Stage.STARTING && !state.isUserExit) needsSetup(failure(service))
                else if (mutable.value == Stage.LIVE) reset()
        }
    }

    fun failed(service: AapService) {
        if (AapService.instance === service && !service.isStopping && local(service) &&
            mutable.value == Stage.STARTING) needsSetup(failure(service))
    }

    @Synchronized fun needsSetup(cause: LocalProblem = LocalProblem.RECEIVER) {
        problem = cause
        main.removeCallbacks(expired)
        mutable.value = Stage.SETUP
        ChargeLaunch.needsHelp()
    }

    @Synchronized fun reset() {
        generation++
        answered = false
        problem = null
        main.removeCallbacks(expired)
        mutable.value = Stage.IDLE
    }

    fun receiverStopped() {
        if (mutable.value != Stage.QUEUED && mutable.value != Stage.SETUP) reset()
    }
}
