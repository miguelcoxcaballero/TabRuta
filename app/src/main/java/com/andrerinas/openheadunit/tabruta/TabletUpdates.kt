package com.andrerinas.openheadunit.tabruta

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.inhouse.services.updater.NativeUpdates
import com.inhouse.services.updater.UpdateActivity

/**
 * Host wiring only. Shared code comes from inhouse-services-updater tools/sync.py.
 * Frozen installer and provider, synchronized unchanged. B is the default check channel.
 * Releases go to A with a short note. Only explicit user approval publishes B.
 * A contains A and B. Optional offers defer 14 days. Never downgrade or change signing key.
 */
internal class TabletUpdates(
    private val activity: Activity,
    private val host: NativeUpdates = NativeUpdates(activity),
    private val serviceReady: () -> Boolean = { AapService.instance != null }
) : DefaultLifecycleObserver {
    private val handler = Handler(Looper.getMainLooper())
    private var resumed = false
    private var idle = true
    private var attached = false
    private var retries = 0
    private val check = object : Runnable {
        override fun run() {
            if (!resumed || !idle || activity.isFinishing || activity.isDestroyed || ChargeToConnect.blocked(activity) ||
                ChargeLaunch.covering ||
                App.provide(activity).commManager.isBusy || WirelessSession.state.value.step != LinkStep.IDLE) return

            // Both the service and a cold WebView initialize on the main thread. Let
            // Android deliver the service's time-sensitive foreground start first.
            // Keep updates available even if the device cannot start the service.
            if (!attached && retries < 6 && !serviceReady()) {
                retries++
                handler.postDelayed(this, CHECK_DELAY_MS)
                return
            }
            host.onResumed(activity)
            attached = true
        }
    }

    private fun schedule() {
        handler.removeCallbacks(check)
        retries = 0
        handler.postDelayed(check, CHECK_DELAY_MS)
    }

    /** Keep offers out of the projection and pairing screens, even when the network returns. */
    fun idle(value: Boolean) {
        if (idle == value) return
        idle = value
        handler.removeCallbacks(check)
        if (!value) {
            host.onPaused(activity)
            host.onDestroyed(activity)
            attached = false
        } else if (resumed) schedule()
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
        if (idle) schedule()
    }

    override fun onPause(owner: LifecycleOwner) {
        resumed = false
        handler.removeCallbacks(check)
        if (attached) host.onPaused(activity)
    }

    override fun onDestroy(owner: LifecycleOwner) {
        handler.removeCallbacksAndMessages(null)
        host.onDestroyed(activity)
    }

    companion object {
        private const val CHECK_DELAY_MS = 2500L

        fun settings(ctx: Context) {
            ctx.startActivity(Intent(ctx, UpdateActivity::class.java).putExtra("settings", true))
        }
    }
}
