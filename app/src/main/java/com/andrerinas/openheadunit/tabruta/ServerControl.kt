package com.andrerinas.openheadunit.tabruta

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ServerAction { START, RESTART, STOP }
internal enum class ServerResult { DONE, LOCKED, MENU, ACCESS, INTERRUPTED }

/** Only the user-enabled Android service can carry out a visible menu action. */
internal interface ServerAssistant {
    fun operate(action: ServerAction, running: () -> Unit, done: (ServerResult) -> Unit)
    fun cancel()
    fun disable()
}

/**
 * Main thread only. Consent is independent of the system permission. Keep just the
 * switches, never any screen text. A pending stop survives a killed receiver.
 */
internal object ServerControl {
    private const val ENABLED = "manage-aa-server"
    private const val OWNED = "aa-stop-pending"
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val mutable = MutableStateFlow(0L)
    val changes = mutable.asStateFlow()
    private var assistant: ServerAssistant? = null
    private var session: Context? = null
    private var serial = 0L
    private var pendingEnd: Runnable? = null
    private val waiters = mutableListOf<() -> Unit>()
    private var resumedForCleanup = false
    var stopping = false
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tabruta", Context.MODE_PRIVATE)
    val bound get() = assistant != null
    fun enabled(ctx: Context) = prefs(ctx).getBoolean(ENABLED, false)
    fun ready(ctx: Context) = enabled(ctx) && assistant != null
    fun owned(ctx: Context) = enabled(ctx) && prefs(ctx).getBoolean(OWNED, false)

    fun bind(driver: ServerAssistant) {
        assistant = driver
        mutable.value++
    }

    fun unbind(driver: ServerAssistant) {
        if (driver !== assistant) return
        assistant = null
        mutable.value++
    }

    fun enable(ctx: Context) {
        prefs(ctx).edit().putBoolean(ENABLED, true).apply()
        mutable.value++
        if (!ready(ctx)) openPermission(ctx)
    }

    fun openPermission(ctx: Context) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            .onFailure { Toast.makeText(ctx, "En Ajustes → Accesibilidad, elige TabRuta.", Toast.LENGTH_LONG).show() }
    }

    fun disable(ctx: Context) {
        val warn = owned(ctx)
        prefs(ctx).edit().remove(ENABLED).remove(OWNED).apply()
        retire()
        session = null
        assistant?.disable()
        assistant = null
        mutable.value++
        if (warn) Toast.makeText(ctx, "Detén el servidor en Android Auto cuando termines.", Toast.LENGTH_LONG).show()
    }

    private fun retire() {
        serial++
        pendingEnd?.let(main::removeCallbacks)
        pendingEnd = null
        assistant?.cancel()
        if (stopping) finishStop()
    }

    fun start(ctx: Context, restart: Boolean, done: (ServerResult) -> Unit) {
        retire()
        val app = ctx.applicationContext
        val driver = assistant
        if (driver == null || !enabled(app)) return done(ServerResult.ACCESS)
        session = app
        val owner = serial
        resumedForCleanup = true
        driver.operate(if (restart) ServerAction.RESTART else ServerAction.START, running = {
            // Includes an already running server, as agreed in the consent dialog.
            if (owner == serial && enabled(app)) {
                prefs(app).edit().putBoolean(OWNED, true).apply()
                mutable.value++
            }
        }, done = {
            if (owner == serial) done(it)
        })
    }

    /** No stop for a manual run or a server that this session never saw running. */
    fun release() {
        if (stopping) return
        val app = session ?: return
        session = null
        retire()
        if (!owned(app)) return
        stop(app)
    }

    fun retryStop(ctx: Context) {
        if (stopping || session != null || !owned(ctx) || TabletExecution.connecting ||
            TabletExecution.stage.value == TabletExecution.Stage.LIVE) return
        stop(ctx.applicationContext)
    }

    /** One foreground cleanup after process recreation. A failed operation never loops. */
    fun resumed(ctx: Context) {
        if (!resumedForCleanup && ready(ctx) && owned(ctx)) {
            resumedForCleanup = true
            retryStop(ctx)
        }
    }

    private fun stop(app: Context) {
        val owner = serial
        stopping = true
        mutable.value++
        // Let the receiver initiate its orderly ByeBye first, including on a power cut.
        val work = Runnable {
            if (owner != serial) return@Runnable
            pendingEnd = null
            val driver = assistant
            if (driver == null || !enabled(app)) {
                finishStop()
                return@Runnable
            }
            driver.operate(ServerAction.STOP, running = {}, done = { result ->
                if (owner == serial) {
                    if (result == ServerResult.DONE) prefs(app).edit().remove(OWNED).apply()
                    else if (result == ServerResult.LOCKED) resumedForCleanup = false
                    finishStop()
                }
            })
        }
        pendingEnd = work
        main.postDelayed(work, 300L)
    }

    private fun finishStop() {
        stopping = false
        mutable.value++
        val callbacks = waiters.toList()
        waiters.clear()
        callbacks.forEach { it() }
    }

    fun afterStop(action: () -> Unit) {
        if (stopping) waiters += action else action()
    }
}
