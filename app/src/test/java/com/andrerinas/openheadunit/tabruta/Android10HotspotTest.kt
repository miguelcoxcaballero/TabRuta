package com.andrerinas.openheadunit.tabruta

import android.app.Application
import android.content.Context
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.LocalHotspotLedger
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.LocalHotspotPolicy
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.LocalOnlyHotspotHost
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** The S5e on Android 10 returns WifiConfiguration instead of Android 11's SoftApConfiguration. */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [29])
@ConscryptMode(ConscryptMode.Mode.OFF)
class Android10HotspotTest {
    @Test fun legacyReservationProvidesTheNetworkAndReleasesItOnClose() {
        val wifi = mock<WifiManager>()
        val ctx = mock<Context>()
        whenever(ctx.applicationContext).thenReturn(ctx)
        whenever(ctx.getSystemService(Context.WIFI_SERVICE)).thenReturn(wifi)
        val reservation = mock<WifiManager.LocalOnlyHotspotReservation>()
        val config = WifiConfiguration().apply {
            SSID = "\"TabRuta-test\""
            preSharedKey = "sample-network"
            BSSID = "02:19:81:40:23:52"
            allowedKeyManagement.set(4) // WPA2_PSK is public by name only from Android 14.
        }
        whenever(reservation.wifiConfiguration).thenReturn(config)
        val host = LocalOnlyHotspotHost(ctx, LocalHotspotLedger())
        val events = mutableListOf<LocalOnlyHotspotHost.Event>()
        host.start({ null }) { events += it }
        val callback = argumentCaptor<WifiManager.LocalOnlyHotspotCallback>()
        verify(wifi).startLocalOnlyHotspot(callback.capture(), any())
        callback.firstValue.onStarted(reservation)
        assertTrue(host.isLive)
        val net = events.single() as LocalOnlyHotspotHost.Event.Started
        assertEquals("TabRuta-test", net.ssid)
        assertEquals(config.preSharedKey, net.passphrase)
        assertEquals(config.BSSID, net.bssid)
        assertEquals(0, net.configuredFrequencyMhz)
        assertEquals(LocalHotspotPolicy.ReservationVerdict.Joinable,
            LocalHotspotPolicy.judgeReservation(net.ssid, net.passphrase, net.securityType))
        host.close()
        assertFalse(host.isLive)
        verify(reservation).close()
    }
}
