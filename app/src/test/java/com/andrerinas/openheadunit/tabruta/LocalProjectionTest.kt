package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.self.SelfLauncherManager
import com.andrerinas.openheadunit.connection.self.SelfLauncherServices
import com.andrerinas.openheadunit.connection.self.launchers.SelfLauncherV17_4
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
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
    @org.junit.After fun clearRequests() {
        TabletExecution.reset()
        ChargeToConnect.receiverCreated()
    }

    private fun runningLauncher(): SelfLauncherV17_4 {
        val app = RuntimeEnvironment.getApplication()
        app.androidAutoFixture()
        TabletProfile.accept(app, App.provide(app).settings)
        TabletExecution.select(app, true)
        val service = Robolectric.buildService(AapService::class.java).get()
        val wifi = service.wifiLauncherManager
        TabletExecution.request(app)
        assertTrue(TabletExecution.admit(app, requireNotNull(TabletExecution.command(app))))
        return SelfLauncherV17_4(SelfLauncherManager(service, wifi), SelfLauncherServices(service, wifi))
    }

    @Test fun aServerThatStartsLateStillUsesItsOnlySocketForProjection() {
        val launcher = runningLauncher()
        val comm = launcher.commManager
        val ip = InetAddress.getByName("127.0.0.1")
        try {
            ServerSocket().use { server ->
                server.reuseAddress = true
                server.soTimeout = 1_000
                runBlocking {
                    val opening = async { launcher.run() }
                    delay(450)
                    assertFalse(opening.isCompleted)
                    server.bind(InetSocketAddress(ip, 5277))
                    assertTrue(opening.await())
                }
                server.accept().use { peer ->
                    assertTrue(comm.isConnected && comm.isLoopbackSession)
                    assertNull(TabletExecution.problem)
                    assertEquals(TabletExecution.Stage.STARTING, TabletExecution.stage.value)
                    assertEquals(5277, peer.localPort)
                    peer.soTimeout = 80
                    // A probe-and-close would return EOF, consuming the only server connection.
                    assertThrows(java.net.SocketTimeoutException::class.java) { peer.getInputStream().read() }
                }
            }
        } finally {
            comm.disconnect(sendByeBye = false, isUserExit = true, honorKillOnDisconnect = false)
        }
    }

    @Test fun unavailableServerDoesNotOpenAnotherAppOrSuggestAnImaginaryPrompt() {
        val launcher = runningLauncher()
        assertFalse(runBlocking { launcher.run() })
        assertEquals(LocalProblem.SERVER_OFF, TabletExecution.problem)
        assertEquals(TabletExecution.Stage.SETUP, TabletExecution.stage.value)
        assertFalse(launcher.commManager.isConnected)
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
    }

    @Test fun cancellingDuringStartupStopsTheNextDialAndStaleFailure() {
        val launcher = runningLauncher()
        val token = requireNotNull(TabletExecution.activeRequest())
        runBlocking {
            val pending = async { launcher.run() }
            delay(110)
            TabletExecution.reset()
            assertFalse(TabletExecution.publishIfCurrent(token) { fail("Stale admission") })
            try { pending.await(); fail("Superseded attempt continued") }
            catch (_: CancellationException) {}
        }
        TabletExecution.failRequest(token, LocalProblem.SERVER_OFF)
        assertEquals(TabletExecution.Stage.IDLE, TabletExecution.stage.value)
        assertNull(TabletExecution.problem)
        assertFalse(launcher.commManager.isConnected)
    }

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
