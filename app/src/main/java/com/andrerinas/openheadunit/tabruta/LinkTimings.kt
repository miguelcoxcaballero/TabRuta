package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy

/** The most recent connection in this process only. No wall clock, Android IDs, MACs or SSIDs. */
internal class LinkTimings(private val started: Long) {
    private val milestones = linkedMapOf<String, Long>()
    private var route = ""
    private var changes = 0
    private var ended = false
    private var frequency = 0

    fun network(strategy: NativeStrategy, now: Long) {
        if (ended) return
        if (route.isNotEmpty()) changes++
        route = if (strategy == NativeStrategy.HOTSPOT) "Red local" else "Wi-Fi Direct"
        frequency = 0
        record(route, now)
    }

    fun frequency(mhz: Int) {
        if (!ended && mhz in 2400..5900) frequency = mhz
    }

    private fun record(name: String, now: Long) {
        if (!ended && now >= started) milestones.putIfAbsent(name, now - started)
    }

    fun step(value: LinkStep, now: Long) {
        when (value) {
            LinkStep.WAITING -> record("Red preparada", now)
            LinkStep.HANDS_FREE -> record("Bluetooth", now)
            LinkStep.ANSWERED, LinkStep.SENDING -> record("Android Auto", now)
            LinkStep.JOINING -> record("Red enviada", now)
            LinkStep.ASSOCIATED -> record("Wi-Fi confirmado", now)
            LinkStep.SECURING -> record("Inicio de sesión", now)
            LinkStep.FAILED -> finish("Sin conexión", now)
            else -> Unit
        }
    }

    fun projected(now: Long) = finish("Proyección", now)
    fun cancelled(now: Long) = finish("Detenido", now)

    private fun finish(result: String, now: Long) {
        if (!ended) {
            record(result, now)
            ended = true
        }
    }

    fun report(): String {
        if (route.isEmpty()) return ""
        val channel = if (frequency > 0) " · $frequency MHz" else ""
        val steps = milestones.entries.joinToString("\n") { (name, ms) ->
            "$name · ${ms / 1000},${ms / 100 % 10} s"
        }
        return "\nÚltimo enlace · $route$channel\n$steps\nCambios de red · $changes"
    }
}
