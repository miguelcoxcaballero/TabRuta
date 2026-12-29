package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.connection.ConnectionStage
import com.andrerinas.openheadunit.utils.ConnectionIssue

/**
 * One watchdog per verified network. The engine already owns the HFP wake loop.
 * Neither a paired device, a call profile nor a TCP socket proves projection.
 * A Wi-Fi retry requires evidence that the phone received the network first.
 */
internal class LinkRecovery {
    enum class Action { WAIT, CHECK_LISTENERS, RETRY_BLUETOOTH, CHANGE_WIFI, END_BLUETOOTH, END_WIFI }

    data class Sample(
        val now: Long,
        val active: Boolean = true,
        val inFlight: Boolean = false,
        val exchanging: Boolean = false,
        val joining: Boolean = false,
        val busy: Boolean = false,
        val awake: Boolean = true,
        val stage: ConnectionStage? = null,
        val anotherNetwork: Boolean = true
    )

    private var started = -1L
    private var lastProgress = -1L
    private var endedAt = -1L
    private var lastProbe = -1L
    private var repairedListener = false
    private var secondWake = false
    private var shared = false
    private var sawExchange = false
    var step: LinkStep = LinkStep.WAITING
        private set

    fun sample(s: Sample): Action {
        if (started < 0L) {
            started = s.now
            lastProgress = s.now
        }
        // Never tear down a cable, an accepted socket, or an active handoff. A screen label
        // alone can be left over from the previous attempt. Only the manager owns a live join.
        if (s.busy || !s.awake) {
            lastProgress = s.now
            return Action.WAIT
        }
        if (s.exchanging || s.joining) {
            sawExchange = true
            shared = shared || s.joining
            step = when {
                s.joining -> LinkStep.JOINING
                s.stage == ConnectionStage.SENDING_CREDENTIALS -> LinkStep.SENDING
                else -> LinkStep.ANSWERED
            }
            lastProgress = s.now
            endedAt = -1L
            return Action.WAIT
        }
        if (endedAt < 0L && sawExchange) endedAt = s.now
        val quiet = s.now - lastProgress
        val elapsed = s.now - started
        step = when {
            sawExchange || secondWake || repairedListener -> LinkStep.RECOVERING
            elapsed >= 8_000L -> LinkStep.CALLS_HINT
            else -> LinkStep.WAITING
        }
        if (s.inFlight) return Action.WAIT

        // Once the phone has finished trying Wi-Fi, leave room for Android's late socket.
        // Never cycle between transports. Each route is used at most once.
        if (shared && endedAt >= 0L && s.now - endedAt >= 4_000L && quiet >= 4_000L) {
            return if (s.anotherNetwork) Action.CHANGE_WIFI else Action.END_WIFI
        }
        if (!s.active && !repairedListener && quiet >= 5_000L) {
            repairedListener = true
            lastProbe = s.now
            step = LinkStep.RECOVERING
            return Action.CHECK_LISTENERS
        }
        if (lastProbe >= 0L && s.now - lastProbe < 5_000L) return Action.WAIT
        if (!secondWake && s.active && quiet >= (if (sawExchange) 6_000L else 18_000L)) {
            secondWake = true
            lastProbe = s.now
            step = LinkStep.RECOVERING
            return Action.RETRY_BLUETOOTH
        }
        if (elapsed >= 65_000L && quiet >= 12_000L && (lastProbe < 0 || s.now - lastProbe >= 16_000L)) {
            return if (shared) Action.END_WIFI else Action.END_BLUETOOTH
        }
        return Action.WAIT
    }

    companion object {
        val bluetoothIssues = setOf(
            ConnectionIssue.BLUETOOTH_SENT_NO_DATA, ConnectionIssue.HANDS_FREE_HELD_ELSEWHERE,
            ConnectionIssue.HANDS_FREE_RECORD_REFUSED, ConnectionIssue.PHONE_REFUSED_HANDS_FREE,
            ConnectionIssue.PHONE_HOLDS_STALE_ENDPOINT, ConnectionIssue.AA_LACKS_PROJECTION_ROLE
        )

        fun explain(issue: ConnectionIssue?, wifi: Boolean): String = when (issue) {
            ConnectionIssue.HANDS_FREE_HELD_ELSEWHERE, ConnectionIssue.PHONE_REFUSED_HANDS_FREE ->
                "El móvil no aceptó el enlace de manos libres de la tablet. Desconecta temporalmente el manos libres del coche o los auriculares del móvil y vuelve a intentarlo."
            ConnectionIssue.HANDS_FREE_RECORD_REFUSED ->
                "Android no pudo abrir el canal de manos libres. Apaga y enciende el Bluetooth de la tablet y vuelve a intentarlo."
            ConnectionIssue.PHONE_HOLDS_STALE_ENDPOINT ->
                "El móvil recuerda una red antigua. En Android Auto → Coches conectados anteriormente, olvida TabRuta y vuelve a vincular la tablet."
            ConnectionIssue.AA_LACKS_PROJECTION_ROLE ->
                "Revisa Android Auto en el móvil. Comprueba que esté habilitado y permite añadir nuevos coches."
            ConnectionIssue.BLUETOOTH_SENT_NO_DATA ->
                "El móvil abrió el canal de Android Auto pero no respondió. Desbloquéalo, revisa los avisos de Android Auto y vuelve a intentarlo."
            else -> if (wifi)
                "El móvil recibió la red por Bluetooth, pero la proyección no arrancó. Comprueba el Wi-Fi del móvil y acepta los avisos de Android Auto."
            else "Android Auto no respondió. «Conectado para llamadas» solo indica manos libres. Desbloquea el móvil y revisa Android Auto → Coches conectados anteriormente."
        }
    }
}
