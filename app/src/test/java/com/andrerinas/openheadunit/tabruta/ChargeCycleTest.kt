package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.tabruta.ChargePhase.*
import org.junit.Assert.*
import org.junit.Test

class ChargeCycleTest {
    @Test fun chargerWithBatteryProtectionStillMeansDrive() {
        var phase = OFF.sample(plugged = true, secureLock = false)
        repeat(300) {
            assertEquals(POWERED, phase)
            phase = phase.sample(plugged = true, secureLock = it % 2 == 0)
        }
    }

    @Test fun aShortPowerDropDoesNotTearDownOrWakeTwice() {
        assertEquals(5_000L, ChargePhase.GRACE_MS)
        val grace = POWERED.sample(false, false)
        assertFalse(grace.waiting)
        assertEquals(GRACE, grace.sample(false, false))
        val returned = grace.sample(true, false)
        assertEquals(POWERED, returned)
        assertEquals(POWERED, returned.confirmLoss(false))
        assertEquals(POWERED, grace.confirmLoss(true))
        assertEquals(POWERED, grace.confirmLoss(null))
    }

    @Test fun onlyConfirmedLossParksTheTablet() {
        val parked = POWERED.sample(false, false).confirmLoss(false)
        assertEquals(PARKED, parked)
        assertTrue(parked.waiting)
        repeat(100) {
            assertEquals(parked, parked.sample(false, false))
            assertEquals(parked, parked.sample(false, true))
        }
        assertEquals(POWERED, parked.sample(true, false))
        assertEquals(UNLOCK, parked.sample(true, true))
    }

    @Test fun alreadyParkedSurvivesProcessRestartWithoutRelocking() {
        assertEquals(PARKED, OFF.sample(false, false, alreadyParked = true))
        assertEquals(GRACE, OFF.sample(false, false))
        assertEquals(UNLOCK, OFF.sample(true, true, alreadyParked = true))
        assertEquals(POWERED, OFF.sample(true, false, alreadyParked = true))
    }

    @Test fun secureUnlockWaitsForBothCurrentAndConsent() {
        assertTrue(UNLOCK.waiting)
        assertEquals(UNLOCK, UNLOCK.sample(true, true))
        assertEquals(POWERED, UNLOCK.sample(true, false))
        assertEquals(PARKED, UNLOCK.sample(false, false).confirmLoss(false))
    }

    @Test fun disabledAndUnknownEventsCannotActOnTheScreen() {
        assertEquals(OFF, OFF.confirmLoss(false))
        for (phase in ChargePhase.entries) {
            assertEquals(phase, phase.sample(null, true))
            if (phase != GRACE) assertEquals(phase, phase.confirmLoss(false))
        }
    }
}
