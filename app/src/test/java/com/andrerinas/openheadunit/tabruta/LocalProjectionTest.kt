package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.self.SelfLauncherManager
import com.andrerinas.openheadunit.connection.self.SelfLauncherServices
import com.andrerinas.openheadunit.connection.self.launchers.SelfLauncherV17_4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket

/** Exercise the real peer selection and TCP transport, stopping before Google's handshake. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, shadows = [SignedApplicationShadow::class], sdk = [29, 36])
@LooperMode(LooperMode.Mode.PAUSED)
class LocalProjectionTest {
    @Test fun loopbackOnlyAndOpenSocketIsNotReportedAsAndroidAuto() {
        val app = RuntimeEnvironment.getApplication()
        val state = App.provide(app)
        app.androidAutoFixture()
        TabletProfile.accept(app, state.settings)
        TabletExecution.select(app, true)
        val service = Robolectric.buildService(AapService::class.java).get()
        val wifi = service.wifiLauncherManager
        val launcher = SelfLauncherV17_4(SelfLauncherManager(service, wifi), SelfLauncherServices(service, wifi))
        val ip = InetAddress.getByName("127.0.0.1")
        ServerSocket().use { socket ->
            socket.reuseAddress = true
            socket.bind(InetSocketAddress(ip, 5277))
            socket.soTimeout = 2_000
            try {
                TabletExecution.request(app)
                assertTrue(TabletExecution.admit(app, requireNotNull(TabletExecution.command(app))))
                assertTrue(runBlocking { launcher.run() })
                socket.accept().use { peer ->
                    assertEquals(ip, peer.inetAddress)
                    assertEquals(ip, peer.localAddress)
                    assertEquals(5277, peer.localPort)
                    assertTrue(state.commManager.isLoopbackSession)
                    assertSame(CommManager.ConnectionState.Connected, state.commManager.connectionState.value)
                    assertEquals(TabletExecution.Stage.STARTING, TabletExecution.stage.value)
                    assertFalse(wifi.isActive)
                    assertEquals(LinkStep.IDLE, WirelessSession.state.value.step)
                    assertNull(shadowOf(app).nextStartedActivity)
                }
            } finally {
                state.commManager.disconnect(sendByeBye = false, isUserExit = true, honorKillOnDisconnect = false)
                TabletExecution.reset()
            }
        }
    }
}
