package com.langhost.data

import com.langhost.data.model.DiscoverySourceStatus
import com.langhost.data.model.ProtocolEvidence
import com.langhost.data.model.ProtocolEvidenceSource
import org.junit.Assert.assertEquals
import org.junit.Test

class SsdpDiscoveryResultsTest {
    private val evidence = ProtocolEvidence(
        source = ProtocolEvidenceSource.SSDP,
        deviceType = "urn:schemas-upnp-org:device:MediaRenderer:1",
        server = "Linux/1.0 UPnP/1.1 Example/2.0"
    )

    @Test
    fun successfulResponsesProduceRespondedAndRetainMetadata() {
        val results = SsdpDiscoveryResults()
        results.addResponder("192.168.1.1", evidence)

        assertEquals(setOf("192.168.1.1"), results.snapshot())
        assertEquals(listOf(evidence), results.protocolEvidenceByIp()["192.168.1.1"])
        assertEquals(DiscoverySourceStatus.RESPONDED, results.status())
    }

    @Test
    fun locationsAreTransientAndDescriptionFailurePreservesDiscovery() {
        val results = SsdpDiscoveryResults()
        val ip = "192.168.1.44"
        results.addResponder(ip, evidence, "http://192.168.1.45/device.xml")
        results.addResponder(ip, evidence, "http://192.168.1.44/device.xml")
        assertEquals(listOf(UpnpDescriptionCandidate(ip, "http://192.168.1.44/device.xml")),
            results.takeDescriptionCandidates())
        assertEquals(emptyList<UpnpDescriptionCandidate>(), results.takeDescriptionCandidates())
        results.addDescriptions(emptyMap())
        assertEquals(listOf(evidence), results.protocolEvidenceByIp()[ip])
        assertEquals(DiscoverySourceStatus.RESPONDED, results.status())
    }

    @Test
    fun descriptionIsPrioritizedWithoutAddingUnobservedHosts() {
        val results = SsdpDiscoveryResults()
        val ip = "192.168.1.44"
        repeat(25) { results.addResponder(ip, evidence.copy(server = "server$it")) }
        val description = evidence.copy(friendlyName = "Living room TV", model = "Smart TV")
        results.addDescriptions(mapOf(ip to description, "192.168.1.45" to description))
        assertEquals(setOf(ip), results.snapshot())
        val items = results.protocolEvidenceByIp().getValue(ip)
        assertEquals(16, items.size)
        assertEquals(description, items.first())
    }

    @Test
    fun noResponsesAfterSuccessfulWindowProduceNoResponses() {
        val results = SsdpDiscoveryResults()

        assertEquals(DiscoverySourceStatus.NO_RESPONSES, results.status())
    }

    @Test
    fun failureAfterAValidResponsePreservesEvidenceAsPartial() {
        val results = SsdpDiscoveryResults()
        results.addResponder("192.168.1.1", evidence)
        results.markOperationFailed()

        assertEquals(setOf("192.168.1.1"), results.snapshot())
        assertEquals(DiscoverySourceStatus.PARTIAL, results.status())
    }

    @Test
    fun failureWithoutResponsesProducesUnavailable() {
        val results = SsdpDiscoveryResults()
        results.markOperationFailed()

        assertEquals(emptySet<String>(), results.snapshot())
        assertEquals(DiscoverySourceStatus.UNAVAILABLE, results.status())
    }
}
