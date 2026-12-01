package com.langhost.data.model

enum class DiscoveryEvidence {
    TCP_RESPONSE,
    NSD_SERVICE_OBSERVATION,
    SSDP_RESPONSE_OBSERVATION,
    HOST_REACHABILITY_PROBE,
    ARP_OBSERVATION,
    LOCAL_INTERFACE,
    GATEWAY_CONFIGURATION,
    UNKNOWN
}

enum class DeviceType {
    PHONE, TABLET, TV, PC, LAPTOP, ROUTER, PRINTER, NAS, CAMERA, IOT, SERVER, UNKNOWN
}

data class Device(
    val ip: String,
    val mac: String = "",
    val hostname: String = "",
    val vendor: String = "",
    val isLocalDevice: Boolean = false,
    val isGateway: Boolean = false,
    val firstSeen: Long = System.currentTimeMillis(),
    /** Most recent observation of this IP/device, including passive ARP-table evidence. */
    val lastSeen: Long = System.currentTimeMillis(),
    /** Most recent positive reachability confirmation; zero means never confirmed. */
    val lastConfirmedOnline: Long = lastSeen,
    /** Source of the latest discovery observation; ARP presence alone is not a reachability proof. */
    val discoveryEvidence: DiscoveryEvidence = DiscoveryEvidence.TCP_RESPONSE,
    val openPorts: List<Int> = emptyList(),
    /** Ports confirmed by the dedicated security-service scan, kept separate from general discovery. */
    val auditedPorts: List<Int> = emptyList(),
    /** Per-port outcomes from the dedicated security audit; unlike openPorts, includes uncertainty. */
    val auditedPortResults: List<PortAuditResult> = emptyList(),
    val osGuess: String = "",
    val nickname: String = "",
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val color: Long? = null,
    val isFavorite: Boolean = false,
    val isWatched: Boolean = false,
    val networkBssid: String = "",
    val networkScope: String = "",
    val deviceType: DeviceType = DeviceType.UNKNOWN,
    /** 0 means the type is unknown; otherwise a conservative heuristic confidence from 45 to 100. */
    val typeConfidence: Int = 0,
    /** Stable, non-sensitive signal identifiers that explain the current type estimate. */
    val typeEvidence: List<String> = emptyList(),
    val httpFingerprint: String = "",
    /** Sanitized DNS-SD/SSDP metadata; never stores raw packets or full LOCATION URLs. */
    val protocolEvidence: List<ProtocolEvidence> = emptyList(),
    val isRandomMac: Boolean = false,
    /** Timestamp of the most recent completed general TCP port scan; zero means never scanned. */
    val portsScannedAt: Long = 0L
) {
    val displayName: String
        get() = when {
            nickname.isNotBlank() -> nickname
            hostname.isNotBlank() && hostname != ip -> hostname
            advertisedName.isNotBlank() -> advertisedName
            advertisedModel.isNotBlank() -> advertisedModel
            vendor.isNotBlank() && vendor != "Random MAC" -> vendor
            else -> ip
        }

    /** Self-reported metadata, never a hostname or stable hardware identity. */
    private val upnpDescriptions: List<ProtocolEvidence>
        get() = protocolEvidence.filter { it.source == ProtocolEvidenceSource.SSDP && it.isUpnpDescription }

    private fun usableAdvertisedLabel(value: String): String {
        val label = ProtocolEvidence.sanitize(value)
        if (label.isBlank() || label == ip || label.startsWith("_") ||
            label.startsWith("uuid:", ignoreCase = true) ||
            label.startsWith("urn:", ignoreCase = true) ||
            label.contains("://") ||
            label.matches(Regex("(?i)[0-9a-f]{12,}|[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) ||
            label.matches(Regex("(?i)([0-9a-f]{2}[:-]){5}[0-9a-f]{2}")) ||
            label.matches(Regex("[0-9]+(\\.[0-9]+){3}")) ||
            label.any { Character.getType(it) == Character.FORMAT.toInt() }) return ""
        return label
    }

    private fun uniqueLabel(values: List<String>): String =
        values.map(::usableAdvertisedLabel).filter { it.isNotBlank() }.distinct().singleOrNull().orEmpty()

    val advertisedManufacturer: String
        get() = uniqueLabel(upnpDescriptions.map { it.manufacturer })

    val advertisedModel: String
        get() = uniqueLabel(upnpDescriptions.map { it.model })

    val advertisedName: String
        get() {
            val names = upnpDescriptions.map { usableAdvertisedLabel(it.friendlyName) }
                .filter { it.isNotBlank() }.distinct()
            if (names.size > 1) return ""
            return names.singleOrNull() ?: uniqueLabel(
                protocolEvidence.filter { it.source == ProtocolEvidenceSource.DNS_SD }.map { it.serviceName }
            )
        }

    val platformEvidence: List<String> get() = PlatformAssessment.assess(hostname, openPorts, httpFingerprint, protocolEvidence).signals
    val virtualHardwareHint: String get() = PlatformAssessment.virtualHint(vendor, mac)

    val isOnline: Boolean
        get() = lastConfirmedOnline > 0L &&
            System.currentTimeMillis() >= lastConfirmedOnline &&
            (System.currentTimeMillis() - lastConfirmedOnline) < 10 * 60 * 1000L

    val stableId: String
        get() = when {
            mac.isNotBlank() && networkScope.isNotBlank() ->
                "${mac.uppercase()}@${networkScope}"
            mac.isNotBlank() -> mac.uppercase()
            networkScope.isNotBlank() -> "ip:${networkScope}:$ip"
            else -> "ip:$ip"
        }

    /** True only when two snapshots describe the same device endpoint on the same network. */
    fun hasSameEndpointAs(other: Device): Boolean =
        stableId == other.stableId && networkScope == other.networkScope && ip == other.ip

    fun withUpdatedPorts(ports: List<Int>): Device {
        val os = guessOs(ports, vendor, hostname, httpFingerprint, protocolEvidence)
        val classification = DeviceTypeClassifier.classify(hostname, vendor, ports, isGateway, httpFingerprint, protocolEvidence)
        return copy(
            openPorts = ports,
            osGuess = os,
            deviceType = classification.type,
            typeConfidence = classification.confidence,
            typeEvidence = classification.signals,
            portsScannedAt = System.currentTimeMillis()
        )
    }

    companion object {
        fun isRandomMacAddress(mac: String): Boolean {
            if (mac.length < 2) return false
            val firstOctet = mac.take(2).toIntOrNull(16) ?: return false
            // IEEE 802 MAC U/L bit (bit 1 of the first octet) marks locally administered addresses.
            return (firstOctet and 0x02) != 0
        }

        @Suppress("UNUSED_PARAMETER")
        fun guessOs(ports: List<Int>, vendor: String, hostname: String,
                    httpFingerprint: String = "", protocolEvidence: List<ProtocolEvidence> = emptyList()): String =
            PlatformAssessment.assess(hostname, ports, httpFingerprint, protocolEvidence).name

        fun guessType(ports: List<Int>, vendor: String, hostname: String, isGateway: Boolean): DeviceType =
            DeviceTypeClassifier.classify(hostname, vendor, ports, isGateway).type
    }
}
