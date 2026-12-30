package com.andrerinas.openheadunit.tabruta

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.InetAddresses
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.ConnectionPriorityPolicy
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.Inet4Address

/** Only the optional, user-selected phone server. Native wireless never needs port 5277. */
internal object PhoneServer {
    enum class Status { IDLE, RETRYING, SILENT }
    private val mutable = MutableStateFlow(Status.IDLE)
    val status = mutable.asStateFlow()
    private var retry: Job? = null
    private var retried: Pair<String, Int>? = null

    // A Wi-Fi hotspot without Internet can coexist with the LTE default route or a
    // P2P network. Only consider directly connected Wi-Fi routes to the selected phone.
    @Suppress("DEPRECATION")
    private fun wifi(cm: ConnectivityManager) = cm.allNetworks.filter {
        val caps = cm.getNetworkCapabilities(it)
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
    }

    fun gateway(cm: ConnectivityManager): String? {
        val choices = wifi(cm).mapNotNull { net ->
            val router = cm.getLinkProperties(net)?.routes.orEmpty()
                .filter { it.isDefaultRoute }.mapNotNull { it.gateway as? Inet4Address }
                .filter { it.isSiteLocalAddress }.distinct().singleOrNull() ?: return@mapNotNull null
            net to router.hostAddress
        }
        return (choices.firstOrNull { it.first == cm.activeNetwork } ?: choices.singleOrNull())?.second
    }

    fun networkFor(cm: ConnectivityManager, ip: String): Network? {
        if (!InetAddresses.isNumericAddress(ip)) return null
        val peer = InetAddresses.parseNumericAddress(ip)
        if (peer.isLoopbackAddress || peer.isAnyLocalAddress || peer.isMulticastAddress) return null
        val ranked = wifi(cm).mapNotNull { net ->
            val properties = cm.getLinkProperties(net) ?: return@mapNotNull null
            val rank = properties.routes.maxOfOrNull {
                when {
                    it.gateway == peer -> 256
                    !it.hasGateway() && !it.isDefaultRoute && it.matches(peer) -> it.destination.prefixLength
                    else -> 0
                }
            } ?: 0
            if (rank > 0) net to rank else null
        }
        val best = ranked.maxOfOrNull { it.second } ?: return null
        val peers = ranked.filter { it.second == best }.map { it.first }
        return peers.singleOrNull() ?: cm.activeNetwork?.takeIf { it in peers }
    }

    fun cancel() {
        retry?.cancel()
        retry = null
        retried = null
        mutable.value = Status.IDLE
    }

    private fun manual(service: AapService): Boolean {
        val s = App.provide(service).settings
        return s.showsWifi() && s.wifiConnectionMode == WifiLauncherMode.MANUAL &&
            !ChargeToConnect.blocked(service) && !service.isStopping
    }

    fun observed(service: AapService, state: CommManager.ConnectionState) {
        if (!manual(service) || state is CommManager.ConnectionState.HandshakeComplete ||
            state is CommManager.ConnectionState.TransportStarted) return cancel()
        if (state is CommManager.ConnectionState.Connecting && retried == null) return cancel()
        if (state !is CommManager.ConnectionState.Disconnected) return
        val target = state.silentServer
        if (state.isUserExit || state.wasLoopbackSession) return cancel()
        if (target == null) {
            if (retried != null) failed() else cancel()
            return
        }
        val cm = service.getSystemService(ConnectivityManager::class.java)
        val net = cm?.let { runCatching { networkFor(it, target.first) }.getOrNull() }
        if (retried != null || net == null || !App.hasStartedActivity) return failed()
        val comm = App.provide(service).commManager
        retried = target
        mutable.value = Status.RETRYING
        retry = service.serviceScope.launch {
            comm.awaitDisconnectComplete()
            delay(3_000)
            if (AapService.instance !== service || !manual(service) || !App.hasStartedActivity ||
                comm.connectionState.value !== state || comm.isBusy ||
                runCatching { networkFor(cm, target.first) }.getOrNull() != net) {
                retried = null
                mutable.value = Status.IDLE
                return@launch
            }
            comm.connect(target.first, target.second, ConnectionPriorityPolicy.Tier.USER)
            if (comm.connectionState.value === state) failed()
        }
    }

    private fun failed() {
        retried = null
        mutable.value = Status.SILENT
        ChargeLaunch.needsHelp()
    }
}
