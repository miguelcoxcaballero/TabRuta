package com.andrerinas.openheadunit.tabruta

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.aap.AapProjectionActivity
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.main.MainActivity
import com.andrerinas.openheadunit.utils.ScreenPower

/**
 * Armed by the visible tablet, never by boot. Android 8+ does not reliably
 * deliver implicit charger broadcasts to manifest receivers. In standby only
 * this listener stays registered. No alarms, network requests or polling.
 */
internal class ChargeService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var hold: PowerManager.WakeLock? = null
    private var armed = false
    private var tapRequired = false
    private var lockTicket = 0L
    private val phase get() = ChargeToConnect.phase.value
    private val manager get() = getSystemService(NotificationManager::class.java)
    private val confirmLoss = Runnable {
        if (armed && phase == ChargePhase.GRACE && ChargeToConnect.enabled(this)) {
            move(phase.confirmLoss(ChargeToConnect.plugged(this)))
        }
    }

    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!armed || !ChargeToConnect.enabled(context)) return
            val plugged = when (intent.action) {
                Intent.ACTION_POWER_CONNECTED -> true
                Intent.ACTION_POWER_DISCONNECTED -> false
                Intent.ACTION_BATTERY_CHANGED -> ChargeToConnect.plugged(intent)
                Intent.ACTION_USER_PRESENT -> if (phase == ChargePhase.UNLOCK) ChargeToConnect.plugged(context) else return
                else -> return
            }
            sample(plugged)
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!ChargeToConnect.enabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (armed) return START_STICKY
        try {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Conectar al cargar", NotificationManager.IMPORTANCE_LOW).apply {
                    setSound(null, null)
                    setShowBadge(false)
                    enableVibration(false)
                }
            )
            startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            val battery = ContextCompat.registerReceiver(this, changes, IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(Intent.ACTION_USER_PRESENT)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
            active = this
            armed = true
            sample(ChargeToConnect.plugged(battery) ?: ChargeToConnect.plugged(this))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Power monitor unavailable", e)
            ChargeToConnect.monitorFailed(this)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    fun foreground() {
        if (!armed) return
        val before = phase
        sample(ChargeToConnect.plugged(this))
        if (phase == ChargePhase.POWERED && before == phase && AapService.instance == null) {
            tapRequired = false
            ChargeToConnect.startReceiver(this)
            showState()
        }
    }

    private fun sample(plugged: Boolean?) {
        // Ignore charge level, charging speed and battery protection changes.
        if (plugged == true && phase == ChargePhase.POWERED ||
            plugged == false && (phase == ChargePhase.GRACE || phase == ChargePhase.PARKED)) return
        move(phase.sample(plugged, plugged == true && ChargeToConnect.secured(this),
            phase == ChargePhase.OFF && ChargeToConnect.parkedBefore(this)))
    }

    private fun move(next: ChargePhase) {
        val old = phase
        if (old == next) return
        lockTicket++
        Log.i(TAG, "External power · $old → $next")
        val returning = old == ChargePhase.PARKED ||
            old == ChargePhase.OFF && ChargeToConnect.parkedBefore(this)
        main.removeCallbacks(confirmLoss)
        tapRequired = false
        ChargeToConnect.transition(this, next)
        when (next) {
            ChargePhase.GRACE -> {
                // A short CPU allowance completes cleanup even if the display
                // sleeps first. Never acquire a screen lock while waiting.
                hold = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TabRuta:power-loss").apply {
                        acquire(ChargePhase.GRACE_MS + 8_000L)
                    }
                main.postDelayed(confirmLoss, ChargePhase.GRACE_MS)
            }
            ChargePhase.PARKED, ChargePhase.UNLOCK -> {
                WirelessSession.park()
                val engine = AapService.instance
                engine?.parkForCharge()
                AapProjectionActivity.finishForCharge()
                if (engine == null) releaseHold()
                if (next == ChargePhase.PARKED && old == ChargePhase.GRACE &&
                    ChargeToConnect.plugged(this) == false && ScreenPower.isInteractive(this) == true) {
                    // A manual wake while parked must always let the user reach settings.
                    if (ScreenPower.hasLockGrant(this)) {
                        val trip = ++lockTicket
                        ServerControl.afterStop {
                            if (armed && trip == lockTicket && phase == ChargePhase.PARKED &&
                                ChargeToConnect.plugged(this) == false && ScreenPower.isInteractive(this) == true) {
                                ChargeLaunch.reset(asleep = true)
                                if (runCatching { ScreenPower.turnOff(this) }.getOrDefault(false) != true) {
                                    ChargeLaunch.manualWake()
                                }
                            }
                        }
                    }
                }
                if (next == ChargePhase.UNLOCK && returning) ChargeToConnect.wake(this)
            }
            ChargePhase.POWERED -> {
                releaseHold()
                if (returning) ChargeToConnect.wake(this)
                if ((returning || old == ChargePhase.UNLOCK) && TabletExecution.local(this))
                    TabletExecution.request(this)
                else ChargeToConnect.startReceiver(this)
                if (old == ChargePhase.OFF) WirelessSession.onAvailable(this)
            }
            ChargePhase.OFF -> Unit
        }
        showState()
    }

    fun releaseHold() {
        hold?.let { if (it.isHeld) it.release() }
        hold = null
    }

    fun needsForeground() {
        ChargeLaunch.needsHelp()
        tapRequired = true
        showState()
    }

    private fun showState() {
        if (armed) runCatching { manager.notify(ID, notification()) }
    }

    private fun notification(): Notification {
        val copy = when {
            tapRequired -> "Toca para abrir TabRuta y reanudar la conexión."
            phase == ChargePhase.GRACE -> "Sin corriente. Se cerrará Android Auto en ${ChargePhase.GRACE_SECONDS} segundos."
            phase == ChargePhase.PARKED -> "En reposo · Esperando corriente."
            phase == ChargePhase.UNLOCK -> "Desbloquea la tablet para iniciar Android Auto."
            else -> "Se cerrará Android Auto al quitar la corriente."
        }
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ruta_charge)
            .setContentTitle("Conectar al cargar").setContentText(copy).setOngoing(true)
            .setContentIntent(open).setOnlyAlertOnce(true).setSilent(true).build()
    }

    fun disarm() {
        if (armed) {
            armed = false
            unregisterReceiver(changes)
        }
        main.removeCallbacks(confirmLoss)
        releaseHold()
        if (active === this) active = null
    }

    override fun onDestroy() {
        disarm()
        ChargeToConnect.monitorStopped()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TabRutaPower"
        private const val ID = 684
        private const val CHANNEL = "tabruta_charge"
        var active: ChargeService? = null
            private set
    }
}
