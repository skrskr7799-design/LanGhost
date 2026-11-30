package com.langhost.data.model

/** IPv6 addresses are observations, not durable device identities or reachability claims. */
data class Ipv6EndpointObservation(
    val address: String,
    val protocolEvidence: List<ProtocolEvidence> = emptyList()
)

data class Ipv6DiscoverySummary(
    val advertisedEndpoints: List<Ipv6EndpointObservation> = emptyList(),
    val status: DiscoverySourceStatus = DiscoverySourceStatus.NOT_RUN
)
