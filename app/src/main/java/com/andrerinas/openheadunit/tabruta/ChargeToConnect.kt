package com.andrerinas.openheadunit.tabruta

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.main.MainActivity
import com.andrerinas.openheadunit.utils.ScreenPower
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Host boundary shared by the tablet UI, power listener and projection service. */
internal object ChargeToConnect {
    private const val ENABLED = "charge-to-connect"
    private const val PARKED = "charge-parked"
    private val current = MutableStateFlow(ChargePhase.OFF)
    val phase = current.asStateFlow()
    private var home: WeakReference<MainActivity>? = null
    private var pendingRestart = false
    // A vendor can drop a background start without ever creating the service.
    // Coalesce duplicate lifecycle callbacks, but never block the next drive.
    private const val START_WINDOW_MS = 5_000L
    private var receiverRequest = -1L
    private var monitorRequest = -1L
    private fun pending(since: Long) =
        since >= 0L && SystemClock.elapsedRealtime() - since in 0L until START_WINDOW_MS
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tabruta", Context.MODE_PRIVATE)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean(ENABLED, false)
    fun parkedBefore(ctx: Context) = prefs(ctx).getBoolean(PARKED, false)

    fun plugged(battery: Intent?): Boolean? =
        battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1)?.takeIf { it >= 0 }?.let { it != 0 }

    fun plugged(ctx: Context): Boolean? = plugged(
        ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    )

    fun secured(ctx: Context): Boolean =
        ctx.getSystemService(KeyguardManager::class.java)?.let { it.isDeviceSecure && it.isDeviceLocked } == true

    /** Also gates USB/media-button and deferred launches before a sticky service has restarted. */
    fun blocked(ctx: Context): Boolean {
        if (!enabled(ctx)) return false
        val p = current.value
        return when (p) {
            ChargePhase.OFF -> plugged(ctx) != true || secured(ctx)
            ChargePhase.GRACE -> AapService.instance == null
            else -> p.waiting
        }
    }

    fun configureScreen(window: Window) {
        if (blocked(window.context)) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    fun foreground(activity: MainActivity) {
        home = WeakReference(activity)
        if (!enabled(activity)) return
        val service = ChargeService.active
        if (service != null) service.foreground() else startMonitor(activity)
        if (current.value == ChargePhase.PARKED && plugged(activity) == false) ChargeLaunch.manualWake()
    }

    fun detach(activity: MainActivity) {
        if (home?.get() === activity) home = null
    }

    fun setEnabled(ctx: Context, value: Boolean) {
        if (enabled(ctx) == value) return
        val wasWaiting = blocked(ctx) || AapService.instance?.isStopping == true
        prefs(ctx).edit().putBoolean(ENABLED, value).remove(PARKED).apply()
        if (value) {
            startMonitor(ctx)
        } else {
            leave(ctx)
            if (wasWaiting) startReceiver(ctx)
        }
    }

    fun leave(ctx: Context) {
        pendingRestart = false
        monitorRequest = -1L
        ChargeService.active?.disarm()
        ctx.stopService(Intent(ctx, ChargeService::class.java))
        ChargeLaunch.reset()
        current.value = ChargePhase.OFF
        home?.get()?.let { configureScreen(it.window) }
    }

    private fun startMonitor(ctx: Context) {
        if (pending(monitorRequest)) return
        monitorRequest = SystemClock.elapsedRealtime()
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, ChargeService::class.java))
        } catch (_: RuntimeException) {
            monitorFailed(ctx)
        }
    }

    fun monitorFailed(ctx: Context) {
        prefs(ctx).edit().remove(ENABLED).remove(PARKED).apply()
        leave(ctx)
        Toast.makeText(ctx, "Android no pudo activar la conexión al cargar. Vuelve a intentarlo con TabRuta abierta.",
            Toast.LENGTH_LONG).show()
    }

    fun monitorStopped() {
        monitorRequest = -1L
        receiverRequest = -1L
        ChargeLaunch.reset()
        current.value = ChargePhase.OFF
    }

    fun transition(ctx: Context, next: ChargePhase) {
        val previous = current.value
        // Prepare the screen before clearing the parked flag, waking the panel or starting
        // Bluetooth. A momentary dip at the starter is still the same trip.
        when (next) {
            ChargePhase.PARKED -> ChargeLaunch.reset(asleep = ScreenPower.isInteractive(ctx) == false)
            ChargePhase.POWERED, ChargePhase.UNLOCK -> if (
                previous == ChargePhase.PARKED || previous == ChargePhase.OFF && parkedBefore(ctx)
            ) ChargeLaunch.start()
            ChargePhase.OFF -> ChargeLaunch.reset()
            ChargePhase.GRACE -> Unit
        }
        current.value = next
        if (next != ChargePhase.GRACE) prefs(ctx).edit().putBoolean(PARKED, next.waiting).apply()
        home?.get()?.let { configureScreen(it.window) }
        if (next.waiting) {
            PhoneServer.cancel()
            TabletExecution.reset()
            pendingRestart = false
            receiverRequest = -1L
        }
    }

    fun wake(ctx: Context) {
        ScreenPower.wakeBriefly(ctx)
        val activity = home?.get() ?: return
        if (!activity.isFinishing && !activity.isDestroyed && !secured(ctx)) {
            ScreenPower.requestDismissKeyguard(activity, "Conectar al cargar")
        }
    }

    /** Respect a user pause and a still-running Wi-Fi teardown. No discovery loop. */
    fun startReceiver(ctx: Context) {
        if (blocked(ctx)) return
        val service = AapService.instance
        if (service?.isStopping == true) {
            pendingRestart = true
            return
        }
        val localCommand = TabletExecution.command(ctx)
        if (localCommand == null && (service != null || pending(receiverRequest))) return
        if (enabled(ctx) && localCommand == null) WirelessSession.restoreForPower(ctx)
        if (service == null) receiverRequest = SystemClock.elapsedRealtime()
        try {
            ContextCompat.startForegroundService(ctx, localCommand ?: Intent(ctx, AapService::class.java))
        } catch (_: RuntimeException) {
            // Some firmwares require tapping the monitor notification to foreground the task.
            receiverRequest = -1L
            if (localCommand != null) TabletExecution.needsSetup()
            ChargeService.active?.needsForeground()
        }
    }

    fun receiverCreated() { receiverRequest = -1L }

    fun receiverStopped(ctx: Context) {
        TabletExecution.receiverStopped()
        if (current.value.waiting) ChargeService.active?.releaseHold()
        receiverRequest = -1L
        if (!pendingRestart) return
        val app = ctx.applicationContext
        Handler(Looper.getMainLooper()).post {
            if (pendingRestart) {
                pendingRestart = false
                startReceiver(app)
            }
        }
    }
}
