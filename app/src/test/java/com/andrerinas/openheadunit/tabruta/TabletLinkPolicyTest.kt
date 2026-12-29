package com.andrerinas.openheadunit.tabruta

import android.bluetooth.BluetoothDevice
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.BluetoothWakePolicy.WakeOutcome
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.WppSessionChannel
import com.andrerinas.openheadunit.tabruta.LinkRecovery.Action
import com.andrerinas.openheadunit.tabruta.LinkRecovery.Sample
import org.junit.Assert.*
import org.junit.Test

class TabletLinkPolicyTest {
    private val ap = NativeStrategy.HOTSPOT
    private val direct = NativeStrategy.WIFI_DIRECT

    @Test fun noRetryOrWifiSwitchDuringCallsAndLongPhoneNotification() {
        val link = LinkRecovery()
        // Timeline relative to the second attempt. Only the hands-free profile has answered.
        for (now in 0L..92_000 step 500L) {
            val hfp = now in 3_000..23_000 || now in 33_000..54_000 || now in 66_000..89_000
            assertEquals(Action.WAIT, link.sample(Sample(now, inFlight = true, handsFree = hfp)))
            assertEquals(if (hfp) LinkStep.HANDS_FREE else LinkStep.WAITING, link.step)
        }
        // The actual protocol, Wi-Fi association and accepted socket must all outrank HFP.
        assertEquals(Action.WAIT, link.sample(Sample(93_000, handsFree = true, exchanging = true)))
        assertEquals(LinkStep.ANSWERED, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(95_000, handsFree = true, joining = true)))
        assertEquals(LinkStep.JOINING, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(99_000, joining = true, associated = true)))
        assertEquals(LinkStep.ASSOCIATED, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(102_000, busy = true)))
    }

    @Test fun oneWholeUnansweredManagerWakeNeverStartsASecondTwoMinuteBatch() {
        for (duration in listOf(68_000L, 83_000L, 120_000L)) {
            val link = LinkRecovery()
            for (now in 0L..duration step 250L) {
                assertEquals(Action.WAIT, link.sample(Sample(now, inFlight = true, handsFree = true)))
            }
            assertEquals(Action.WAIT, link.sample(Sample(duration + 250)))
            assertEquals(Action.WAIT, link.sample(Sample(duration + 5_999)))
            assertEquals(Action.END_BLUETOOTH, link.sample(Sample(duration + 6_000)))
        }
    }

    @Test fun anAnswerAfterTheLastWakeStillCompletesNormally() {
        val link = LinkRecovery()
        link.sample(Sample(0, inFlight = true))
        link.sample(Sample(120_000, inFlight = true, handsFree = true))
        assertEquals(Action.WAIT, link.sample(Sample(120_500)))
        assertEquals(Action.WAIT, link.sample(Sample(125_000, exchanging = true)))
        assertEquals(LinkStep.ANSWERED, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(126_000, joining = true)))
        assertEquals(Action.WAIT, link.sample(Sample(131_000, associated = true)))
        assertEquals(LinkStep.ASSOCIATED, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(135_000, busy = true)))
    }

    @Test fun noWifiRotationBetweenLatePhoneAckAndSession() {
        val link = LinkRecovery()
        link.sample(Sample(0, joining = true))
        link.sample(Sample(4_000, associated = true))
        for (now in 4_500L..16_499 step 50L)
            assertEquals(Action.WAIT, link.sample(Sample(now)))
        assertEquals(Action.WAIT, link.sample(Sample(16_500, associated = true)))
        assertEquals(LinkStep.ASSOCIATED, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(16_600)))
        assertEquals(Action.CHANGE_WIFI, link.sample(Sample(28_600)))
    }

    @Test fun aLongRunningIncomingCallsProfileCannotBlockForever() {
        val link = LinkRecovery()
        for (now in 0L..29_500 step 500L) {
            assertEquals(Action.WAIT, link.sample(Sample(now, handsFree = true)))
            assertEquals(LinkStep.HANDS_FREE, link.step)
        }
        assertEquals(Action.RETRY_BLUETOOTH, link.sample(Sample(30_000, handsFree = true)))
        assertEquals(Action.END_BLUETOOTH, link.sample(Sample(65_000, handsFree = true)))
    }

    @Test fun firstKnownHotspotIsTheOnlyParallelWake() {
        fun warm(saved: String? = "A", chosen: String = "a", prior: NativeStrategy? = ap,
                 route: NativeStrategy = ap, first: Boolean = true, assist: Boolean = false,
                 active: Boolean = true, busy: Boolean = false) =
            TabletLinkPolicy.canWarmUp(saved, chosen, prior, route, first, assist, active, busy)
        assertTrue(warm())
        assertFalse(warm(null))
        assertFalse(warm(chosen = "b"))
        assertFalse(warm(prior = null))
        assertFalse(warm(prior = direct, route = direct))
        assertFalse(warm(route = direct))
        assertFalse(warm(first = false))
        assertFalse(warm(assist = true))
        assertFalse(warm(active = false))
        assertFalse(warm(busy = true))
        assertFalse(warm(saved = "", chosen = ""))
    }

    @Test fun reuseNeverRearmsTheWrongOrCancelledNetwork() {
        for (bits in 0..127) {
            fun yes(bit: Int) = bits and (1 shl bit) != 0
            val got = TabletLinkPolicy.canReuse(yes(0), yes(1), yes(2), yes(3), yes(4), yes(5), yes(6))
            val want = bits in listOf(23, 27, 31)
            assertEquals("combination $bits", want, got)
        }
    }

    @Test fun onlyAnnounceOurOwnRealFrequency() {
        for (mhz in listOf(0, -1, 5000, 1000, 7450))
            assertTrue(TabletLinkPolicy.channel(mhz) is WppSessionChannel.Unavailable)
        for (mhz in listOf(2412, 2437, 2462, 5180, 5745))
            assertEquals(WppSessionChannel.Measured(mhz), TabletLinkPolicy.channel(mhz))
    }

    @Test fun failedExplicitDialRetriesSoonerButRespectsBackoffAndOtherPhones() {
        fun gap(outcome: WakeOutcome?, rounds: Int = 1, requested: Boolean = true,
                refused: Boolean = false, extra: Long = 0, default: Long = 15_000) =
            TabletLinkPolicy.retryGap(default, outcome, rounds, requested, refused, extra)
        assertEquals(3_000L, gap(WakeOutcome.DIALLED))
        assertEquals(6_000L, gap(WakeOutcome.DIALLED, 2))
        assertEquals(15_000L, gap(WakeOutcome.DIALLED, 3))
        assertEquals(5_000L, gap(WakeOutcome.ANSWERED, extra = 3_000))
        assertEquals(4_000L, gap(WakeOutcome.ANSWERED, extra = 60_000))
        assertEquals(1_000L, gap(WakeOutcome.ANSWERED, default = 1_000))
        for (outcome in WakeOutcome.entries) {
            assertEquals(15_000L, gap(outcome, requested = false))
            assertEquals(15_000L, gap(outcome, refused = true))
        }
        assertEquals(15_000L, gap(WakeOutcome.HELD_LINK))
        assertEquals(15_000L, gap(WakeOutcome.NOT_PAIRED))
    }

    @Test fun stopHoldingCallsAsSoonAsPhoneChangesOrLinkCloses() {
        fun keep(held: Long, busy: Boolean, same: Boolean = true, live: Boolean = true, ready: Boolean = true) =
            TabletLinkPolicy.keepHandsFree(ready, same, live, busy, held)
        assertTrue(keep(2_999, false))
        assertFalse(keep(3_000, false))
        assertTrue(keep(29_999, true))
        assertFalse(keep(30_000, true))
        assertFalse(keep(200, true, same = false))
        assertFalse(keep(200, true, live = false))
        assertFalse(keep(200, true, ready = false))
        assertFalse(keep(-1, false))
    }

    @Test fun confirmedJoinAndApprovedTcpProtectSameNetworkEvenWhenBluetoothCloses() {
        val radio = TabletRadioSignals()
        assertFalse(radio.joinedRecently(0))
        assertFalse(radio.tcpRecently(0))
        radio.joined(1_000)
        assertFalse(radio.joinedRecently(999))
        assertTrue(radio.joinedRecently(18_999))
        assertFalse(radio.joinedRecently(19_000))
        radio.tcp(18_000)
        assertTrue(radio.tcpRecently(19_000))
        radio.joined(19_500)
        radio.invalidateNetwork()
        assertFalse(radio.tcpRecently(20_000))
        assertFalse(radio.joinedRecently(20_000))
        assertEquals(18_000L, TabletLinkPolicy.joinedWait(2_000, true))
        assertEquals(23_000L, TabletLinkPolicy.joinedWait(23_000, true))
        assertEquals(2_000L, TabletLinkPolicy.joinedWait(2_000, false))
    }

    @Test fun oldSocketCannotMarkNewCallsLinkDisconnected() {
        val radio = TabletRadioSignals()
        val old = Any()
        val current = Any()
        radio.connected(old, 0)
        radio.connected(current, 4_000)
        radio.disconnected(old)
        assertTrue(radio.hasHandsFree)
        assertEquals(4_000L, radio.lastHandsFree)
        radio.disconnected(current)
        assertFalse(radio.hasHandsFree)
        radio.answered(16_220)
        radio.sent(16_525)
        assertEquals(16_220L, radio.lastAnswer)
        assertEquals(16_525L, radio.lastSent)
        radio.invalidateNetwork()
        assertEquals(-1L, radio.lastSent)
        assertEquals(-1L, radio.lastAnswer)
    }

    @Test fun reactOnlyToConfirmedLossOfPairingOrMissingKey() {
        assertEquals(false, BondWatch.evaluate(BluetoothDevice.BOND_NONE, false, false))
        assertNull(BondWatch.evaluate(BluetoothDevice.BOND_NONE, true, true))
        assertNull(BondWatch.evaluate(BluetoothDevice.BOND_BONDED, false, true))
        assertNull(BondWatch.evaluate(BluetoothDevice.BOND_BONDED, true, false))
        assertEquals(true, BondWatch.evaluate(BluetoothDevice.BOND_BONDED, true, true))
        for (listed in listOf(false, true)) for (missing in listOf(false, true))
            assertNull(BondWatch.evaluate(BluetoothDevice.BOND_BONDING, listed, missing))
    }

    @Test fun diagnosticsAreRelativeAndNeverRewriteTheEndOfAnAttempt() {
        val link = LinkTimings(70_000)
        assertTrue(link.report().isEmpty())
        link.network(direct, 70_000)
        link.step(LinkStep.HANDS_FREE, 62_000)
        link.network(ap, 75_100)
        link.frequency(5180)
        link.step(LinkStep.WAITING, 76_344)
        link.step(LinkStep.HANDS_FREE, 77_040)
        link.step(LinkStep.ANSWERED, 78_000)
        link.step(LinkStep.JOINING, 78_870)
        link.step(LinkStep.ASSOCIATED, 82_820)
        link.step(LinkStep.HANDS_FREE, 83_040)
        link.projected(85_340)
        val report = link.report()
        for (part in listOf("Red local · 5180 MHz","Bluetooth · 7,0 s","Android Auto · 8,0 s",
            "Red enviada · 8,8 s", "Wi-Fi confirmado · 12,8 s", "Proyección · 15,3 s", "Cambios de red · 1"))
            assertTrue(report, report.contains(part))
        link.cancelled(86_000)
        link.network(direct, 87_000)
        link.frequency(2412)
        assertEquals(report, link.report())
    }
}
