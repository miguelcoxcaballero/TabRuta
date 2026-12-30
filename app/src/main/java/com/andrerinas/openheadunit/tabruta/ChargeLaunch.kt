package com.andrerinas.openheadunit.tabruta

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Presentation of one ignition, shared by the launcher and the video window.
 * All transitions run on Main. A tap has no access to the transport or to its timers.
 */
internal object ChargeLaunch {
    enum class Screen { NORMAL, ASLEEP, LOADING, ATTENTION, DETAILS }

    private val display = MutableStateFlow(Screen.NORMAL)
    val screen = display.asStateFlow()
    val covering get() = when (display.value) {
        Screen.ASLEEP, Screen.LOADING, Screen.ATTENTION -> true
        Screen.NORMAL, Screen.DETAILS -> false
    }
    val details get() = display.value == Screen.DETAILS
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var serial = 0L
    val session get() = serial.takeIf {
        display.value != Screen.NORMAL && display.value != Screen.ASLEEP
    }

    // A missing phone must not leave a spinner running forever or light up the dashboard.
    // This changes the hint only. The receiver can still connect when the phone appears.
    private val hint = Runnable {
        when (display.value) {
            Screen.LOADING -> display.value = Screen.ATTENTION
            Screen.DETAILS -> reset()
            else -> Unit
        }
    }

    fun start() {
        serial++
        main.removeCallbacks(hint)
        display.value = Screen.LOADING
        main.postDelayed(hint, 75_000L)
    }

    fun reset(asleep: Boolean = false) {
        main.removeCallbacks(hint)
        display.value = if (asleep) Screen.ASLEEP else Screen.NORMAL
    }

    fun manualWake() {
        if (display.value == Screen.ASLEEP) reset()
    }

    fun reveal(): Boolean {
        when (display.value) {
            Screen.LOADING -> display.value = Screen.DETAILS
            Screen.ATTENTION, Screen.ASLEEP -> reset()
            else -> return false
        }
        return true
    }

    fun needsHelp() {
        if (display.value == Screen.LOADING) {
            main.removeCallbacks(hint)
            display.value = Screen.ATTENTION
        }
    }

    /** A late callback from a destroyed decoder must never uncover the next drive. */
    fun firstFrame(id: Long): Boolean {
        if (id != session) return false
        reset()
        return true
    }
}
