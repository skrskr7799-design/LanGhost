package com.langhost.data.model

/** IPv6 addresses are observations, not durable device identities or reachability claims. */
data class Ipv6EndpointObservation(
    val address: String,
    val protocolEvidence: List<ProtocolEvidence> = emptyList(),
    val tcpCheck: Ipv6TcpCheck = Ipv6TcpCheck.NOT_RUN
)

data class Ipv6DiscoverySummary(
    val advertisedEndpoints: List<Ipv6EndpointObservation> = emptyList(),
    val status: DiscoverySourceStatus = DiscoverySourceStatus.NOT_RUN
)

/** A TCP refusal is a response, not evidence of an open service. */
enum class Ipv6TcpCheck { NOT_RUN, RESPONDED, NO_RESPONSE, UNAVAILABLE }
