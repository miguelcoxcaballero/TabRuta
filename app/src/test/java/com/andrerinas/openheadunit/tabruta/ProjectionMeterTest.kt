package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.aap.NarrowBandProfilePolicy
import com.andrerinas.openheadunit.decoder.video.DecoderConfigLadder
import org.junit.Assert.*
import org.junit.Test

class ProjectionMeterTest {
    private val second = 1_000_000_000L

    @Test fun receivedAndDisplayedAreIndependentFromRequestedFps() {
        for ((inRate, outRate) in listOf(60 to 60, 60 to 10, 30 to 30, 10 to 10)) {
            val m = FrameWindow()
            repeat(2 * inRate) { m.record(it * second / inRate, true) }
            for (i in (2 * outRate - 1) downTo 0) m.record(i * second / outRate, false)
            assertEquals(FrameWindow.Result(inRate, outRate), m.sample(2_300_000_000L))
            assertEquals(FrameWindow.Result(0, 0), m.sample(5 * second))
        }
    }

    @Test fun sampleSurvivesDisconnectAndIgnoresRetiredCallbacks() {
        val m = FrameWindow()
        assertNull(m.sample(0L))
        repeat(30 * 60) { m.record(it * second / 60, true) }
        assertEquals(FrameWindow.Result(60, null), m.sample(30 * second))
        repeat(120) { m.record(28 * second + it * second / 60, false) }
        m.finish(30 * second)
        repeat(45) { m.record(29 * second, false) }
        assertEquals(FrameWindow.Result(60, 60), m.sample(60 * second))
    }

    @Test fun tabletRequestsRealTimeDecodeButAllowsCodecAndRadioRecovery() {
        val ladder = DecoderConfigLadder.tiers("c2.qti.avc.decoder", 36, true, true, 60)
        val keys = ladder.first().integerKeys
        assertEquals(60, keys[DecoderConfigLadder.KEY_OPERATING_RATE])
        assertEquals(1, keys[DecoderConfigLadder.KEY_LOW_LATENCY])
        assertEquals(0, keys[DecoderConfigLadder.KEY_PRIORITY])
        assertTrue(ladder.last().integerKeys.isEmpty())
        fun rate(frequency: Int, radio: Boolean) =
            NarrowBandProfilePolicy.cappedFrameRate(60, true, radio, true, frequency)
        assertEquals(60, rate(0, false))
        assertEquals(60, rate(5180, true))
        assertEquals(30, rate(2437, true))
    }
}
