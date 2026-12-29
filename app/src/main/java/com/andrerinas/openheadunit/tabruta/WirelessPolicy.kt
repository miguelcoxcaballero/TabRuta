package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.connection.wifi.MacAddressPolicy
import com.andrerinas.openheadunit.connection.wifi.direct.StoredP2pIdentity
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy
import com.andrerinas.openheadunit.utils.ConnectionIssue
import java.security.SecureRandom

internal enum class LinkStep {
    IDLE, STARTING, CHECKING, SWITCHING, WAITING, CALLS_HINT, HANDS_FREE, ANSWERED, SENDING,
    JOINING, ASSOCIATED, RECOVERING, SECURING, ASSISTING, FAILED
}

internal data class LinkState(
    val phone: PhoneItem? = null,
    val step: LinkStep = LinkStep.IDLE,
    val route: NativeStrategy = NativeStrategy.WIFI_DIRECT,
    val detail: String = "",
    val offerAssist: Boolean = false,
    val checkPairing: Boolean = false,
    val startedAt: Long = -1L
)

internal object WirelessPolicy {
    val directFailures = setOf(
        ConnectionIssue.BSSID_UNAVAILABLE, ConnectionIssue.WIFI_DIRECT_GROUP_REFUSED,
        ConnectionIssue.WIFI_DIRECT_STACK_STUCK, ConnectionIssue.WIFI_DIRECT_STACK_CYCLED,
        ConnectionIssue.WIFI_DIRECT_RESTARTS_UNIT
    )
    val localFailures = setOf(
        ConnectionIssue.LOCAL_HOTSPOT_FAILED, ConnectionIssue.HOTSPOT_NOT_RUNNING,
        ConnectionIssue.HOTSPOT_CONFIG_UNREADABLE
    )
    val handled = directFailures + localFailures

    /** A saved phone is a single, previously projected device still bonded to this tablet.
     * The engine owns Bluetooth wake and honours a cancellation by the user or the phone.
     */
    fun autoTarget(
        working: String?, chosen: String?, onlyListed: Boolean, listed: List<String>,
        bonded: Set<String>, wirelessArmed: Boolean, permitted: Boolean, busy: Boolean, paused: Boolean
    ): String? {
        if (!wirelessArmed || !permitted || busy || paused || !onlyListed) return null
        val target = working?.takeIf { it.isNotBlank() } ?: return null
        if (!target.equals(chosen, true) || !target.equals(listed.singleOrNull(), true)) return null
        return bonded.singleOrNull { it.equals(target, true) }
    }

    /** Never bounce between transports, never move an active phone, never turn on tethering. */
    fun routes(
        hasDirect: Boolean, preferred: NativeStrategy?, earlierDirectFailure: Boolean, assisted: Boolean
    ): List<NativeStrategy> = when {
        assisted -> if (hasDirect) listOf(NativeStrategy.WIFI_DIRECT) else emptyList()
        !hasDirect -> listOf(NativeStrategy.HOTSPOT)
        preferred == NativeStrategy.HOTSPOT || (earlierDirectFailure && preferred == null) ->
            listOf(NativeStrategy.HOTSPOT, NativeStrategy.WIFI_DIRECT)
        else -> listOf(NativeStrategy.WIFI_DIRECT, NativeStrategy.HOTSPOT)
    }

    fun next(
        plan: List<NativeStrategy>, index: Int, failure: ConnectionIssue, joining: Boolean, live: Boolean
    ): Int? {
        if (joining || live || index !in plan.indices) return null
        val applicable = if (plan[index] == NativeStrategy.HOTSPOT) localFailures else directFailures
        return (index + 1).takeIf { failure in applicable && it in plan.indices }
    }

    /** Android masks its own address on some firmware. Never substitute Bluetooth or the router. */
    fun address(raw: String?): String? = MacAddressPolicy.parse(raw)?.takeIf {
        it.take(2).toInt(16) and 1 == 0
    }

    private val pattern = Regex("DIRECT-[A-Z0-9]{2}-TabRuta[0-9A-F]{6}")
    fun ours(name: String): Boolean = pattern.matches(name)

    fun identity(random: SecureRandom = SecureRandom()): StoredP2pIdentity {
        fun draw(chars: String, n: Int) = buildString {
            repeat(n) { append(chars[random.nextInt(chars.length)]) }
        }
        val alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val id = draw(alpha, 2)
        val suffix = draw("0123456789ABCDEF", 6)
        return StoredP2pIdentity("DIRECT-$id-TabRuta$suffix", draw(alpha + "abcdefghijklmnopqrstuvwxyz", 20))
    }

    data class Beacon(val name: String, val bssid: String?, val elapsedUs: Long, val secured: Boolean)

    /** One exact, fresh, protected TabRuta group. Never guess based on name prefix or signal. */
    fun match(name: String, afterUs: Long, nowUs: Long, beacons: Sequence<Beacon>): String? {
        if (!ours(name) || afterUs < 0 || nowUs < afterUs) return null
        return beacons.filter { it.name == name && it.secured && it.elapsedUs in afterUs..nowUs }
            .mapNotNull { address(it.bssid) }.distinct().take(2).toList().singleOrNull()
    }
}
