package com.andrerinas.openheadunit.tabruta

import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.DriverCandidatePolicy as Driver
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeStrategy.*
import com.andrerinas.openheadunit.utils.ConnectionIssue.*
import org.junit.Assert.*
import org.junit.Test
import java.io.*

class WirelessTest {
    private val s24 = PhoneItem("6A:1E:02:AA:BB:01", "Galaxy S24 Ultra", false, Driver.MAJOR_PHONE, 0x020c, 3,
        listOf(Driver.A2DP_SINK_UUID, Driver.HFP_AG_UUID))
    private val speaker = PhoneItem("6A:1E:02:AA:BB:02", "Altavoz", true, Driver.MAJOR_AUDIO_VIDEO,
        Driver.AV_LOUDSPEAKER, 3, listOf(Driver.A2DP_SINK_UUID))
    private val unknown = PhoneItem("6A:1E:02:AA:BB:03", "Miguel", true)
    private val group = "DIRECT-H3-TabRutaE056A9"
    private val address = "52:37:05:1A:E0:75"

    @Test fun bluetoothDiscoveryListsPhonesInsteadOfAudioEndpoints() {
        val audio = listOf(speaker, speaker.copy(name = "Galaxy Buds3"), unknown.copy(name = "Galaxy Watch7"),
            unknown.copy(name = "AirPods Pro"), unknown.copy(name = "Galaxy Tab S8"),
            unknown.copy(name = "Galaxy S24 Ultra", type = Driver.DEVICE_TYPE_LE))
        for (d in audio) {
            assertFalse(PhonePickerPolicy.isPhone(d))
            assertFalse(PhonePickerPolicy.unspecified(d))
        }
        assertTrue(PhonePickerPolicy.isPhone(unknown.copy(name = "Galaxy S24 Ultra de Miguel")))
        assertTrue(PhonePickerPolicy.isPhone(unknown.copy(name = "SM-S928B")))
        assertTrue(PhonePickerPolicy.isPhone(unknown.copy(services = listOf(Driver.HFP_AG_UUID))))
        assertTrue(PhonePickerPolicy.isPhone(s24.copy(services = listOf(Driver.A2DP_SINK_UUID))))
        val saved = listOf(speaker, unknown)
        assertEquals(listOf(s24), PhonePickerPolicy.phones(saved, listOf(s24), null))
        assertEquals(listOf(unknown), PhonePickerPolicy.phones(saved, listOf(s24), null, true))
    }

    @Test fun mergeKeepsPairingAndPrioritizesLastChoice() {
        val paired = s24.copy(name = "", major = null, bonded = true, address = s24.address.lowercase())
        val other = unknown.copy(name = "Galaxy A55")
        val merged = PhonePickerPolicy.phones(listOf(other, paired), listOf(s24), s24.address)
        assertEquals(2, merged.size)
        assertTrue(merged[0].bonded)
        assertEquals(s24.name, merged[0].name)
        assertEquals(Driver.MAJOR_PHONE, merged[0].major)
    }

    @Test fun onlyAnActualBondWithTheChosenPhoneMayAdvance() {
        val bonded = s24.copy(bonded = true)
        val old = setOf(speaker.address)
        assertFalse(PhonePickerPolicy.mayContinue(s24.address, s24, old, false))
        assertFalse(PhonePickerPolicy.mayContinue(s24.address, speaker, old, true))
        assertFalse(PhonePickerPolicy.mayContinue(null, bonded, old, false))
        assertFalse(PhonePickerPolicy.mayContinue(null, bonded, old + s24.address, true))
        assertFalse(PhonePickerPolicy.mayContinue(null, speaker, emptySet(), true))
        assertTrue(PhonePickerPolicy.mayContinue(s24.address, bonded, old, false))
        assertTrue(PhonePickerPolicy.mayContinue(null, bonded, old, true))
    }

    @Test fun everyPlanIsBoundedAndNeverInterruptsProjection() {
        val plan = WirelessPolicy.routes(true, null, false, false)
        val retry = WirelessPolicy.routes(true, null, true, false)
        assertEquals(listOf(WIFI_DIRECT, HOTSPOT), plan)
        assertEquals(listOf(HOTSPOT, WIFI_DIRECT), retry)
        assertEquals(plan, WirelessPolicy.routes(true, WIFI_DIRECT, true, false))
        assertEquals(retry, WirelessPolicy.routes(true, HOTSPOT, false, false))
        assertEquals(listOf(HOTSPOT), WirelessPolicy.routes(false, null, false, false))
        assertEquals(listOf(WIFI_DIRECT), WirelessPolicy.routes(true, null, true, true))
        assertTrue(WirelessPolicy.routes(false, null, true, true).isEmpty())
        assertEquals(1, WirelessPolicy.next(plan, 0, BSSID_UNAVAILABLE, false, false))
        assertEquals(1, WirelessPolicy.next(retry, 0, LOCAL_HOTSPOT_FAILED, false, false))
        assertNull(WirelessPolicy.next(plan, 0, LOCAL_HOTSPOT_FAILED, false, false))
        assertNull(WirelessPolicy.next(retry, 0, BSSID_UNAVAILABLE, false, false))
        for (failure in WirelessPolicy.handled) {
            for (p in listOf(plan, retry)) {
                assertNull(WirelessPolicy.next(p, 0, failure, true, false))
                assertNull(WirelessPolicy.next(p, 0, failure, false, true))
                assertNull(WirelessPolicy.next(p, 1, failure, false, false))
            }
        }
    }

    @Test fun onlyExactFreshAndProtectedNetworkIsAcceptedOnOneUi() {
        val ok = WirelessPolicy.Beacon(group, address, 1500, true)
        fun match(vararg data: WirelessPolicy.Beacon) = WirelessPolicy.match(group, 1000, 2000, data.asSequence())
        assertEquals(address, match(ok, ok.copy(bssid = address.lowercase())))
        assertNull(match(ok.copy(name = group + "a")))
        assertNull(match(ok.copy(elapsedUs = 999)))
        assertNull(match(ok.copy(elapsedUs = 2001)))
        assertNull(match(ok.copy(secured = false)))
        assertNull(match(ok, ok.copy(bssid = s24.address)))
        assertNull(WirelessPolicy.match("Casa", 1000, 2000, sequenceOf(ok.copy(name = "Casa"))))
        for (bad in listOf(null, "02:00:00:00:00:00", "00:00:00:00:00:00", "FF:FF:FF:FF:FF:FF",
                "01:AE:11:33:44:55", "invalid", "192.168.49.1")) {
            assertNull(match(ok.copy(bssid = bad)))
        }
    }

    private fun message(send: (DataOutputStream) -> Unit): DataInputStream {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use(send)
        return DataInputStream(ByteArrayInputStream(bytes.toByteArray()))
    }

    @Test fun pairedHelperCanReturnOnlyTheAddressOfTheRequestedTabRutaGroup() {
        val id = WirelessPolicy.identity()
        assertTrue(WirelessPolicy.ours(id.networkName))
        assertTrue(id.passphrase.length >= 16)
        val req = message { PhoneRelay.request(it, id.networkName) }
        assertEquals(id.networkName, PhoneRelay.readRequest(req))
        assertEquals(0, req.available())
        fun reply(name: String, raw: String?) = message { PhoneRelay.respond(it, name, raw) }
        val response = reply(group, address.lowercase())
        assertEquals(address, PhoneRelay.readResponse(response, group))
        assertEquals(0, response.available())
        assertNull(PhoneRelay.readResponse(reply(group, address), "DIRECT-HA-TabRuta555555"))
        assertNull(PhoneRelay.readResponse(reply(group, "02:00:00:00:00:00"), group))
        assertNull(PhoneRelay.readResponse(reply(group, null), group))
        assertNull(PhoneRelay.readRequest(message { it.writeInt(7) }))
        assertThrows(IllegalArgumentException::class.java) { message { PhoneRelay.request(it, "Hotel") } }
    }

    @Test fun automaticReturnRequiresTheSingleProvenBondAndRespectsStopOrUsb() {
        val target = s24.address
        fun pick(working: String? = target, selected: String? = target, restrict: Boolean = true,
                 listed: List<String> = listOf(target), bonds: Set<String> = setOf(target, speaker.address),
                 armed: Boolean = true, permitted: Boolean = true, busy: Boolean = false, paused: Boolean = false) =
            WirelessPolicy.autoTarget(working, selected, restrict, listed, bonds, armed, permitted, busy, paused)
        assertEquals(target, pick())
        assertNull(pick(working = null))
        assertNull(pick(selected = speaker.address))
        assertNull(pick(restrict = false))
        assertNull(pick(listed = listOf(target, speaker.address)))
        assertNull(pick(bonds = setOf(speaker.address)))
        assertNull(pick(armed = false))
        assertNull(pick(permitted = false))
        assertNull(pick(busy = true))
        assertNull(pick(paused = true))
    }
}
