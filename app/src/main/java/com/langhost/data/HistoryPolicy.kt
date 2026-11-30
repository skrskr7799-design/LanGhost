package com.langhost.data

import com.langhost.data.model.Device
import com.langhost.data.model.NetworkInfo
import com.langhost.data.model.NetworkTransport
import com.langhost.data.model.ScanCoverage
import com.langhost.data.model.Ipv6TcpCheck
import com.langhost.data.network.NetworkIdentity
import com.langhost.data.network.Ipv4Subnet
import java.security.MessageDigest

internal const val MAX_HISTORY_SCANS = 256
internal const val MAX_HISTORY_ENDPOINTS = 2048
internal const val HISTORY_RETENTION_MS = 30L * 24 * 60 * 60 * 1000

/** Weak Ethernet/redacted AP scopes are deliberately not linked across sessions. */
internal fun trustedHistoryScope(network: NetworkInfo): String? {
    if (!network.isConnected || network.transport != NetworkTransport.WIFI ||
        NetworkIdentity.knownBssid(network.bssid) == null) return null
    val scope = NetworkIdentity.observationScopeId(network.ssid, network.gateway, network.ipAddress, network.netmask, network.bssid)
    return scope.takeUnless { it.isBlank() || it == "unknown" }
}

internal data class ArchivedEndpoint(
    val family: Int,
    val address: String,
    val identityId: String?,
    val observedAt: Long,
    val evidence: String,
    val confirmed: Boolean,
    val typeHint: String
)

internal data class HistoryBatch(
    val scope: String,
    val startedAt: Long,
    val finishedAt: Long,
    val coverage: ScanCoverage,
    val endpoints: List<ArchivedEndpoint>,
    val truncated: Boolean
)

internal fun archivedIdentity(device: Device): String? {
    if (!canPersistDeviceIdentity(device) || device.isLocalDevice || device.isGateway) return null
    val mac = MacRegistry.normalizeMac(device.mac) ?: return null
    if (mac.all { it == '0' } || mac.take(2).toInt(16) and 1 != 0) return null
    // A scoped MAC token, not proof of a physical device; locally assigned MACs
    // may rotate or be reused. Never use IP as a durable identity.
    val bytes = "${device.networkScope.length}:${device.networkScope}${mac.length}:$mac".toByteArray(Charsets.UTF_8)
    return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
}

internal fun historyBatch(network: NetworkInfo, coverage: ScanCoverage, observed: List<Device>,
                          observedAt: Long, startedAt: Long, finishedAt: Long): HistoryBatch? {
    val scope = trustedHistoryScope(network) ?: return null
    if (scope != coverage.networkScope || observedAt <= 0 || startedAt <= 0 || finishedAt < startedAt) return null
    val endpoints = observed.asSequence()
        .filter { it.networkScope == scope && it.lastSeen == observedAt && Ipv4Subnet.parseAddress(it.ip) != null }
        .groupBy { it.ip }
        .map { (ip, devices) ->
            val device = devices.first()
            val ids = devices.map { archivedIdentity(it) }.distinct()
            ArchivedEndpoint(4, ip, ids.singleOrNull(), observedAt, device.discoveryEvidence.name,
                devices.any { it.lastConfirmedOnline == observedAt }, device.deviceType.name)
        } + coverage.ipv6.advertisedEndpoints.distinctBy { it.address }.map {
            ArchivedEndpoint(6, it.address, null, observedAt, "DNS_SD:" + it.tcpCheck.name,
                it.tcpCheck == Ipv6TcpCheck.RESPONDED, "UNKNOWN")
        }
    val bounded = endpoints.sortedWith(compareByDescending<ArchivedEndpoint> { it.confirmed }.thenBy { it.family }.thenBy { it.address })
        .take(MAX_HISTORY_ENDPOINTS)
    return HistoryBatch(scope, startedAt, finishedAt, coverage, bounded, endpoints.size > bounded.size)
}
