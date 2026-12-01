package com.langhost.data

import com.langhost.data.model.DiscoverySourceStatus
import com.langhost.data.model.ProtocolEvidence

/** Aggregates valid SSDP responders and sanitized metadata, preserving mid-window failures. */
internal class SsdpDiscoveryResults {
    private val evidenceByAddress = LinkedHashMap<String, MutableSet<ProtocolEvidence>>()
    private val locations = LinkedHashMap<String, String>()
    private val descriptions = LinkedHashMap<String, ProtocolEvidence>()
    private var operationFailed = false

    @Synchronized
    fun addResponder(address: String, evidence: ProtocolEvidence, location: String? = null) {
        val entries = evidenceByAddress.getOrPut(address) { LinkedHashSet() }
        if (entries.size < MAX_EVIDENCE_PER_IP) entries.add(evidence)
        if (locations.size < MAX_LOCATION_HOSTS && address !in locations &&
            UpnpLocationPolicy.eligible(location, address) != null && location != null) {
            locations[address] = location
        }
    }

    /** Drain ephemeral URL candidates; never include them in discovery snapshots. */
    @Synchronized
    fun takeDescriptionCandidates(): List<UpnpDescriptionCandidate> =
        locations.map { (ip, url) -> UpnpDescriptionCandidate(ip, url) }.also { locations.clear() }

    @Synchronized
    fun addDescriptions(values: Map<String, ProtocolEvidence>) {
        values.forEach { (ip, evidence) ->
            if (ip in evidenceByAddress && evidence.source == com.langhost.data.model.ProtocolEvidenceSource.SSDP) {
                descriptions[ip] = evidence
            }
        }
    }

    @Synchronized
    fun markOperationFailed() {
        operationFailed = true
    }

    @Synchronized
    fun snapshot(): Set<String> = evidenceByAddress.keys.toSet()

    @Synchronized
    fun protocolEvidenceByIp(): Map<String, List<ProtocolEvidence>> =
        evidenceByAddress.mapValues { (ip, evidence) ->
            (listOfNotNull(descriptions[ip]) + evidence).distinct().take(MAX_EVIDENCE_PER_IP)
        }

    @Synchronized
    fun status(): DiscoverySourceStatus = when {
        operationFailed && evidenceByAddress.isNotEmpty() -> DiscoverySourceStatus.PARTIAL
        operationFailed -> DiscoverySourceStatus.UNAVAILABLE
        evidenceByAddress.isNotEmpty() -> DiscoverySourceStatus.RESPONDED
        else -> DiscoverySourceStatus.NO_RESPONSES
    }

    private companion object {
        const val MAX_EVIDENCE_PER_IP = 16
        const val MAX_LOCATION_HOSTS = 256
    }
}
