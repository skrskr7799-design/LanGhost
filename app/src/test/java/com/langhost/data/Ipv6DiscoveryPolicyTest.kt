package com.langhost.data

import com.langhost.data.model.DiscoverySourceStatus
import com.langhost.data.model.Ipv6Prefix
import com.langhost.data.model.ProtocolEvidence
import com.langhost.data.model.ProtocolEvidenceSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Ipv6DiscoveryPolicyTest {
    @Test fun prefixMatchUsesBitsNotText() {
        val prefix = Ipv6Prefix("fd12:3456:789a::1", 65)
        assertTrue(ipv6PrefixMatches(parseIpv6Literal("fd12:3456:789a::123")!!, prefix))
        assertFalse(ipv6PrefixMatches(parseIpv6Literal("fd12:3456:789a:0:8000::1")!!, prefix))
        assertFalse(ipv6PrefixMatches(parseIpv6Literal("fd12:3456:789a::123")!!, prefix.copy(prefixLength = 0)))
    }

    @Test fun excludesOtherInterfacesLocalGatewayAndExternalAddresses() {
        val summary = collectIpv6Observations(
            listOf(Ipv6Prefix("fe80::1%wlan0", 64), Ipv6Prefix("fd12::1", 64)),
            listOf("fe80::2%wlan0"), "wlan0",
            DiscoverySourceResult(setOf("fe80::1%wlan0", "fe80::2%wlan0", "fe80::3%eth0",
                "fe80::4%wlan0", "fd12::5", "2001:db8::1", "::1", "ff02::1", "example.org"),
                DiscoverySourceStatus.RESPONDED)
        )
        assertEquals(2, summary.advertisedEndpoints.size)
        assertTrue(summary.advertisedEndpoints.any { it.address.endsWith("%wlan0") })
        assertEquals(DiscoverySourceStatus.RESPONDED, summary.status)
    }

    @Test fun aliasesAreDeduplicatedAndMetadataPreserved() {
        val raw = "fd12::5"
        val evidence = ProtocolEvidence(source = ProtocolEvidenceSource.DNS_SD, serviceName = "printer")
        val summary = collectIpv6Observations(listOf(Ipv6Prefix("fd12::1", 64)), emptyList(), "wlan0",
            DiscoverySourceResult(setOf(raw, "fd12:0:0:0:0:0:0:5"), DiscoverySourceStatus.RESPONDED, mapOf(raw to listOf(evidence))))
        assertEquals(1, summary.advertisedEndpoints.size)
        assertEquals(listOf(evidence), summary.advertisedEndpoints.single().protocolEvidence)
    }

    @Test fun ipv6OnlyDiscoveryNeverEnumeratesIpv4() = runBlocking {
        val result = NetworkDiscoveryEngine({ _, _ -> error("no IPv4 probes") }, {}).discover(
            "0.0.0.0", "0.0.0.0", "0.0.0.0", emptyMap(), "scope", 150, 32, 2,
            discoverNsdServiceIps = { DiscoverySourceResult(setOf("fd12::5"), DiscoverySourceStatus.RESPONDED) },
            ipv6Prefixes = listOf(Ipv6Prefix("fd12::1", 64)), interfaceName = "wlan0"
        )
        assertTrue(result.ips.isEmpty())
        assertEquals(0, result.coverage.plannedAddresses)
        assertEquals(DiscoverySourceStatus.NOT_RUN, result.coverage.tcpStatus)
        assertEquals(1, result.coverage.ipv6.advertisedEndpoints.size)
    }

    @Test fun missingInterfaceNeverCreatesScopedObservation() {
        val summary = collectIpv6Observations(listOf(Ipv6Prefix("fe80::1", 64)), emptyList(), "",
            DiscoverySourceResult(setOf("fe80::2"), DiscoverySourceStatus.RESPONDED))
        assertTrue(summary.advertisedEndpoints.isEmpty())
    }

    @Test fun masksIpv6AndZoneWithoutExposingEmbeddedAddress() {
        assertEquals("••••:••••", PrivacyFormatter.ip("fe80::1%wlan0", true))
        assertEquals("••••:••••", PrivacyFormatter.ip("::ffff:192.168.1.1", true))
        assertEquals("fe80::1%wlan0", PrivacyFormatter.ip("fe80::1%wlan0", false))
    }

    @Test fun verificationIsBoundedAndDoesNotInventTargets() = runBlocking {
        val endpoints = (1..70).map { com.langhost.data.model.Ipv6EndpointObservation("fd12::${it.toString(16)}") }
        val summary = com.langhost.data.model.Ipv6DiscoverySummary(endpoints, DiscoverySourceStatus.RESPONDED)
        val visited = mutableSetOf<String>()
        val checked = verifyIpv6Observations(summary, maxTargets = 100, maxConcurrency = 1) {
            visited.add(it)
            HostProbeOutcome.RESPONDED
        }
        assertEquals(64, visited.size)
        assertEquals(64, checked.advertisedEndpoints.count { it.tcpCheck == com.langhost.data.model.Ipv6TcpCheck.RESPONDED })
        assertEquals(6, checked.advertisedEndpoints.count { it.tcpCheck == com.langhost.data.model.Ipv6TcpCheck.NOT_RUN })
        assertEquals(endpoints.map { it.address }, checked.advertisedEndpoints.map { it.address })
    }

    @Test fun linkLocalRequiresExactScopeAndValidInterfaceIndex() {
        assertNull(scopedIpv6Target("fe80::5", "wlan0", 3))
        assertNull(scopedIpv6Target("fe80::5%eth0", "wlan0", 3))
        assertNull(scopedIpv6Target("fe80::5%wlan0", "wlan0", -1))
        assertEquals(3, scopedIpv6Target("fe80::5%wlan0", "wlan0", 3)?.scopeId)
        assertNotNull(scopedIpv6Target("fd12::5", "wlan0", 3))
        assertNull(scopedIpv6Target("example.org", "wlan0", 3))
    }

    @Test fun verificationPreservesTimeoutAndUnavailableWithoutMarkingOffline() = runBlocking {
        val endpoints = listOf("fd12::5", "fd12::6").map { com.langhost.data.model.Ipv6EndpointObservation(it) }
        val result = verifyIpv6Observations(com.langhost.data.model.Ipv6DiscoverySummary(endpoints)) {
            if (it.endsWith("5")) HostProbeOutcome.NO_RESPONSE else HostProbeOutcome.UNAVAILABLE
        }
        assertEquals(com.langhost.data.model.Ipv6TcpCheck.NO_RESPONSE, result.advertisedEndpoints[0].tcpCheck)
        assertEquals(com.langhost.data.model.Ipv6TcpCheck.UNAVAILABLE, result.advertisedEndpoints[1].tcpCheck)
    }
}
