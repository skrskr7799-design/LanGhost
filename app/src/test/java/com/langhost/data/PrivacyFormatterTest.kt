package com.langhost.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PrivacyFormatterTest {
    @Test
    fun masksIpv4WhilePreservingLocalPrefix() {
        assertEquals("192.168.••.••", PrivacyFormatter.ip("192.168.1.42", true))
    }

    @Test
    fun masksIpv6WithoutChangingRawValueWhenDisabled() {
        assertEquals("••••:••••", PrivacyFormatter.ip("2001:db8:abcd:1234", true))
        assertEquals("2001:db8:abcd:1234", PrivacyFormatter.ip("2001:db8:abcd:1234", false))
    }

    @Test
    fun masksMacAndBssidButKeepsLastOctetForRecognition() {
        assertEquals("••:••:••:••:••:FF", PrivacyFormatter.mac("AA:BB:CC:DD:EE:FF", true))
        assertEquals("••-••-••-••-••-FF", PrivacyFormatter.mac("AA-BB-CC-DD-EE-FF", true))
        assertEquals("AA:BB:CC:DD:EE:FF", PrivacyFormatter.bssid("AA:BB:CC:DD:EE:FF", false))
    }

    @Test
    fun leavesUnavailableValuesAndDisabledMaskingUntouched() {
        assertEquals("—", PrivacyFormatter.ip("—", true))
        assertEquals("", PrivacyFormatter.mac("", true))
        assertEquals("10.0.0.8", PrivacyFormatter.ip("10.0.0.8", false))
    }

    @Test
    fun masksSavedProfileNamesWithoutChangingStoredName() {
        assertEquals("Устройство", PrivacyFormatter.savedProfileName("Personal TV", true))
        assertEquals("Personal TV", PrivacyFormatter.savedProfileName("Personal TV", false))
    }

    @Test
    fun hidesAutomaticAdvertisedNamesAndModelsWhenMasking() {
        val device = com.langhost.data.model.Device(ip = "192.168.1.42", protocolEvidence = listOf(
            com.langhost.data.model.ProtocolEvidence(
                com.langhost.data.model.ProtocolEvidenceSource.SSDP,
                friendlyName = "Personal TV", model = "Private model", isUpnpDescription = true
            )
        ))
        assertEquals("Personal TV", PrivacyFormatter.deviceName(device, false))
        assertEquals("192.168.••.••", PrivacyFormatter.deviceName(device, true))
        assertEquals("Vendor", PrivacyFormatter.deviceName(device.copy(vendor = "Vendor"), true))
        assertEquals("My TV", PrivacyFormatter.deviceName(device.copy(nickname = "My TV"), true))
    }

    @Test
    fun masksFallbackDeviceNameAndKnownIdentifiersInLabels() {
        val device = com.langhost.data.model.Device(ip = "192.168.1.42", mac = "AA:BB:CC:DD:EE:FF")
        assertEquals("192.168.••.••", PrivacyFormatter.deviceName(device, true))
        assertEquals(device.ip, PrivacyFormatter.deviceName(device, false))
        val named = device.copy(nickname = "NAS 192.168.1.42 aa-bb-cc-dd-ee-ff")
        assertEquals("NAS 192.168.••.•• ••-••-••-••-••-FF", PrivacyFormatter.deviceName(named, true))
    }
}
