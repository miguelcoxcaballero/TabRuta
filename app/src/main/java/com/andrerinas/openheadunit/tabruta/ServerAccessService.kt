package com.andrerinas.openheadunit.tabruta

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.andrerinas.openheadunit.main.MainActivity
import com.andrerinas.openheadunit.utils.ScreenPower

/**
 * User-authorized, visible Android Auto settings commands. No global gestures, keys,
 * notification access, coordinate guesses or background screen polling. The service
 * subscribes to events only while a short, explicit command is outstanding.
 */
internal class ServerAccessService : AccessibilityService(), ServerAssistant {
    private val handler = Handler(Looper.getMainLooper())
    private class Command(
        val action: ServerAction, val settings: String, val labels: ServerLabels,
        private val onRunning: () -> Unit, val done: (ServerResult) -> Unit
    ) {
        val menu = ServerMenu(action)
        val created = SystemClock.uptimeMillis()
        var time = Long.MAX_VALUE
        var seen = false
        private var claimed = false
        fun running() {
            if (claimed) return
            claimed = true
            onRunning()
        }
    }
    private var command: Command? = null
    private val check = Runnable {
        command?.let { task -> runCatching { inspect(task) }.onFailure { finish(ServerResult.MENU) } }
    }
    private val deadline = Runnable { finish(ServerResult.MENU, returnIfSafe = true) }
    private val opening = Runnable { command?.let(::openSettings) }

    private fun listen(on: Boolean) {
        serviceInfo?.let { info ->
            info.eventTypes = if (on) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED else 0
            info.packageNames = arrayOf(AndroidAutoPackage.NAME)
            serviceInfo = info
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        listen(false)
        ServerControl.bind(this)
    }

    override fun onInterrupt() = finish(ServerResult.INTERRUPTED)

    override fun onUnbind(intent: Intent?): Boolean {
        ServerControl.unbind(this)
        finish(ServerResult.ACCESS)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        ServerControl.unbind(this)
        finish(ServerResult.ACCESS)
        super.onDestroy()
    }

    override fun disable() {
        cancel()
        disableSelf()
    }

    override fun cancel() {
        clear()
    }

    private fun unlocked() = ScreenPower.isInteractive(this) == true &&
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false

    override fun operate(action: ServerAction, running: () -> Unit, done: (ServerResult) -> Unit) {
        cancel()
        if (!ServerControl.enabled(this) || AndroidAutoPackage.read(this).state != AndroidAutoPackage.State.READY)
            return done(ServerResult.ACCESS)
        val open = Intent(AndroidAutoPackage.NAME + ".SETTINGS").setPackage(AndroidAutoPackage.NAME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)
        val target = open.resolveActivity(packageManager)
        if (target == null || target.packageName != AndroidAutoPackage.NAME) return done(ServerResult.MENU)
        val task = Command(action, target.className, ServerLabels.installed(this), running, done)
        command = task
        handler.postDelayed(deadline, if (action == ServerAction.STOP) 4_000L else 7_000L)
        openSettings(task)
    }

    private fun openSettings(task: Command) {
        if (!ServerControl.enabled(this)) return finish(ServerResult.ACCESS)
        if (!unlocked()) {
            // On power return the panel and the swipe keyguard may still be waking.
            // Never try to dismiss a PIN or interact behind a lock screen.
            if (task.action != ServerAction.STOP && SystemClock.uptimeMillis() - task.created < 2_000L) {
                handler.postDelayed(opening, 150L)
                return
            }
            return finish(ServerResult.LOCKED)
        }
        if (task.action != ServerAction.STOP && (!TabletExecution.local(this) || ChargeToConnect.blocked(this)))
            return finish(ServerResult.INTERRUPTED)
        runCatching {
            listen(true)
            task.time = SystemClock.uptimeMillis()
            startActivity(Intent(AndroidAutoPackage.NAME + ".SETTINGS").setClassName(AndroidAutoPackage.NAME, task.settings)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY))
        }.onFailure { finish(ServerResult.ACCESS) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val task = command ?: return
        if (event == null || event.eventTime < task.time || event.packageName?.toString() != AndroidAutoPackage.NAME) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString().orEmpty()
            if (cls == task.settings) task.seen = true
            else if (task.seen && (cls.endsWith("Activity") || cls.endsWith("Dialog"))) {
                // Never accept developer consent, warnings, permission or first-run dialogs.
                finish(ServerResult.INTERRUPTED)
                return
            }
        }
        if (task.seen && !handler.hasCallbacks(check)) handler.post(check)
    }

    private fun clear() {
        command = null
        handler.removeCallbacks(deadline)
        handler.removeCallbacks(opening)
        handler.removeCallbacks(check)
        runCatching { listen(false) }
    }

    private fun finish(result: ServerResult, returnIfSafe: Boolean = false) {
        val task = command ?: return
        val canReturn = returnIfSafe && task.seen && unlocked() && runCatching {
                val tree = rootInActiveWindow ?: return@runCatching false
                try { tree.packageName?.toString() == AndroidAutoPackage.NAME } finally { recycle(tree) }
            }.getOrDefault(false)
        clear()
        if (canReturn) {
            runCatching { startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        }
        task.done(result)
    }

    private fun inspect(task: Command) {
        if (task !== command || !task.seen) return
        if (!ServerControl.enabled(this)) return finish(ServerResult.ACCESS)
        if (!unlocked()) return finish(ServerResult.LOCKED)
        if (task.action != ServerAction.STOP && (!TabletExecution.local(this) || ChargeToConnect.blocked(this)))
            return finish(ServerResult.INTERRUPTED)
        val root = rootInActiveWindow
        if (root != null) {
            try {
                if (root.packageName?.toString() != AndroidAutoPackage.NAME) return finish(ServerResult.INTERRUPTED)
                val controls = visibleControls(root, task.labels) ?: return finish(ServerResult.MENU, true)
                when (val step = task.menu.step(SystemClock.uptimeMillis(), controls.keys)) {
                    MenuStep.ABORT -> return finish(ServerResult.MENU, true)
                    MenuStep.RUNNING -> {
                        task.running()
                        return finish(ServerResult.DONE, true)
                    }
                    MenuStep.STOPPED -> return finish(ServerResult.DONE, true)
                    MenuStep.WAIT -> Unit
                    else -> {
                        val button = when (step) {
                            MenuStep.START -> ServerButton.START
                            MenuStep.STOP -> ServerButton.STOP
                            else -> ServerButton.MORE
                        }
                        val path = controls[button] ?: return finish(ServerResult.MENU, true)
                        if (!click(root, path, button, task.labels)) return finish(ServerResult.MENU, true)
                        // A cancellation in the next frame also owns cleaning up this start.
                        if (button == ServerButton.START) task.running()
                    }
                }
            } finally { recycle(root) }
        }
        if (task === command) handler.postDelayed(check, 140L)
    }

    private fun belongs(node: AccessibilityNodeInfo) = node.packageName?.toString() == AndroidAutoPackage.NAME &&
        node.isVisibleToUser && node.isEnabled && !node.isPassword

    private fun identify(node: AccessibilityNodeInfo, labels: ServerLabels): ServerButton? {
        if (!belongs(node)) return null
        val text = labels.match(node.text)
        val description = labels.match(node.contentDescription)
        if (text != null && description != null && text != description) return null
        return text ?: description
    }

    /** Retain only paths to the three exact controls. Re-check each target just before clicking. */
    private fun visibleControls(root: AccessibilityNodeInfo, labels: ServerLabels): Map<ServerButton, List<Int>>? {
        val found = mutableMapOf<ServerButton, List<Int>>()
        var remaining = 320
        fun visit(node: AccessibilityNodeInfo, path: List<Int>): Boolean {
            if (node.packageName?.toString() != AndroidAutoPackage.NAME || node.isPassword) return true
            if (--remaining < 0 || path.size > 25) return false
            val button = identify(node, labels)
            if (button != null && found.put(button, path) != null) return false
            for (index in 0 until node.childCount) {
                val child = node.getChild(index) ?: continue
                try { if (!visit(child, path + index)) return false } finally { recycle(child) }
            }
            return true
        }
        return found.takeIf { visit(root, emptyList()) }
    }

    private fun click(root: AccessibilityNodeInfo, path: List<Int>, button: ServerButton, labels: ServerLabels): Boolean {
        val chain = mutableListOf(root)
        try {
            for (index in path) chain.add(chain.last().getChild(index) ?: return false)
            if (identify(chain.last(), labels) != button) return false
            for (node in chain.asReversed().take(3)) {
                if (!belongs(node) || node.isScrollable) return false
                if (node.isClickable) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            return false
        } finally { chain.drop(1).forEach(::recycle) }
    }

    @Suppress("DEPRECATION")
    private fun recycle(node: AccessibilityNodeInfo) { node.recycle() }
}
