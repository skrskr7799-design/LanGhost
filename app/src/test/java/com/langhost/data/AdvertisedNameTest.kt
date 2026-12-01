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

    @Test fun conflictingOrOpaqueLabelsDoNotReplaceIp() {
        val device = Device("192.168.1.5")
        assertEquals(device.ip, device.copy(protocolEvidence = listOf(service("One"), service("Two"))).displayName)
        assertEquals(device.ip, device.copy(protocolEvidence = listOf(service("0123456789abcdef"))).displayName)
    }
}
