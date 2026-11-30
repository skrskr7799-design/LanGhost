package com.langhost.data

import com.langhost.data.model.DiscoverySourceStatus
import com.langhost.data.model.Ipv6DiscoverySummary
import com.langhost.data.model.Ipv6EndpointObservation
import com.langhost.data.model.Ipv6Prefix
import java.net.Inet6Address
import java.net.InetAddress

/** Numeric literals only: no hostname resolution, brute force or external network probing. */
internal fun parseIpv6Literal(value: String): Inet6Address? {
    val literal = value.substringBefore('%')
    if (':' !in literal || literal.any { it !in "0123456789abcdefABCDEF:." }) return null
    return (runCatching { InetAddress.getByName(literal) }.getOrNull() as? Inet6Address)
        ?.takeUnless { it.isAnyLocalAddress || it.isLoopbackAddress || it.isMulticastAddress }
}

internal fun ipv6PrefixMatches(address: Inet6Address, prefix: Ipv6Prefix): Boolean {
    if (prefix.prefixLength !in 1..128) return false
    val base = parseIpv6Literal(prefix.address) ?: return false
    val a = address.address
    val b = base.address
    val whole = prefix.prefixLength / 8
    val rest = prefix.prefixLength % 8
    if ((0 until whole).any { a[it] != b[it] }) return false
    if (rest == 0) return true
    val mask = (0xff shl (8 - rest)) and 0xff
    return ((a[whole].toInt() xor b[whole].toInt()) and mask) == 0
}

internal fun collectIpv6Observations(
    prefixes: List<Ipv6Prefix>,
    gateways: List<String>,
    interfaceName: String,
    source: DiscoverySourceResult<Set<String>>
): Ipv6DiscoverySummary {
    if (prefixes.isEmpty() || interfaceName.isBlank()) return Ipv6DiscoverySummary()
    val local = (prefixes.map { it.address } + gateways).mapNotNull { parseIpv6Literal(it)?.hostAddress }.toSet()
    val allowedZones = (prefixes.map { it.address } + gateways).mapNotNull {
        it.substringAfter('%', "").takeIf(String::isNotBlank)
    }.toSet() + interfaceName
    val endpoints = linkedMapOf<String, Ipv6EndpointObservation>()
    var truncated = false
    for (raw in source.value) {
        val address = parseIpv6Literal(raw) ?: continue
        val zone = raw.substringAfter('%', "")
        if (zone.isNotEmpty() && zone !in allowedZones) continue
        val normalized = address.hostAddress ?: continue
        if (normalized in local || prefixes.none { ipv6PrefixMatches(address, it) }) continue
        // The scoped DNS-SD adapter supplies observations on the selected Network.
        // Preserve the interface for link-local literals; never probe an unscoped address.
        val key = if (address.isLinkLocalAddress) "$normalized%$interfaceName" else normalized
        val existing = endpoints[key]
        if (existing == null && endpoints.size >= 256) { truncated = true; continue }
        endpoints[key] = Ipv6EndpointObservation(key,
            (existing?.protocolEvidence.orEmpty() + source.protocolEvidenceByIp[raw].orEmpty()).distinct().take(16))
    }
    val status = when {
        truncated -> DiscoverySourceStatus.PARTIAL
        source.status == DiscoverySourceStatus.UNAVAILABLE -> DiscoverySourceStatus.UNAVAILABLE
        source.status == DiscoverySourceStatus.PARTIAL -> DiscoverySourceStatus.PARTIAL
        endpoints.isNotEmpty() -> DiscoverySourceStatus.RESPONDED
        source.status == DiscoverySourceStatus.RESPONDED -> DiscoverySourceStatus.NO_RESPONSES
        else -> source.status
    }
    return Ipv6DiscoverySummary(endpoints.values.toList(), status)
}
