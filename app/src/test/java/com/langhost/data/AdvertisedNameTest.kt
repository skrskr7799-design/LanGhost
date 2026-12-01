package com.langhost.data

import com.langhost.data.model.Device
import com.langhost.data.model.ProtocolEvidence
import com.langhost.data.model.ProtocolEvidenceSource
import org.junit.Assert.assertEquals
import org.junit.Test

class AdvertisedNameTest {
    private fun service(name: String) = ProtocolEvidence(ProtocolEvidenceSource.DNS_SD, serviceName = name)

    @Test fun usesUnambiguousServiceLabel() {
        val device = Device("192.168.1.5", protocolEvidence = listOf(service("Living Room TV"), service("Living Room TV")))
        assertEquals("Living Room TV", device.displayName)
        assertEquals("", device.hostname)
        assertEquals("My TV", device.copy(nickname = "My TV").displayName)
    }

    private fun description(name: String = "", maker: String = "", model: String = "") =
        ProtocolEvidence(ProtocolEvidenceSource.SSDP, friendlyName = name, manufacturer = maker,
            model = model, isUpnpDescription = true)

    @Test fun upnpDescriptionTakesPriorityOverServiceLabelsButNotHostnameOrNickname() {
        val device = Device("192.168.1.5", protocolEvidence = listOf(
            service("Cast"), service("AirPlay"), description("Living room TV", "Samsung", "Smart TV")
        ))
        assertEquals("Living room TV", device.displayName)
        assertEquals("Samsung", device.advertisedManufacturer)
        assertEquals("Smart TV", device.advertisedModel)
        assertEquals("HOST", device.copy(hostname = "HOST").displayName)
        assertEquals("My TV", device.copy(nickname = "My TV").displayName)
        assertEquals("", device.hostname)
        assertEquals("ip:192.168.1.5", device.stableId)
    }

    @Test fun modelFallbackAndUntrustedIdentifiers() {
        val device = Device("192.168.1.5", protocolEvidence = listOf(
            ProtocolEvidence(ProtocolEvidenceSource.SSDP, friendlyName = "opaque-usn"),
            description("uuid:example", model = "Model X")
        ))
        assertEquals("Model X", device.displayName)
        assertEquals("", device.advertisedName)
        assertEquals(device.ip, device.copy(protocolEvidence = listOf(
            description("One"), description("Two"), service("Other")
        )).displayName)
        listOf("AA:BB:CC:DD:EE:FF", "uuid:example", "192.168.1.7", "http://example.org", "TV\u202Etest").forEach {
            assertEquals(device.ip, device.copy(protocolEvidence = listOf(description(it))).displayName)
        }
    }

    @Test fun conflictingOrOpaqueLabelsDoNotReplaceIp() {
        val device = Device("192.168.1.5")
        assertEquals(device.ip, device.copy(protocolEvidence = listOf(service("One"), service("Two"))).displayName)
        assertEquals(device.ip, device.copy(protocolEvidence = listOf(service("0123456789abcdef"))).displayName)
    }
}
