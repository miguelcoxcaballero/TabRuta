package com.andrerinas.openheadunit.tabruta

import android.Manifest
import com.andrerinas.openheadunit.aap.protocol.messages.AudioSinkAnnouncementPolicy
import com.andrerinas.openheadunit.connection.ConnectionStage
import com.andrerinas.openheadunit.input.TouchCoordinate
import com.andrerinas.openheadunit.input.TouchCoordinateMapper
import com.andrerinas.openheadunit.main.HomePrimaryPolicy as Home
import com.andrerinas.openheadunit.utils.MarginStrategyPolicy
import com.andrerinas.openheadunit.utils.NegotiatedResolutionPolicy
import com.andrerinas.openheadunit.utils.ProjectionGeometryPolicy as Geometry
import com.andrerinas.openheadunit.utils.Settings
import org.junit.Assert.*
import org.junit.Test

class PanelTest {
    private val fill = Settings.VideoFitMode.FILL

    @Test fun tabS8Negotiates1440WhenHevcIsAvailableAndFullHdOtherwise() {
        for (api in 31..36) {
            assertEquals(Settings.Resolution._2560x1440,
                NegotiatedResolutionPolicy.autoLadder(2560, 1600, fill, true, true, api))
            assertEquals(Settings.Resolution._1920x1080,
                NegotiatedResolutionPolicy.autoLadder(2560, 1600, fill, false, false, api))
        }
    }

    @Test fun advertisedMarginAndTouchGridMatchTheWholeSixteenByTenPanel() {
        for ((w, h) in listOf(2560 to 1440, 1920 to 1080, 1280 to 720, 800 to 480)) {
            val scale = Geometry.marginScaleFactor(fill, 2560, 1600, w, h)
            val dx = Geometry.widthMargin(w, 2560, scale)
            val dy = Geometry.heightMargin(h, 1600, scale)
            assertEquals(MarginStrategyPolicy.Strategy.MARGIN, MarginStrategyPolicy.select(fill, 2560, 1600, w, h))
            assertEquals(0, dy)
            assertEquals(0, (w - dx) * 10 - h * 16)
            assertEquals(10000, Geometry.pixelAspectRatioE4(fill, 2560, 1600, w, h, dx, dy))
            assertEquals(1f, Geometry.scaleY(fill, 2560, 1600, w, h, dx, dy), .001f)
            assertEquals(w.toFloat() / (w - dx), Geometry.scaleX(fill, 2560, 1600, w, h, dx, dy), .001f)
            for (x in 0..16) for (y in 0..10) {
                val point = TouchCoordinateMapper.map(
                    x * 160f, y * 160f, 2560f, 1600f, w, h, dx.toFloat(), dy.toFloat(), fill, false
                )
                assertEquals(TouchCoordinate((w - dx) * x / 16, h * y / 10), point)
            }
        }
    }

    @Test fun initialPictureForGalaxyTablets() {
        for (model in listOf("SM-T720", "SM-T725", "SM-T727A", "SM-P610", "SM-P613", "SM-P620", "SM-P625")) {
            assertEquals(Picture.COOL, TabletProfile.initialPicture(model))
        }
        assertEquals(Picture.BALANCED, TabletProfile.initialPicture("SM-X700"))
        assertEquals(Picture.BALANCED, TabletProfile.initialPicture("SM-X706B"))
    }

    @Test fun tabS6LiteFillsItsFiveByThreePanelAtBothHandsetLoads() {
        for ((w, h) in listOf(1280 to 720, 1920 to 1080)) {
            val scale = Geometry.marginScaleFactor(fill, 2000, 1200, w, h)
            val dx = Geometry.widthMargin(w, 2000, scale)
            val dy = Geometry.heightMargin(h, 1200, scale)
            assertEquals(0, dy)
            assertEquals(0, (w - dx) * 3 - h * 5)
            for (x in 0..10) for (y in 0..6) {
                val point = TouchCoordinateMapper.map(
                    x * 200f, y * 200f, 2000f, 1200f, w, h, dx.toFloat(), dy.toFloat(), fill, false
                )
                assertEquals(TouchCoordinate((w - dx) * x / 10, h * y / 6), point)
            }
        }
    }

    @Test fun gesturesRemainWithinTheMapAfterRotation() {
        val x = TouchCoordinateMapper.map(800f, 1280f, 1600f, 2560f, 1440, 2560, 0f, 256f, fill, false)
        assertEquals(TouchCoordinate(720, 1152), x)
    }

    @Test fun mediaAndGuidanceAreIndependentFromMicAccess() {
        val channels = AudioSinkAnnouncementPolicy.announce(true, false, false)
        assertTrue(channels.media && channels.speech)
        val directions = AudioSinkAnnouncementPolicy.announce(true, false, true)
        assertTrue(directions.speech && !directions.media)
        val phone = AudioSinkAnnouncementPolicy.announce(false, false, false)
        assertFalse(phone.speech || phone.media)
    }

    @Test fun requestsPreciseWifiVisibilityButCanPairWithoutItFromAndroid13() {
        for (sdk in 29..36) {
            val p = TabletProfile.wirelessPermissions(sdk)
            assertEquals(sdk >= 31, p.contains(Manifest.permission.BLUETOOTH_CONNECT))
            assertEquals(sdk >= 31, p.contains(Manifest.permission.BLUETOOTH_SCAN))
            assertEquals(sdk >= 31, p.contains(Manifest.permission.BLUETOOTH_ADVERTISE))
            assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in p)
            assertEquals(sdk < 33, Manifest.permission.ACCESS_FINE_LOCATION in TabletProfile.requiredRadioPermissions(sdk))
            assertTrue(Manifest.permission.ACCESS_COARSE_LOCATION in p)
            assertEquals(sdk < 33, Manifest.permission.ACCESS_COARSE_LOCATION in TabletProfile.requiredRadioPermissions(sdk))
            assertEquals(sdk >= 33, Manifest.permission.NEARBY_WIFI_DEVICES in p)
            assertFalse(Manifest.permission.RECORD_AUDIO in p)
        }
    }

    @Test fun phoneOnUsbHasPriorityAndAConnectionIsNotYetAProjection() {
        val ready = Home.Input(setOf(Home.Connection.USB, Home.Connection.WIFI), Home.Connection.WIFI,
            usbPhoneDetected = true, sessionActive = false, reconnectTarget = null, wifiScanning = false)
        assertEquals(Home.Status.PHONE_DETECTED, Home.decide(ready).status)
        assertEquals(Home.Connection.USB, Home.decide(ready).primary)
        assertEquals(Home.Status.CONNECTING, Home.decide(ready.copy(stage = ConnectionStage.PHONE_JOINING)).status)
        assertEquals(Home.Status.ACTIVE_SESSION, Home.decide(ready.copy(sessionActive = true)).status)
    }
}
