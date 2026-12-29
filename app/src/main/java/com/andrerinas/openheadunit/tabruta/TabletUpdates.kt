package com.andrerinas.openheadunit.tabruta

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.andrerinas.openheadunit.App
import com.inhouse.services.updater.NativeUpdates
import com.inhouse.services.updater.UpdateActivity

/**
 * Host wiring only. Shared code comes from inhouse-services-updater tools/sync.py.
 * Frozen installer and provider, synchronized unchanged. B is the default check channel.
 * Releases go to A with a short note. Only explicit user approval publishes B.
 * A contains A and B. Optional offers defer 14 days. Never downgrade or change signing key.
 */
internal class TabletUpdates(private val activity: Activity) : DefaultLifecycleObserver {
    private val host = NativeUpdates(activity)
    private val handler = Handler(Looper.getMainLooper())
    private var resumed = false
    private var idle = true
    private var attached = false
    private val check = Runnable {
        if (resumed && idle && !App.provide(activity).commManager.isBusy && !activity.isFinishing &&
            !activity.isDestroyed && WirelessSession.state.value.step == LinkStep.IDLE) {
            host.onResumed(activity)
            attached = true
        }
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
        } else if (resumed) handler.postDelayed(check, 2500L)
    }

    override fun onResume(owner: LifecycleOwner) {
        resumed = true
        if (idle) handler.postDelayed(check, 2500L)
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
        fun settings(ctx: Context) {
            ctx.startActivity(Intent(ctx, UpdateActivity::class.java).putExtra("settings", true))
        }
    }
}
