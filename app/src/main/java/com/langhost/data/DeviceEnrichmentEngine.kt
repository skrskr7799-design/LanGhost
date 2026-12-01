package com.langhost.data

import com.langhost.data.model.DeviceTypeClassifier
import com.langhost.data.model.Device
import com.langhost.data.model.DiscoveryEvidence
import com.langhost.data.model.ProtocolEvidence

/**
 * Builds a complete network-scoped device snapshot from discovery evidence and cached state.
 * Persistence, cache lookup and platform probing are injected by the repository.
 */
internal class DeviceEnrichmentEngine(
    private val loadCustomization: suspend (stableId: String, legacyIds: List<String>) -> DeviceCustomization,
    private val resolveHostname: suspend (ip: String) -> String,
    private val lookupVendor: (mac: String) -> String
) {
    suspend fun enrich(
        ip: String,
        mac: String,
        bssid: String,
        networkScope: String,
        legacyNetworkScope: String,
        localIp: String,
        gateway: String,
        hasTcpResponse: Boolean = false,
        hasNsdServiceObservation: Boolean = false,
        hasSsdpObservation: Boolean = false,
        hasHostReachabilityProbe: Boolean = false,
        protocolEvidence: List<ProtocolEvidence> = emptyList(),
        replaceProtocolEvidence: Boolean = false,
        existing: Device?,
        existingByStableId: Device?,
        now: Long,
        allowPersistentIdentity: Boolean = true
    ): Device {
        val macFinal = mac
        val randomMac = Device.isRandomMacAddress(macFinal)
        val stableId = if (macFinal.isNotBlank()) {
            "${macFinal.uppercase()}@${networkScope}"
        } else {
            "ip:${networkScope}:$ip"
        }
        // Only migrate the previous *network-scoped* key format. Unscoped MAC/IP
        // and BSSID fallbacks can belong to another network and must never be reused.
        val legacyIds = if (legacyNetworkScope != networkScope) {
            listOf(
                if (macFinal.isNotBlank()) "${macFinal.uppercase()}@${legacyNetworkScope}"
                else "ip:${legacyNetworkScope}:$ip"
            )
        } else {
            emptyList()
        }
        val durable = macFinal.isNotBlank() && allowPersistentIdentity
        val saved = if (durable) loadCustomization(stableId, legacyIds) else DeviceCustomization()
        // IP equality alone does not establish physical identity.
        val previous = listOfNotNull(existingByStableId, existing)
            .firstOrNull { macFinal.isNotBlank() && it.networkScope == networkScope && it.stableId == stableId }
        // Endpoint-specific evidence cannot follow a device to a different address.
        val previousEndpoint = previous?.takeIf { it.ip == ip }
        val evidence = when {
            ip == localIp -> DiscoveryEvidence.LOCAL_INTERFACE
            hasTcpResponse -> DiscoveryEvidence.TCP_RESPONSE
            hasNsdServiceObservation -> DiscoveryEvidence.NSD_SERVICE_OBSERVATION
            hasSsdpObservation -> DiscoveryEvidence.SSDP_RESPONSE_OBSERVATION
            hasHostReachabilityProbe -> DiscoveryEvidence.HOST_REACHABILITY_PROBE
            ip == gateway -> DiscoveryEvidence.GATEWAY_CONFIGURATION
            macFinal.isNotBlank() -> DiscoveryEvidence.ARP_OBSERVATION
            else -> DiscoveryEvidence.UNKNOWN
        }
        val lastConfirmedOnline = when {
            ip == localIp || hasTcpResponse || hasNsdServiceObservation || hasSsdpObservation || hasHostReachabilityProbe -> now
            else -> previousEndpoint?.lastConfirmedOnline ?: 0L
        }
        val firstSeen = when {
            saved.firstSeen > 0 -> saved.firstSeen
            previous != null && previous.firstSeen > 0 -> previous.firstSeen
            else -> now
        }

        // Do not use reverse DNS in the scan hot path; bounded NetBIOS + cached fallback only.
        val hostname = resolveHostname(ip).ifBlank { previous?.hostname.orEmpty() }
        // An absent or locally administered MAC cannot establish an OUI owner.
        val vendor = when {
            randomMac -> "Random MAC"
            macFinal.isBlank() -> ""
            else -> lookupVendor(macFinal)
        }
        val ports = previousEndpoint?.openPorts.orEmpty()
        val httpFingerprint = previousEndpoint?.httpFingerprint.orEmpty()
        val currentProtocolEvidence = (if (replaceProtocolEvidence) protocolEvidence else previousEndpoint?.protocolEvidence.orEmpty() + protocolEvidence)
            .distinct().sortedByDescending { it.isUpnpDescription }.take(MAX_PROTOCOL_EVIDENCE)
        val classification = DeviceTypeClassifier.classify(
            hostname = hostname,
            vendor = vendor.ifBlank { previous?.vendor.orEmpty() },
            ports = ports,
            isGateway = ip == gateway,
            httpFingerprint = httpFingerprint,
            protocolEvidence = currentProtocolEvidence
        )
        return Device(
            ip = ip,
            mac = macFinal,
            hostname = hostname,
            vendor = vendor.ifBlank { previous?.vendor.orEmpty() },
            isLocalDevice = ip == localIp,
            isGateway = ip == gateway,
            firstSeen = firstSeen,
            lastSeen = now,
            lastConfirmedOnline = lastConfirmedOnline,
            discoveryEvidence = evidence,
            openPorts = ports,
            portsScannedAt = previousEndpoint?.portsScannedAt ?: 0L,
            osGuess = Device.guessOs(ports, vendor, hostname, httpFingerprint, currentProtocolEvidence),
            nickname = if (durable) saved.nickname else "",
            notes = if (durable) saved.notes else "",
            isFavorite = durable && saved.isFavorite,
            isWatched = durable && saved.isWatched,
            networkBssid = bssid,
            networkScope = networkScope,
            deviceType = classification.type,
            typeConfidence = classification.confidence,
            typeEvidence = classification.signals,
            httpFingerprint = httpFingerprint,
            protocolEvidence = currentProtocolEvidence,
            isRandomMac = randomMac,
            tags = previous?.tags.orEmpty(),
            auditedPorts = previousEndpoint?.auditedPorts.orEmpty(),
            auditedPortResults = previousEndpoint?.auditedPortResults.orEmpty()
        )
    }

    private companion object { const val MAX_PROTOCOL_EVIDENCE = 32 }

}
