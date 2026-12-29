package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.connection.ConnectionStage
import com.andrerinas.openheadunit.tabruta.LinkRecovery.Action
import com.andrerinas.openheadunit.tabruta.LinkRecovery.Sample
import com.andrerinas.openheadunit.utils.ConnectionIssue
import org.junit.Assert.*
import org.junit.Test

class LinkRecoveryTest {
    @Test fun callsOnlyNeverMeansAndroidAutoOrAReasonToRotateWifi() {
        val link = LinkRecovery()
        assertEquals(Action.WAIT, link.sample(Sample(0)))
        assertEquals(LinkStep.WAITING, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(8_000)))
        assertEquals(LinkStep.CALLS_HINT, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(20_000, inFlight = true)))
        assertEquals(Action.RETRY_BLUETOOTH, link.sample(Sample(23_000)))
        assertEquals(LinkStep.RECOVERING, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(51_000)))
        assertEquals(Action.END_BLUETOOTH, link.sample(Sample(66_000)))
    }

    @Test fun replaceADeadListenerOnceOnly() {
        val link = LinkRecovery()
        assertEquals(Action.WAIT, link.sample(Sample(0, active = false)))
        assertEquals(Action.WAIT, link.sample(Sample(4_999, active = false)))
        assertEquals(Action.CHECK_LISTENERS, link.sample(Sample(5_000, active = false)))
        assertEquals(Action.WAIT, link.sample(Sample(10_000, active = false)))
        assertEquals(Action.WAIT, link.sample(Sample(35_000, active = false)))
        assertEquals(Action.END_BLUETOOTH, link.sample(Sample(65_000, active = false)))
    }

    @Test fun acceptsLateWifiJoinAfterAndroidAutoRespondsAndOnlyThenSuggestsOtherNetwork() {
        val link = LinkRecovery()
        assertEquals(Action.WAIT, link.sample(Sample(10)))
        assertEquals(Action.WAIT, link.sample(Sample(23_000, exchanging = true)))
        assertEquals(LinkStep.ANSWERED, link.step)
        assertEquals(Action.WAIT, link.sample(Sample(26_000, exchanging = true,
            stage = ConnectionStage.SENDING_CREDENTIALS)))
        assertEquals(LinkStep.SENDING, link.step)
        for (now in 27_000L..108_000L step 500L) {
            assertEquals(Action.WAIT, link.sample(Sample(now, joining = true)))
            assertEquals(LinkStep.JOINING, link.step)
        }
        assertEquals(Action.WAIT, link.sample(Sample(109_000)))
        assertEquals(Action.WAIT, link.sample(Sample(120_999)))
        assertEquals(Action.CHANGE_WIFI, link.sample(Sample(121_000)))
    }

    @Test fun noOscillationAfterLastNetwork() {
        val link = LinkRecovery()
        assertEquals(Action.WAIT, link.sample(Sample(1, joining = true)))
        assertEquals(Action.WAIT, link.sample(Sample(2)))
        assertEquals(Action.END_WIFI, link.sample(Sample(12_002, anotherNetwork = false)))
    }

    @Test fun interruptedExchangeGetsAnotherBluetoothAttemptInsteadOfChangingTheNetwork() {
        val link = LinkRecovery()
        assertEquals(Action.WAIT, link.sample(Sample(0, exchanging = true)))
        assertEquals(Action.WAIT, link.sample(Sample(5_999)))
        assertEquals(Action.RETRY_BLUETOOTH, link.sample(Sample(6_000)))
        assertEquals(Action.WAIT, link.sample(Sample(6_001)))
    }

    @Test fun aStaleDisplayLabelIsNotEvidenceThatThePhoneReceivedAnything() {
        val link = LinkRecovery()
        assertEquals(Action.WAIT, link.sample(Sample(10, stage = ConnectionStage.PHONE_JOINING)))
        assertEquals(Action.RETRY_BLUETOOTH, link.sample(Sample(18_010, stage = ConnectionStage.PHONE_JOINING)))
    }

    @Test fun neverInterruptAnActiveAttemptUsbAPausedPhoneOrAPhoneStillJoining() {
        for (previouslyJoined in listOf(false, true)) {
            for (state in listOf(Sample(0, inFlight = true), Sample(0, exchanging = true),
                    Sample(0, joining = true), Sample(0, busy = true), Sample(0, awake = false))) {
                val link = LinkRecovery()
                link.sample(Sample(0, joining = previouslyJoined))
                for (time in 1_000L..155_000L step 1_000L)
                    assertEquals(Action.WAIT, link.sample(state.copy(now = time)))
            }
        }
    }

    @Test fun failureMessagesTellBluetoothApartFromWifi() {
        assertTrue(LinkRecovery.explain(null, false).contains("Android Auto"))
        assertTrue(LinkRecovery.explain(null, true).contains("Wi-Fi"))
        assertTrue(LinkRecovery.explain(ConnectionIssue.HANDS_FREE_HELD_ELSEWHERE, false).contains("manos libres"))
        assertTrue(LinkRecovery.explain(ConnectionIssue.PHONE_HOLDS_STALE_ENDPOINT, true).contains("red antigua"))
        for (issue in LinkRecovery.bluetoothIssues) {
            assertTrue(LinkRecovery.explain(issue, false).length > 30)
        }
    }
}
