package com.andrerinas.openheadunit.tabruta

import android.os.Handler
import android.os.Looper
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.connection.wifi.modes.WifiLauncherNative
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy
import com.andrerinas.openheadunit.utils.ConnectionIssue
import com.andrerinas.openheadunit.utils.ConnectionIssues
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicLong

/**
 * No empty or redacted address ever reaches Android Auto. A resolution belongs to one
 * incarnation of one group only, even when Android reuses its name after a restart.
 */
internal class TabletNetworkGate(private val owner: WifiLauncherNative) {
    private val service get() = owner.manager.service
    private val epoch = AtomicLong()
    private val ui = Handler(Looper.getMainLooper())
    private var lookup: Job? = null
    private var key: Pair<Long, String>? = null
    private var resolved: String? = null

    fun invalidate() {
        val token = epoch.incrementAndGet()
        ui.post {
            if (key?.first?.let { it < token } == true) {
                lookup?.cancel()
                lookup = null
                resolved = null
                key = null
            }
        }
    }

    private fun current(group: Pair<Long, String>) = epoch.get() == group.first &&
        owner.manager.active === owner && App.provide(service).settings.showsWifi()

    fun offer(ssid: String, address: String, publish: (String) -> Unit) {
        val group = epoch.get() to ssid
        ui.post {
            if (!current(group) || ssid.isBlank()) return@post
            if (key != group) {
                lookup?.cancel()
                lookup = null
                resolved = null
                key = group
            }
            val valid = WirelessPolicy.address(address) ?: resolved
            if (valid != null) {
                lookup?.cancel()
                lookup = null
                resolved = valid
                ConnectionIssues.clear(service, ConnectionIssue.BSSID_UNAVAILABLE)
                publish(valid)
                return@post
            }
            if (lookup?.isActive == true || App.provide(service).commManager.isConnected) return@post
            owner.handshakeManager?.invalidateCredentials()
            WirelessSession.checking(owner)
            lookup = service.serviceScope.launch {
                val refresh = launch {
                    delay(1_250)
                    if (current(group) && key == group) owner.triggerWifiDirectRefresh()
                    delay(2_200)
                    if (current(group) && key == group) owner.triggerWifiDirectRefresh()
                }
                val assisted = if (owner.strategy == NativeStrategy.WIFI_DIRECT)
                    WirelessSession.assistance(owner, ssid) else null
                val matched = if (assisted != null) {
                    PhoneRelay.awaitAddress(service, assisted, ssid)
                } else {
                    val started = android.os.SystemClock.elapsedRealtime()
                    val found = OwnWifiAddress.find(service, ssid, 6_000)
                    if (found == null) delay((5_000 - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(0))
                    found
                }
                refresh.cancel()
                if (!isActive || !current(group) || key != group || App.provide(service).commManager.isConnected)
                    return@launch
                val answer = WirelessPolicy.address(matched)
                if (answer != null) {
                    resolved = answer
                    ConnectionIssues.clear(service, ConnectionIssue.BSSID_UNAVAILABLE)
                    publish(answer)
                } else {
                    val issue = if (owner.strategy == NativeStrategy.HOTSPOT)
                        ConnectionIssue.LOCAL_HOTSPOT_FAILED else ConnectionIssue.BSSID_UNAVAILABLE
                    ConnectionIssues.raise(service, issue)
                    WirelessSession.issue(owner, issue)
                }
            }
        }
    }
}
