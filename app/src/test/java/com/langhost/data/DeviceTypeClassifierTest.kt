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
        assertEquals(DeviceType.UNKNOWN, television.type)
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

    private fun classifyLabel(host: String = "", evidence: List<ProtocolEvidence> = emptyList()) =
        DeviceTypeClassifier.classify(host, "", emptyList(), false, protocolEvidence = evidence)

    private fun dnsLabel(label: String, service: String = "_workstation._tcp.") =
        ProtocolEvidence(ProtocolEvidenceSource.DNS_SD, serviceType = service, serviceName = label)

    private fun upnpModel(model: String, name: String = "") =
        ProtocolEvidence(ProtocolEvidenceSource.SSDP, friendlyName = name, model = model, isUpnpDescription = true)

    @Test fun genericAndroidAndAdbDoNotEstablishPhoneType() {
        assertEquals(DeviceType.UNKNOWN, classifyLabel("Android").type)
        assertEquals(DeviceType.UNKNOWN, classifyLabel("Android-a1b2c3",
            listOf(dnsLabel("Android", "_adb-tls-connect._tcp."))).type)
        assertEquals(DeviceType.UNKNOWN, classifyLabel(evidence = listOf(dnsLabel("Generic workstation"))).type)
    }

    @Test fun distinguishesExplicitMobileFormFactors() {
        listOf("Galaxy Tab S10", "Android-Pixel-Tablet", "Redmi Pad", "SM-X400", "iPad")
            .forEach { assertEquals(it, DeviceType.TABLET, classifyLabel(it).type) }
        listOf("iPhone-Roman", "Galaxy-S24", "SM-S921B", "Pixel-8", "Redmi Note 13")
            .forEach { assertEquals(it, DeviceType.PHONE, classifyLabel(it).type) }
        assertEquals(DeviceType.TV, classifyLabel(evidence = listOf(upnpModel("Android TV"))).type)
    }

    @Test fun usesNamesAndModelsWithoutPortScan() {
        listOf(
            dnsLabel("Roman iPhone", "_raop._tcp.") to DeviceType.PHONE,
            dnsLabel("Galaxy Tab S10") to DeviceType.TABLET,
            dnsLabel("MacBook Pro") to DeviceType.LAPTOP,
            upnpModel("SM-X400") to DeviceType.TABLET,
            upnpModel("Bravia Smart TV") to DeviceType.TV,
            upnpModel("DiskStation DS224") to DeviceType.NAS,
            upnpModel("LaserJet Pro") to DeviceType.PRINTER,
            upnpModel("Shelly Plus") to DeviceType.IOT
        ).forEach { (evidence, expected) ->
            val result = classifyLabel(evidence = listOf(evidence))
            assertEquals(evidence.toString(), expected, result.type)
            assertTrue(result.confidence <= 72)
        }
    }

    @Test fun repeatedOrContradictorySelfReportedEvidenceIsBounded() {
        val name = dnsLabel("Living room TV", "_googlecast._tcp.")
        val one = classifyLabel(evidence = listOf(name))
        val repeated = classifyLabel(evidence = List(30) { name })
        assertEquals(one, repeated)
        val combined = classifyLabel("Smart-TV", listOf(name, upnpModel("Bravia Smart TV")))
        assertEquals(DeviceType.TV, combined.type)
        assertTrue(combined.confidence <= 82)
        assertEquals(DeviceType.UNKNOWN,
            classifyLabel(evidence = listOf(dnsLabel("iPhone"), upnpModel("Galaxy Tab"))).type)
        assertEquals(DeviceType.UNKNOWN, classifyLabel(evidence = listOf(
            ProtocolEvidence(ProtocolEvidenceSource.SSDP, friendlyName = "iPhone")
        )).type)
    }

    @Test fun genericPortClustersAndSharedServicesDoNotEstablishHardwareType() {
        listOf(
            listOf(9100), listOf(8008, 8009, 7000), listOf(5000, 5001, 2049, 548),
            listOf(554, 8554, 8000, 37777), listOf(3389, 5985, 445)
        ).forEach { ports ->
            assertEquals(ports.toString(), DeviceType.UNKNOWN,
                DeviceTypeClassifier.classify("", "", ports, false).type)
        }
        val media = ProtocolEvidence(ProtocolEvidenceSource.SSDP,
            deviceType = "urn:schemas-upnp-org:device:MediaServer:1")
        assertEquals(DeviceType.UNKNOWN, DeviceTypeClassifier.classify("", "", listOf(5000, 2049),
            false, protocolEvidence = listOf(media)).type)
        val printer = DeviceTypeClassifier.classify("", "Brother", listOf(9100), false)
        assertEquals(DeviceType.PRINTER, printer.type)
        assertTrue(printer.confidence <= 72)
        assertEquals(DeviceType.UNKNOWN, DeviceTypeClassifier.classify("", "Synology", emptyList(), false).type)
    }

    @Test fun recognizesSpecificServerAndRouterPlatformHints() {
        assertEquals(DeviceType.SERVER, DeviceTypeClassifier.classify("", "", emptyList(), false, "Proxmox Virtual Environment").type)
        assertEquals(DeviceType.ROUTER, DeviceTypeClassifier.classify("", "", emptyList(), false, "OpenWrt").type)
    }
}
