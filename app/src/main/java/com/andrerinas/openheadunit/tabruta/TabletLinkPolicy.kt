package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.BluetoothWakePolicy.WakeOutcome
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.WppChannelListPolicy
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.WppSessionChannel

/** Decisions shared by the tablet and the receiver. All clocks are elapsed realtime. */
internal object TabletLinkPolicy {
    // When the phone has confirmed association, do not rebuild the AP beneath its socket.
    const val JOIN_GRACE_MS = 18_000L
    const val NEW_HANDOFF_GRACE_MS = 12_000L

    fun canReuse(sameTarget: Boolean, sameNetwork: Boolean, live: Boolean, creating: Boolean,
                 active: Boolean, paused: Boolean, assisted: Boolean): Boolean =
        sameTarget && sameNetwork && (live || creating) && active && !paused && !assisted

    /** Overlap only a known phone's wake with setup of its previously working local hotspot.
     * The address, passkey and port still go through the ordinary verification path. */
    fun canWarmUp(workingPhone: String?, picked: String, previous: NativeStrategy?,
                  now: NativeStrategy, first: Boolean, assisted: Boolean,
                  active: Boolean, busy: Boolean): Boolean =
        first && !assisted && active && !busy && picked.isNotBlank() &&
            picked.equals(workingPhone, true) && previous == now && now == NativeStrategy.HOTSPOT

    /** A router's channel and the channel of the local-only AP frequently differ on Samsung.
     * Do not give the phone the station frequency or assume channel 1 when the AP is unmeasured. */
    fun channel(mhz: Int): WppSessionChannel =
        if (WppChannelListPolicy.isRealChannel(mhz)) WppSessionChannel.Measured(mhz)
        else WppSessionChannel.Unavailable("The tablet did not report the frequency of its own network.")

    /** Debit any extra time spent keeping a confirmed, selected HFP socket from an ordinary
     * retry gap. A refused phone, the automatic multi-phone plan and held links keep their
     * own backoffs. A failed first dial need not cost the driver a full 15-second pause. */
    fun retryGap(defaultMs: Long, outcome: WakeOutcome?, rounds: Int, requested: Boolean,
                 refused: Boolean, heldExtraMs: Long): Long {
        if (!requested || refused) return defaultMs
        return when {
            outcome == WakeOutcome.DIALLED && rounds == 1 -> minOf(defaultMs, 3_000L)
            outcome == WakeOutcome.DIALLED && rounds == 2 -> minOf(defaultMs, 6_000L)
            outcome == WakeOutcome.ANSWERED && rounds <= 2 ->
                minOf(defaultMs, (8_000L - heldExtraMs.coerceAtLeast(0)).coerceAtLeast(4_000L))
            else -> defaultMs
        }
    }

    /** Keep a completed HFP service level link intact across the gap where a slow phone
     * opens Android Auto. A cancelled job, a dropped socket or a different pick ends it. */
    fun keepHandsFree(established: Boolean, samePick: Boolean, open: Boolean,
                      handshaking: Boolean, extraMs: Long): Boolean =
        established && samePick && open && extraMs >= 0 &&
            extraMs < if (handshaking) 30_000L else 3_000L

    fun joinedWait(engineWait: Long, verified: Boolean): Long =
        if (verified) maxOf(engineWait, JOIN_GRACE_MS) else engineWait
}

/** One instance per radio manager. No sockets, device names, network names or addresses.
 * A late close belonging to an older HFP link cannot erase a newer link. */
internal class TabletRadioSignals {
    private val handsFree = java.util.concurrent.atomic.AtomicReference<Any?>(null)
    @Volatile private var networkConfirmedAt = -1L
    @Volatile private var tcpAt = -1L
    @Volatile var lastHandsFree = -1L
        private set
    @Volatile var lastAnswer = -1L
        private set
    @Volatile var lastSent = -1L
        private set
    val hasHandsFree: Boolean get() = handsFree.get() != null
    fun connected(token: Any, now: Long) { lastHandsFree = now; handsFree.set(token) }
    fun disconnected(token: Any) { handsFree.compareAndSet(token, null) }
    fun answered(now: Long) { lastAnswer = now }
    fun sent(now: Long) { lastSent = now }
    fun joined(now: Long) { networkConfirmedAt = now }
    fun tcp(now: Long) { tcpAt = now }
    fun joinedRecently(now: Long): Boolean =
        networkConfirmedAt.let { it >= 0 && now - it in 0 until TabletLinkPolicy.JOIN_GRACE_MS }
    fun tcpRecently(now: Long): Boolean =
        tcpAt.let { it >= 0 && now - it in 0 until TabletLinkPolicy.JOIN_GRACE_MS }
    fun invalidateNetwork() {
        networkConfirmedAt = -1L
        tcpAt = -1L
        lastSent = -1L
        lastAnswer = -1L
    }
}
