package com.langhost.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceTypeClassifierTest {
    @Test
    fun gatewayIsClassifiedWithExplicitHighConfidence() {
        val result = DeviceTypeClassifier.classify("", "", emptyList(), isGateway = true)

        assertEquals(DeviceType.ROUTER, result.type)
        assertEquals(100, result.confidence)
        assertEquals(listOf("gateway"), result.signals)
    }

    @Test
    fun combinesHostnameVendorAndServicePorts() {
        val phone = DeviceTypeClassifier.classify("iPhone-Roman", "Apple", emptyList(), false)
        val nas = DeviceTypeClassifier.classify("diskstation", "Synology", listOf(5001, 445), false)
        val printer = DeviceTypeClassifier.classify("", "Brother", listOf(9100), false)
        val television = DeviceTypeClassifier.classify("", "", listOf(8008), false)

        assertEquals(DeviceType.PHONE, phone.type)
        assertTrue(phone.confidence >= 45)
        assertEquals(DeviceType.NAS, nas.type)
        assertEquals(DeviceType.PRINTER, printer.type)
        assertEquals(DeviceType.TV, television.type)
    }

    @Test
    fun weakVendorOrGenericPortsDoNotForceAType() {
        val vendorOnly = DeviceTypeClassifier.classify("", "TP-Link", emptyList(), false)
        val smbOnly = DeviceTypeClassifier.classify("", "", listOf(445), false)
        val noSignals = DeviceTypeClassifier.classify("unknown-host", "Unknown", emptyList(), false)

        assertEquals(DeviceType.UNKNOWN, vendorOnly.type)
        assertEquals(DeviceType.UNKNOWN, smbOnly.type)
        assertEquals(DeviceType.UNKNOWN, noSignals.type)
        assertEquals(0, noSignals.confidence)
    }

    @Test
    fun contradictoryHostnameSignalsRemainUnknown() {
        val result = DeviceTypeClassifier.classify("iphone-smart-tv", "", emptyList(), false)

        assertEquals(DeviceType.UNKNOWN, result.type)
        assertEquals(0, result.confidence)
    }

    @Test
    fun deviceSpecificHttpFingerprintCanIdentifyNasOrCamera() {
        val nas = DeviceTypeClassifier.classify("", "", emptyList(), false, "Synology DiskStation")
        val camera = DeviceTypeClassifier.classify("", "", emptyList(), false, "Hikvision Web Components")

        assertEquals(DeviceType.NAS, nas.type)
        assertEquals(DeviceType.CAMERA, camera.type)
    }

    @Test fun dnsSdPrintIdentifiesPrinterWithoutOpenPortInventory() {
        val evidence = ProtocolEvidence(ProtocolEvidenceSource.DNS_SD, serviceType = "_ipp._tcp.local.")
        val result = DeviceTypeClassifier.classify("", "", emptyList(), false, protocolEvidence = listOf(evidence))
        assertEquals(DeviceType.PRINTER, result.type)
        assertTrue(result.signals.contains("dns-sd:print"))
        assertTrue(result.confidence <= 72)
    }

    @Test fun genericFilesAndRepeatedAirplayAreNotEnoughToClassify() {
        val evidence = List(30) { ProtocolEvidence(ProtocolEvidenceSource.DNS_SD, serviceType = "_airplay._tcp.", serviceName = "service-$it") }
        assertEquals(DeviceType.UNKNOWN, DeviceTypeClassifier.classify("", "", emptyList(), false, protocolEvidence = evidence).type)
        assertEquals(DeviceType.UNKNOWN, DeviceTypeClassifier.classify("", "", emptyList(), false,
            protocolEvidence = listOf(ProtocolEvidence(ProtocolEvidenceSource.DNS_SD, serviceType = "_smb._tcp."))).type)
    }

    @Test fun conflictingStrongProtocolEvidenceRemainsUnknown() {
        val evidence = listOf(ProtocolEvidence(ProtocolEvidenceSource.DNS_SD, serviceType = "_ipp._tcp."),
            ProtocolEvidence(ProtocolEvidenceSource.SSDP, deviceType = "urn:schemas-upnp-org:device:DigitalSecurityCamera:1"))
        assertEquals(DeviceType.UNKNOWN, DeviceTypeClassifier.classify("", "", emptyList(), false, protocolEvidence = evidence).type)
    }

    @Test fun specificSsdpModelAndPortEvidenceReinforceNas() {
        val evidence = ProtocolEvidence(ProtocolEvidenceSource.SSDP, manufacturer = "Synology", model = "DiskStation")
        val result = DeviceTypeClassifier.classify("", "", listOf(5001), false, protocolEvidence = listOf(evidence))
        assertEquals(DeviceType.NAS, result.type)
        assertTrue(result.signals.contains("ssdp:nas-model"))
        assertTrue(result.signals.contains("port:nas-web"))
    }

    @Test fun substringInUnrelatedHostnameDoesNotImplyNas() {
        assertEquals(DeviceType.UNKNOWN, DeviceTypeClassifier.classify("anastasia", "", emptyList(), false).type)
    }

    @Test fun portRefreshPreservesProtocolBasedClassification() {
        val evidence = ProtocolEvidence(ProtocolEvidenceSource.DNS_SD, serviceType = "_ipp._tcp.")
        val device = Device(ip = "10.0.0.5", protocolEvidence = listOf(evidence)).withUpdatedPorts(emptyList())
        assertEquals(DeviceType.PRINTER, device.deviceType)
    }

    @Test fun recognizesSpecificServerAndRouterPlatformHints() {
        assertEquals(DeviceType.SERVER, DeviceTypeClassifier.classify("", "", emptyList(), false, "Proxmox Virtual Environment").type)
        assertEquals(DeviceType.ROUTER, DeviceTypeClassifier.classify("", "", emptyList(), false, "OpenWrt").type)
    }
}
