package com.langhost.data

import com.langhost.data.model.*
import org.junit.Assert.*
import org.junit.Test

class HistoryPolicyTest {
    private val network = NetworkInfo(ssid = "Home", bssid = "00:11:22:33:44:55", ipAddress = "192.168.1.2",
        gateway = "192.168.1.1", netmask = "255.255.255.0", isConnected = true, transport = NetworkTransport.WIFI)
    private val scope = trustedHistoryScope(network)!!
    private fun device(ip: String, mac: String = "", seen: Long = 100L, confirmed: Long = 100L) =
        Device(ip = ip, mac = mac, networkScope = scope, networkBssid = network.bssid, lastSeen = seen, lastConfirmedOnline = confirmed)
    private fun batch(devices: List<Device>, coverage: ScanCoverage = ScanCoverage(networkScope = scope)) =
        historyBatch(network, coverage, devices, 100, 90, 110)!!

    @Test fun untrustedNetworkDoesNotPersist() {
        assertNull(trustedHistoryScope(network.copy(bssid = "02:00:00:00:00:00")))
        assertNull(trustedHistoryScope(network.copy(transport = NetworkTransport.ETHERNET)))
        assertNull(trustedHistoryScope(network.copy(transport = NetworkTransport.VPN)))
    }

    @Test fun addressChangeKeepsScopedMacIdentityButIpReuseDoesNot() {
        val a = device("192.168.1.4", "00:11:22:33:44:66")
        assertEquals(archivedIdentity(a), archivedIdentity(a.copy(ip = "192.168.1.9")))
        assertNotEquals(archivedIdentity(a), archivedIdentity(a.copy(mac = "00:11:22:33:44:77")))
        assertNull(archivedIdentity(a.copy(mac = "")))
        assertNotEquals(archivedIdentity(a), archivedIdentity(a.copy(networkScope = "another")))
    }

    @Test fun freshObservationsOnlyAndConflictingIdentityIsProvisional() {
        val rows = batch(listOf(device("192.168.1.4", "00:11:22:33:44:66"),
            device("192.168.1.4", "00:11:22:33:44:77"), device("192.168.1.9", seen = 99),
            device("192.168.1.5", confirmed = 90), device("192.168.1.6").copy(networkScope = "other"))).endpoints
        assertEquals(2, rows.size)
        assertNull(rows.first { it.address.endsWith(".4") }.identityId)
        assertFalse(rows.first { it.address.endsWith(".5") }.confirmed)
    }

    @Test fun ipv6RemainsAnIndependentObservation() {
        val coverage = ScanCoverage(networkScope = scope, ipv6 = Ipv6DiscoverySummary(
            listOf(Ipv6EndpointObservation("fd12::5", tcpCheck = Ipv6TcpCheck.RESPONDED))))
        val rows = batch(listOf(device("192.168.1.4", "00:11:22:33:44:66")), coverage).endpoints
        assertEquals(2, rows.size)
        assertNull(rows.single { it.family == 6 }.identityId)
        assertTrue(rows.single { it.family == 6 }.confirmed)
    }

    @Test fun capLimitsEndpointRows() {
        val devices = (0..2100).map { device("10.0.${it / 256}.${it % 256}") }
        val result = batch(devices)
        assertEquals(MAX_HISTORY_ENDPOINTS, result.endpoints.size)
        assertTrue(result.truncated)
    }
}
