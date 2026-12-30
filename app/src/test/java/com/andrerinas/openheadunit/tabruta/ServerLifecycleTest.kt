package com.andrerinas.openheadunit.tabruta

import android.os.Looper
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.ConnectionPriorityPolicy
import com.andrerinas.openheadunit.utils.ConnectionIssue
import com.andrerinas.openheadunit.utils.ConnectionIssues
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.time.Duration

internal class MenuFixture : ServerAssistant {
    val actions = mutableListOf<ServerAction>()
    var stopResult = ServerResult.DONE
    var pending: (() -> Unit)? = null
    var defer = false
    override fun operate(action: ServerAction, running: () -> Unit, done: (ServerResult) -> Unit) {
        actions += action
        val complete = {
            if (action != ServerAction.STOP) running()
            done(if (action == ServerAction.STOP) stopResult else ServerResult.DONE)
        }
        if (defer) pending = complete else complete()
    }
    override fun cancel() { pending = null }
    override fun disable() = cancel()
}

@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, shadows = [SignedApplicationShadow::class], sdk = [29])
@LooperMode(LooperMode.Mode.PAUSED)
class ServerLifecycleTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val comm get() = App.provide(app).commManager
    private val menu = MenuFixture()
    private val instance = AapService::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private lateinit var service: AapService
    @Suppress("UNCHECKED_CAST")
    private val flow get() = CommManager::class.java.getDeclaredField("_connectionState")
        .apply { isAccessible = true }.get(comm) as MutableStateFlow<CommManager.ConnectionState>
    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Before fun prepare() {
        app.androidAutoFixture()
        TabletProfile.accept(app, App.provide(app).settings)
        TabletExecution.select(app, true)
        service = Robolectric.buildService(AapService::class.java).get()
        instance.set(null, service)
        ServerControl.bind(menu)
    }

    @After fun close() {
        TabletExecution.reset()
        ServerControl.disable(app)
        PhoneServer.cancel()
        service.serviceScope.cancel()
        instance.set(null, null)
        ChargeToConnect.receiverCreated()
        ChargeToConnect.monitorStopped()
    }

    private fun admit() {
        assertTrue(TabletExecution.admit(app, requireNotNull(TabletExecution.command(app))))
        TabletExecution.serverAccepted(requireNotNull(TabletExecution.activeRequest()))
    }

    private fun end(user: Boolean = false) {
        val state = CommManager.ConnectionState.Disconnected(
            isUserExit = user, wasLoopbackSession = true, hadPhysicalConnection = true,
            silentServer = if (!user) "127.0.0.1" to 5277 else null)
        flow.value = state
        TabletExecution.observed(service, state)
        advance(1)
    }

    @Test fun silentPeerIsRecoveredOnceThenReportedAsLocalEvenIfErrorWasConflated() {
        ServerControl.enable(app)
        TabletExecution.request(app)
        advance(260)
        val first = requireNotNull(TabletExecution.command(app))
        admit()
        end()
        assertEquals(TabletExecution.Stage.RECOVERING, TabletExecution.stage.value)
        advance(2_900)
        assertNull(TabletExecution.command(app))
        advance(400)
        assertEquals(listOf(ServerAction.START, ServerAction.RESTART), menu.actions)
        assertFalse(TabletExecution.admit(app, first))
        admit()
        end()
        assertEquals(LocalProblem.SILENT, TabletExecution.problem)
        assertFalse(TabletExecution.problem!!.explanation.contains("teléfono"))
        advance(80_000)
        assertEquals(listOf(ServerAction.START, ServerAction.RESTART, ServerAction.STOP), menu.actions)
        assertFalse(ServerControl.owned(app))
        assertNull(TabletExecution.command(app))
        assertEquals(TabletExecution.Stage.SETUP, TabletExecution.stage.value)
    }

    @Test fun manuallyManagedServerIsRetriedButNeverTouched() {
        TabletExecution.request(app)
        advance(260)
        admit()
        end()
        advance(3_010)
        admit()
        end()
        advance(90_000)
        assertTrue(menu.actions.isEmpty())
        assertEquals(LocalProblem.SILENT, TabletExecution.problem)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun cancellingDuringTheWaitCancelsEvenAnAlreadyScheduledRestart() {
        ServerControl.enable(app)
        TabletExecution.request(app)
        advance(260)
        admit()
        end()
        advance(1_000)
        TabletExecution.reset()
        advance(10_000)
        assertEquals(listOf(ServerAction.START, ServerAction.STOP), menu.actions)
        assertNull(TabletExecution.command(app))
        assertEquals(TabletExecution.Stage.IDLE, TabletExecution.stage.value)
    }

    @Test fun userDisconnectAndSourceChangeDoNotRetryAndCannotDoubleStop() {
        ServerControl.enable(app)
        TabletExecution.request(app)
        advance(260)
        admit()
        end(user = true)
        TabletExecution.select(app, false)
        TabletExecution.receiverStopped()
        advance(15_000)
        assertEquals(listOf(ServerAction.START, ServerAction.STOP), menu.actions)
        assertFalse(ServerControl.owned(app))
    }

    @Test fun staleMenuCompletionCannotStartTheTabletDuringPhoneMode() {
        ServerControl.enable(app)
        menu.defer = true
        TabletExecution.request(app)
        advance(260)
        val old = requireNotNull(menu.pending)
        assertEquals(TabletExecution.Stage.PREPARING, TabletExecution.stage.value)
        TabletExecution.select(app, false)
        old()
        advance(10_000)
        assertFalse(ServerControl.owned(app))
        assertNull(TabletExecution.command(app))
        assertFalse(TabletExecution.local(app))
    }

    @Test fun failedStopStaysPendingUntilItCanBeCheckedWithoutPolling() {
        ServerControl.enable(app)
        TabletExecution.request(app)
        advance(260)
        admit()
        menu.stopResult = ServerResult.LOCKED
        TabletExecution.reset()
        var completed = 0
        ServerControl.afterStop { completed++ }
        assertEquals(0, completed)
        advance(100_000)
        assertEquals(1, completed)
        assertEquals(2, menu.actions.size)
        assertTrue(ServerControl.owned(app))
        menu.stopResult = ServerResult.DONE
        ServerControl.resumed(app)
        ServerControl.resumed(app)
        advance(1_000)
        assertEquals(listOf(ServerAction.START, ServerAction.STOP, ServerAction.STOP), menu.actions)
        assertFalse(ServerControl.owned(app))
    }

    @Test fun cancellingAsTheMenuReturnsCannotStartTheReceiver() {
        ServerControl.enable(app)
        TabletExecution.request(app)
        assertTrue(ServerControl.owned(app))
        assertNull(TabletExecution.command(app))
        TabletExecution.reset()
        advance(2_500)
        assertEquals(listOf(ServerAction.START, ServerAction.STOP), menu.actions)
        assertNull(TabletExecution.command(app))
        assertEquals(TabletExecution.Stage.IDLE, TabletExecution.stage.value)
    }

    @Test fun accessRefusalLeavesTheManualPathAvailable() {
        ServerControl.enable(app)
        ServerControl.unbind(menu)
        TabletExecution.request(app)
        advance(260)
        val cmd = requireNotNull(TabletExecution.command(app))
        assertTrue(TabletExecution.admit(app, cmd))
        TabletExecution.failRequest(requireNotNull(TabletExecution.activeRequest()), LocalProblem.SERVER_OFF)
        assertEquals(LocalProblem.ACCESS, TabletExecution.problem)
        assertFalse(ServerControl.owned(app))
        assertTrue(menu.actions.isEmpty())
    }

    /** Socket APIs and the real AAP version exchange, with a deterministic simulated timeout. */
    private class QuietSocket : Socket() {
        val sent = ByteArrayOutputStream()
        val deadlines = mutableListOf<Int>()
        private val read = object : InputStream() {
            override fun read() = error("Unexpected single-byte read")
            override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                deadlines += soTimeout
                ShadowSystemClock.advanceBy(Duration.ofMillis(soTimeout.toLong() + 1))
                throw SocketTimeoutException()
            }
        }
        override fun getInetAddress(): InetAddress = InetAddress.getByName("127.0.0.1")
        override fun getPort() = 5277
        override fun isConnected() = !isClosed
        override fun getInputStream() = read
        override fun getOutputStream() = sent
    }

    @Test fun tcpAcceptedButNoVersionBytesTravelsThroughTheRealHandshakeAndTerminalSnapshot() {
        ServerControl.enable(app)
        TabletExecution.request(app)
        advance(260)
        admit()
        val socket = QuietSocket()
        runBlocking {
            comm.connect(socket, ConnectionPriorityPolicy.Tier.USER, restartEndpoint = "127.0.0.1" to 5277)
            assertTrue(comm.isLoopbackSession)
            comm.startHandshake()
            comm.awaitDisconnectComplete()
        }
        assertEquals(listOf(15_000), socket.deadlines)
        assertTrue(socket.sent.size() > 0)
        assertTrue(socket.isClosed)
        val state = comm.connectionState.value as CommManager.ConnectionState.Disconnected
        assertEquals("127.0.0.1" to 5277, state.silentServer)
        assertTrue(state.wasLoopbackSession)
        assertFalse(ConnectionIssues.standing(app).any { it.issue == ConnectionIssue.HEADUNIT_SERVER_NOT_ANSWERING })
        TabletExecution.observed(service, state)
        advance(3_400)
        assertNotNull(TabletExecution.command(app))
        assertEquals(listOf(ServerAction.START, ServerAction.RESTART), menu.actions)
    }
}
