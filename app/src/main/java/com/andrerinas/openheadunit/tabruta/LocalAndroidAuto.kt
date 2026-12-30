package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.ConnectionAdmission
import com.andrerinas.openheadunit.connection.ConnectionPriorityPolicy
import com.andrerinas.openheadunit.connection.self.SelfLauncherServices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Android Auto owns the local server. There is no public API to start it in TabRuta's
 * process. Only connect to the documented local endpoint during an admitted request.
 * Never consume the server's single connection with a disposable availability probe.
 */
internal object LocalAndroidAuto {
    private const val PORT = 5277
    private val loopback = listOf(
        InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)),
        InetAddress.getByAddress(ByteArray(16).apply { this[15] = 1 })
    )
    private val retryDelays = longArrayOf(0, 250, 550, 1000, 1700)

    suspend fun connect(services: SelfLauncherServices, comm: CommManager): Boolean {
        val service = services.aap
        val token = TabletExecution.activeRequest() ?: throw CancellationException("Local launch retired")
        suspend fun checkOwner() {
            services.ensureLaunchAllowed()
            if (!TabletExecution.current(token) || service.isStopping || !TabletExecution.local(service) ||
                ChargeToConnect.blocked(service)) throw CancellationException("Local launch retired")
        }
        // A rapid manual reconnect can arrive during the old receiver's ByeBye.
        // Wait before Socket.connect(), not just before publishing the new socket.
        comm.awaitDisconnectComplete()
        checkOwner()
        var refused = false
        var timedOut = false
        for (pause in retryDelays) {
            if (pause > 0) delay(pause)
            for (address in loopback) {
                checkOwner()
                if (comm.isConnected) return comm.isLoopbackSession
                val socket = Socket()
                var handedOff = false
                try {
                    withContext(Dispatchers.IO) {
                        socket.connect(InetSocketAddress(address, PORT), 550)
                    }
                    checkOwner()
                    TabletExecution.serverAccepted(token)
                    val admission = ConnectionAdmission { publish ->
                        TabletExecution.publishIfCurrent(token, publish)
                    }
                    comm.connect(socket, ConnectionPriorityPolicy.Tier.USER,
                        restartEndpoint = requireNotNull(address.hostAddress) to PORT,
                        expectedState = services.settingsRestart, admission = admission)
                    handedOff = true
                    return comm.isConnected && comm.isLoopbackSession
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: SecurityException) {
                    checkOwner()
                    TabletExecution.failRequest(token, LocalProblem.BLOCKED)
                    return false
                } catch (e: IOException) {
                    checkOwner()
                    if (socket.isConnected) {
                        // Once a peer answered, never overwrite its handshake with another dial.
                        TabletExecution.failRequest(token, LocalProblem.SESSION)
                        return false
                    }
                    if (e is ConnectException) refused = true
                    if (e is SocketTimeoutException) timedOut = true
                } finally {
                    if (!handedOff) runCatching { socket.close() }
                }
            }
        }
        checkOwner()
        TabletExecution.failRequest(token, when {
            timedOut -> LocalProblem.NO_RESPONSE
            refused -> LocalProblem.SERVER_OFF
            else -> LocalProblem.UNREACHABLE
        })
        return false
    }
}

internal enum class LocalProblem(val title: String, val explanation: String) {
    APP("Configura Android Auto", "Comprueba la instalación de Google y acepta la configuración inicial de TabRuta."),
    RECEIVER("No se pudo iniciar el receptor", "Abre TabRuta con la tablet desbloqueada y vuelve a conectar."),
    SERVER_OFF("El servidor de Google no está activo",
        "Actívalo en los ajustes de Android Auto o usa el móvil."),
    BLOCKED("Android bloqueó el acceso local",
        "Usa Android Auto desde el móvil."),
    NO_RESPONSE("Android Auto tardó demasiado",
        "No se pudo abrir la conexión en esta tablet."),
    SILENT("Android Auto no inició la proyección",
        "El servidor de esta tablet aceptó la conexión dos veces, pero no respondió. Revisa los ajustes de Android Auto."),
    MENU("Revisa el menú de Android Auto",
        "Activa las opciones de desarrollador en esta tablet y comprueba que aparece «Iniciar servidor»."),
    ACCESS("Falta el permiso de Accesibilidad",
        "Activa «TabRuta · Servidor de Android Auto» en esta tablet o inicia el servidor a mano."),
    LOCKED("Desbloquea la tablet",
        "TabRuta necesita ver el menú de Android Auto para gestionar el servidor."),
    UNREACHABLE("Conexión local no disponible",
        "Puedes usar la proyección desde el móvil."),
    SESSION("No se completó la proyección local",
        "Comprueba que se puedan añadir coches y que la tablet permita la proyección."),
    ROLE("Faltan permisos de proyección",
        "Esta tablet puede requerir Android Auto de fábrica. Puedes usar el móvil.")
}
