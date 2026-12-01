package com.langhost.data

import com.langhost.data.model.Device
import com.langhost.data.model.DeviceType
import com.langhost.data.model.DiscoveryEvidence
import com.langhost.data.model.ProtocolEvidence
import com.langhost.data.model.ProtocolEvidenceSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceEnrichmentEngineTest {
    @Test
    fun restoresCustomizationAndPreservesExistingEvidence() = runBlocking {
        val engine = DeviceEnrichmentEngine(
            loadCustomization = { id, legacy ->
                assertEquals("AA:BB:CC:DD:EE:01@scope-new", id)
                assertTrue(legacy.contains("AA:BB:CC:DD:EE:01@scope-old"))
                DeviceCustomization(
                    nickname = "Living room",
                    notes = "NAS",
                    isFavorite = true,
                    isWatched = true,
                    firstSeen = 100L
                )
            },
            resolveHostname = { "nas.local" },
            lookupVendor = { "Synology" }
        )
        val existing = Device(
            ip = "192.168.1.20",
            mac = "AA:BB:CC:DD:EE:01",
            networkScope = "scope-new",
            firstSeen = 90L,
            openPorts = listOf(22, 445),
            portsScannedAt = 150L,
            auditedPorts = listOf(445),
            httpFingerprint = "Server: test",
            tags = listOf("storage")
        )

        val result = engine.enrich(
            ip = "192.168.1.20",
            mac = existing.mac,
            bssid = "11:22:33:44:55:66",
            networkScope = "scope-new",
            legacyNetworkScope = "scope-old",
            localIp = "192.168.1.2",
            gateway = "192.168.1.1",
            hasTcpResponse = true,
            existing = null,
            existingByStableId = existing,
            now = 200L
        )

        assertEquals("Living room", result.nickname)
        assertEquals("NAS", result.notes)
        assertTrue(result.isFavorite)
        assertTrue(result.isWatched)
        assertEquals(100L, result.firstSeen)
        assertEquals(listOf(22, 445), result.openPorts)
        assertEquals(150L, result.portsScannedAt)
        assertEquals(listOf(445), result.auditedPorts)
        assertEquals("Server: test", result.httpFingerprint)
        assertEquals(listOf("storage"), result.tags)
        assertEquals(DeviceType.NAS, result.deviceType)
        assertTrue(result.typeConfidence >= 45)
        assertTrue(result.typeEvidence.contains("hostname:nas"))
        assertEquals(200L, result.lastConfirmedOnline)
        assertEquals(DiscoveryEvidence.TCP_RESPONSE, result.discoveryEvidence)
    }

    @Test
    fun identifiesRandomMacAndUsesCachedHostnameWhenProbeIsEmpty() = runBlocking {
        val engine = DeviceEnrichmentEngine(
            loadCustomization = { _, _ -> DeviceCustomization() },
            resolveHostname = { "" },
            lookupVendor = { "must-not-be-used" }
        )
        val existing = Device(
            ip = "192.168.1.30",
            mac = "02:AA:BB:CC:DD:EE",
            hostname = "cached-device",
            vendor = "Cached vendor",
            networkScope = "scope",
            firstSeen = 50L
        )

        val result = engine.enrich(
            ip = existing.ip,
            mac = existing.mac,
            bssid = "",
            networkScope = "scope",
            legacyNetworkScope = "scope",
            localIp = existing.ip,
            gateway = "192.168.1.1",
            existing = existing,
            existingByStableId = existing,
            now = 100L
        )

        assertTrue(result.isRandomMac)
        assertEquals("Random MAC", result.vendor)
        assertEquals("cached-device", result.hostname)
        assertTrue(result.isLocalDevice)
        assertFalse(result.isGateway)
        assertEquals(50L, result.firstSeen)
        assertEquals(0L, result.portsScannedAt)
        assertEquals(100L, result.lastConfirmedOnline)
        assertEquals(DiscoveryEvidence.LOCAL_INTERFACE, result.discoveryEvidence)
    }

    @Test
    fun arpObservationDoesNotBecomeFreshReachabilityConfirmation() = runBlocking {
        val engine = DeviceEnrichmentEngine(
            loadCustomization = { _, _ -> DeviceCustomization() },
            resolveHostname = { "" },
            lookupVendor = { "Vendor" }
        )
        val result = engine.enrich(
            ip = "192.168.1.40",
            mac = "AA:BB:CC:DD:EE:40",
            bssid = "",
            networkScope = "scope",
            legacyNetworkScope = "scope",
            localIp = "192.168.1.2",
            gateway = "192.168.1.1",
            hasTcpResponse = false,
            existing = null,
            existingByStableId = null,
            now = 500L
        )

        assertEquals(500L, result.lastSeen)
        assertEquals(0L, result.lastConfirmedOnline)
        assertEquals(DiscoveryEvidence.ARP_OBSERVATION, result.discoveryEvidence)
    }

    @Test
    fun neverMigratesCustomizationByIpOnly() = runBlocking {
        var requestedId = ""
        var requestedLegacyIds = emptyList<String>()
        val engine = DeviceEnrichmentEngine(
            loadCustomization = { id, legacyIds ->
                requestedId = id
                requestedLegacyIds = legacyIds
                DeviceCustomization(nickname = "legacy scoped name")
            },
            resolveHostname = { "" },
            lookupVendor = { "" }
        )

        val result = engine.enrich(
            ip = "10.0.0.8",
            mac = "",
            bssid = "",
            networkScope = "new-scope",
            legacyNetworkScope = "old-scope",
            localIp = "10.0.0.2",
            gateway = "10.0.0.1",
            existing = null,
            existingByStableId = null,
            now = 100L
        )

        assertEquals("", requestedId)
        assertTrue(requestedLegacyIds.isEmpty())
        assertEquals("", result.nickname)
    }
    @Test
    fun resolvedDnsSdServiceIsRecordedAsSeparatePositiveEvidence() = runBlocking {
        val engine = DeviceEnrichmentEngine(
            loadCustomization = { _, _ -> DeviceCustomization() },
            resolveHostname = { "" },
            lookupVendor = { "" }
        )
        val result = engine.enrich(
            ip = "192.168.1.50",
            mac = "",
            bssid = "",
            networkScope = "scope",
            legacyNetworkScope = "scope",
            localIp = "192.168.1.2",
            gateway = "192.168.1.1",
            hasTcpResponse = false,
            hasNsdServiceObservation = true,
            existing = null,
            existingByStableId = null,
            now = 900L
        )

        assertEquals(900L, result.lastConfirmedOnline)
        assertEquals(DiscoveryEvidence.NSD_SERVICE_OBSERVATION, result.discoveryEvidence)
    }

    @Test
    fun reachabilityProbeIsRecordedAsIndependentPositiveEvidence() = runBlocking {
        val engine = DeviceEnrichmentEngine(
            loadCustomization = { _, _ -> DeviceCustomization() },
            resolveHostname = { "" },
            lookupVendor = { "" }
        )
        val result = engine.enrich(
            ip = "192.168.1.60",
            mac = "",
            bssid = "",
            networkScope = "scope",
            legacyNetworkScope = "scope",
            localIp = "192.168.1.2",
            gateway = "192.168.1.1",
            hasHostReachabilityProbe = true,
            existing = null,
            existingByStableId = null,
            now = 1_000L
        )

        assertEquals(1_000L, result.lastConfirmedOnline)
        assertEquals(DiscoveryEvidence.HOST_REACHABILITY_PROBE, result.discoveryEvidence)
    }

    @Test
    fun ssdpResponseIsRecordedAsIndependentPositiveEvidence() = runBlocking {
        val engine = DeviceEnrichmentEngine(
            loadCustomization = { _, _ -> DeviceCustomization() },
            resolveHostname = { "" },
            lookupVendor = { "" }
        )
        val result = engine.enrich(
            ip = "192.168.1.61",
            mac = "",
            bssid = "",
            networkScope = "scope",
            legacyNetworkScope = "scope",
            localIp = "192.168.1.2",
            gateway = "192.168.1.1",
            hasSsdpObservation = true,
            existing = null,
            existingByStableId = null,
            now = 1_100L
        )

        assertEquals(1_100L, result.lastConfirmedOnline)
        assertEquals(DiscoveryEvidence.SSDP_RESPONSE_OBSERVATION, result.discoveryEvidence)
    }

    @Test
    fun refreshedProtocolEvidenceReplacesStaleDiscoveryMetadata() = runBlocking {
        val engine = DeviceEnrichmentEngine(
            loadCustomization = { _, _ -> DeviceCustomization() },
            resolveHostname = { "" },
            lookupVendor = { "" }
        )
        val oldEvidence = ProtocolEvidence(
            source = ProtocolEvidenceSource.DNS_SD,
            serviceName = "old-service"
        )
        val freshEvidence = ProtocolEvidence(
            source = ProtocolEvidenceSource.SSDP,
            friendlyName = "new-device"
        )
        val existing = Device(
            ip = "192.168.1.70",
            networkScope = "scope",
            protocolEvidence = listOf(oldEvidence)
        )

        val result = engine.enrich(
            ip = existing.ip,
            mac = "",
            bssid = "",
            networkScope = "scope",
            legacyNetworkScope = "scope",
            localIp = "192.168.1.2",
            gateway = "192.168.1.1",
            protocolEvidence = listOf(freshEvidence),
            replaceProtocolEvidence = true,
            existing = existing,
            existingByStableId = existing,
            now = 1_200L
        )

        assertEquals(listOf(freshEvidence), result.protocolEvidence)
    }

    @Test
    fun emptyRefreshedProtocolEvidenceClearsMetadataForServicesNoLongerAdvertised() = runBlocking {
        val engine = DeviceEnrichmentEngine(
            loadCustomization = { _, _ -> DeviceCustomization() },
            resolveHostname = { "" },
            lookupVendor = { "" }
        )
        val existing = Device(
            ip = "192.168.1.71",
            networkScope = "scope",
            protocolEvidence = listOf(ProtocolEvidence(
                source = ProtocolEvidenceSource.DNS_SD,
                serviceName = "disappeared-service"
            ))
        )

        val result = engine.enrich(
            ip = existing.ip,
            mac = "",
            bssid = "",
            networkScope = "scope",
            legacyNetworkScope = "scope",
            localIp = "192.168.1.2",
            gateway = "192.168.1.1",
            protocolEvidence = emptyList(),
            replaceProtocolEvidence = true,
            existing = existing,
            existingByStableId = existing,
            now = 1_300L
        )

        assertTrue(result.protocolEvidence.isEmpty())
    }


    @Test
    fun changedOrMissingMacDoesNotInheritOldIdentity() = runBlocking {
        val engine = DeviceEnrichmentEngine({ _, _ -> DeviceCustomization() }, { "" }, { "" })
        val old = Device(ip = "192.168.1.50", mac = "00:11:22:33:44:55",
            networkScope = "scope", hostname = "old", vendor = "Old vendor",
            nickname = "Private name", notes = "Private notes", isFavorite = true,
            isWatched = true, openPorts = listOf(22), portsScannedAt = 100L,
            lastConfirmedOnline = 100L, httpFingerprint = "old", auditedPorts = listOf(22))
        for (observedMac in listOf("00:11:22:33:44:66", "")) {
            val fresh = engine.enrich(ip = old.ip, mac = observedMac, bssid = "",
                networkScope = "scope", legacyNetworkScope = "scope",
                localIp = "192.168.1.2", gateway = "192.168.1.1",
                existing = old, existingByStableId = old, now = 200L)
            assertEquals(observedMac, fresh.mac)
            assertEquals("", fresh.nickname)
            assertEquals("", fresh.notes)
            assertEquals("", fresh.hostname)
            assertEquals("", fresh.vendor)
            assertEquals("", fresh.httpFingerprint)
            assertFalse(fresh.isFavorite)
            assertFalse(fresh.isWatched)
            assertTrue(fresh.openPorts.isEmpty())
            assertTrue(fresh.auditedPorts.isEmpty())
            assertEquals(0L, fresh.lastConfirmedOnline)
            assertEquals(0L, fresh.portsScannedAt)
        }
    }

    @Test
    fun matchingMacAtNewIpKeepsIdentityButNotEndpointEvidence() = runBlocking {
        val engine = DeviceEnrichmentEngine({ id, _ ->
            assertEquals("00:11:22:33:44:55@scope", id)
            DeviceCustomization(nickname = "NAS", notes = "storage")
        }, { "" }, { "" })
        val old = Device(ip = "192.168.1.50", mac = "00:11:22:33:44:55",
            networkScope = "scope", nickname = "NAS", notes = "storage",
            openPorts = listOf(22), portsScannedAt = 100L, lastConfirmedOnline = 100L,
            httpFingerprint = "old", auditedPorts = listOf(22))
        val fresh = engine.enrich(ip = "192.168.1.51", mac = old.mac, bssid = "",
            networkScope = "scope", legacyNetworkScope = "scope",
            localIp = "192.168.1.2", gateway = "192.168.1.1",
            existing = null, existingByStableId = old, now = 200L)
        assertEquals(old.stableId, fresh.stableId)
        assertEquals("NAS", fresh.nickname)
        assertEquals("storage", fresh.notes)
        assertEquals(0L, fresh.portsScannedAt)
        assertEquals(0L, fresh.lastConfirmedOnline)
        assertTrue(fresh.openPorts.isEmpty())
        assertTrue(fresh.auditedPorts.isEmpty())
        assertEquals("", fresh.httpFingerprint)
    }

    @Test
    fun provisionalObservationDoesNotReuseCachedEndpointEvidence() = runBlocking {
        val old = Device(ip = "10.0.0.8", networkScope = "scope", hostname = "old",
            nickname = "private", notes = "note", openPorts = listOf(22), lastConfirmedOnline = 100)
        val engine = DeviceEnrichmentEngine({ _, _ -> error("must not load IP-only customization") }, { "" }, { "" })
        val fresh = engine.enrich(ip = old.ip, mac = "", bssid = "", networkScope = "scope",
            legacyNetworkScope = "scope", localIp = "10.0.0.2", gateway = "10.0.0.1",
            existing = old, existingByStableId = old, now = 200)
        assertEquals("", fresh.nickname)
        assertEquals("", fresh.hostname)
        assertTrue(fresh.openPorts.isEmpty())
        assertEquals(0L, fresh.lastConfirmedOnline)
    }

    @Test
    fun weakNetworkIdentityDoesNotLoadDurableCustomization() = runBlocking {
        val engine = DeviceEnrichmentEngine({ _, _ -> error("weak network") }, { "" }, { "" })
        val fresh = engine.enrich(ip = "10.0.0.8", mac = "00:11:22:33:44:55", bssid = "",
            networkScope = "scope", legacyNetworkScope = "scope", localIp = "10.0.0.2", gateway = "10.0.0.1",
            existing = null, existingByStableId = null, now = 200, allowPersistentIdentity = false)
        assertEquals("", fresh.nickname)
        assertFalse(fresh.isFavorite)
    }

    @Test
    fun clearedPersistentCustomizationDoesNotReappearFromCache() = runBlocking {
        val old = Device(ip = "10.0.0.8", mac = "00:11:22:33:44:55",
            networkScope = "scope", nickname = "old name", notes = "deleted",
            isFavorite = true, isWatched = true)
        val engine = DeviceEnrichmentEngine({ _, _ -> DeviceCustomization() }, { "" }, { "" })
        val fresh = engine.enrich(ip = old.ip, mac = old.mac, bssid = "00:11:22:33:44:66",
            networkScope = "scope", legacyNetworkScope = "scope", localIp = "10.0.0.2",
            gateway = "10.0.0.1", existing = old, existingByStableId = old, now = 200L)
        assertEquals("", fresh.nickname)
        assertEquals("", fresh.notes)
        assertFalse(fresh.isFavorite)
        assertFalse(fresh.isWatched)
    }

    @Test fun absentOrRandomMacDoesNotInventVendorOrPreventProductIdentification() = runBlocking {
        val engine = DeviceEnrichmentEngine({ _, _ -> DeviceCustomization() }, { "" },
            { error("Must not look up an absent or locally administered MAC") })
        val product = ProtocolEvidence(ProtocolEvidenceSource.DNS_SD, serviceName = "Galaxy Tab S10")
        for (mac in listOf("", "02:11:22:33:44:55")) {
            val result = engine.enrich(ip = "10.0.0.5", mac = mac, bssid = "",
                networkScope = "scope", legacyNetworkScope = "scope", localIp = "10.0.0.2",
                gateway = "10.0.0.1", protocolEvidence = listOf(product),
                existing = null, existingByStableId = null, now = 100)
            assertEquals(if (mac.isBlank()) "" else "Random MAC", result.vendor)
            assertEquals(DeviceType.TABLET, result.deviceType)
            assertEquals("Android", result.osGuess)
        }
    }

    @Test fun currentProtocolEvidenceDrivesClassificationAndStaleEvidenceDoesNot() = runBlocking {
        val engine = DeviceEnrichmentEngine({ _, _ -> DeviceCustomization() }, { "" }, { "" })
        val evidence = com.langhost.data.model.ProtocolEvidence(
            com.langhost.data.model.ProtocolEvidenceSource.DNS_SD, serviceType = "_ipp._tcp.")
        val first = engine.enrich(ip = "10.0.0.5", mac = "00:11:22:33:44:55", bssid = "00:11:22:33:44:66",
            networkScope = "scope", legacyNetworkScope = "scope", localIp = "10.0.0.2", gateway = "10.0.0.1",
            protocolEvidence = listOf(evidence), replaceProtocolEvidence = true, existing = null, existingByStableId = null, now = 100)
        assertEquals(com.langhost.data.model.DeviceType.PRINTER, first.deviceType)
        val second = engine.enrich(ip = first.ip, mac = first.mac, bssid = first.networkBssid,
            networkScope = "scope", legacyNetworkScope = "scope", localIp = "10.0.0.2", gateway = "10.0.0.1",
            replaceProtocolEvidence = true, existing = first, existingByStableId = first, now = 200)
        assertEquals(com.langhost.data.model.DeviceType.UNKNOWN, second.deviceType)
        assertTrue(second.protocolEvidence.isEmpty())
    }
}
