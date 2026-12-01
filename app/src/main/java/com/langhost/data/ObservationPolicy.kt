package com.langhost.data

import com.langhost.data.model.Device
import com.langhost.data.network.NetworkIdentity
import java.security.MessageDigest

data class DiscoveryScanResult(
    val devices: List<Device>,
    val newConfirmedDevices: List<Device>
)

/** IP-only records identify an observation, not a physical device. */
internal fun sameObservedEndpoint(current: Device, expected: Device): Boolean =
    current.hasSameEndpointAs(expected) &&
        (current.mac.isNotBlank() || current.lastSeen == expected.lastSeen)

/** A MAC without a visible AP identity is not enough for durable cross-session personalization. */
internal fun canPersistDeviceIdentity(device: Device): Boolean =
    device.mac.isNotBlank() && device.networkScope.isNotBlank() && device.networkScope != "unknown" &&
        NetworkIdentity.knownBssid(device.networkBssid) != null

/** Only durable, AP-scoped endpoints may accumulate history across sessions. */
internal fun endpointHistoryId(device: Device): String? {
    val bssid = NetworkIdentity.knownBssid(device.networkBssid) ?: return null
    if (device.mac.isBlank() || device.networkScope.isBlank() || device.networkScope == "unknown") return null
    val parts = listOf(device.networkScope, bssid, device.mac.uppercase(java.util.Locale.ROOT), device.ip)
    val raw = parts.joinToString("") { "${it.length}:$it" }
    return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

/** A first scan is a baseline, not an intrusion alert. No identity assertion from IP alone. */
internal fun newConfirmedDevices(scope: String, bssid: String, knownBefore: Set<String>, confirmed: List<Device>): List<Device> {
    if (NetworkIdentity.knownBssid(bssid) == null || scope.isBlank() || scope == "unknown") return emptyList()
    if (knownBefore.none { it.endsWith("@$scope") && !it.startsWith("ip:") }) return emptyList()
    return confirmed.filter {
        it.networkScope == scope && it.mac.isNotBlank() && !it.isLocalDevice && !it.isGateway &&
            it.stableId !in knownBefore
    }.distinctBy { it.stableId }
}
