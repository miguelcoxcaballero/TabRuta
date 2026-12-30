package com.andrerinas.openheadunit.tabruta

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.RouteInfo
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import java.net.InetAddress

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 36], application = android.app.Application::class)
class PhoneServerTest {
    private val manager = mock<ConnectivityManager>()
    private val phone = "192.168.46.1"

    private fun route(id: Int, router: String?, wifi: Boolean = true, vpn: Boolean = false): Network {
        val net = ShadowNetwork.newInstance(id)
        val caps = mock<NetworkCapabilities>()
        val properties = mock<LinkProperties>()
        whenever(manager.getNetworkCapabilities(net)).thenReturn(caps)
        whenever(manager.getLinkProperties(net)).thenReturn(properties)
        whenever(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)).thenReturn(wifi)
        whenever(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)).thenReturn(!vpn)
        val route = mock<RouteInfo>()
        whenever(route.isDefaultRoute).thenReturn(router != null)
        whenever(route.hasGateway()).thenReturn(router != null)
        whenever(route.gateway).thenReturn(router?.let(InetAddress::getByName))
        whenever(properties.routes).thenReturn(listOf(route))
        return net
    }

    @Test fun lteDefaultAndP2pWithNoGatewayDoNotHideThePhoneHotspot() {
        val mobile = route(101, "10.0.0.1", wifi = false)
        val direct = route(102, null)
        val tethered = route(103, phone)
        whenever(manager.allNetworks).thenReturn(arrayOf(mobile, direct, tethered))
        whenever(manager.activeNetwork).thenReturn(mobile)
        assertEquals(phone, PhoneServer.gateway(manager))
        assertEquals(tethered, PhoneServer.networkFor(manager, phone))
        assertNull(PhoneServer.networkFor(manager, "127.0.0.1"))
        assertNull(PhoneServer.networkFor(manager, "host.invalid"))
    }

    @Test fun ambiguousPrivateRoutesFailClosedUnlessWifiIsSelected() {
        val a = route(101, "192.168.64.1")
        val b = route(102, phone)
        whenever(manager.allNetworks).thenReturn(arrayOf(a, b))
        assertNull(PhoneServer.gateway(manager))
        assertEquals(b, PhoneServer.networkFor(manager, phone))
        whenever(manager.activeNetwork).thenReturn(b)
        assertEquals(phone, PhoneServer.gateway(manager))
    }

    @Test fun neitherVpnNorCellularNorPublicGatewaysAreSelectedForTethering() {
        val vpn = route(102, phone, vpn = true)
        val mobile = route(103, phone, wifi = false)
        val public = route(104, "203.0.113.1")
        whenever(manager.allNetworks).thenReturn(arrayOf(vpn, mobile, public))
        assertNull(PhoneServer.gateway(manager))
        assertNull(PhoneServer.networkFor(manager, phone))
    }
}
