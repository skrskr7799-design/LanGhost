package com.langhost.data

import com.langhost.data.model.ScanCoverage
import com.langhost.data.model.DiscoverySourceStatus
import com.langhost.data.network.Ipv4Subnet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Platform-independent subnet discovery orchestration.
 *
 * ARP entries are supplied by the platform layer, while candidate generation,
 * bounded probing, evidence merging and coverage accounting stay deterministic
 * and independently testable.
 */
internal class NetworkDiscoveryEngine(
    private val probeHost: suspend (ip: String, budgetMs: Int) -> Boolean,
    private val ensureCurrentNetworkScope: suspend (expectedScope: String) -> Unit,
    private val detailedProbe: (suspend (String, Int) -> HostProbeOutcome)? = null
) {
    suspend fun discover(
        localIp: String,
        gateway: String,
        netmask: String,
        arpEntries: Map<String, String>,
        networkScope: String,
        timeoutMs: Int,
        maxTargets: Int,
        maxConcurrency: Int,
        refreshArpEntries: suspend () -> Map<String, String> = { emptyMap() },
        discoverNsdServiceIps: suspend () -> DiscoverySourceResult<Set<String>> = { DiscoverySourceResult(emptySet(), DiscoverySourceStatus.NOT_RUN) },
        discoverSsdpServiceIps: suspend () -> DiscoverySourceResult<Set<String>> = { DiscoverySourceResult(emptySet(), DiscoverySourceStatus.NOT_RUN) },
        discoverHostReachabilityIps: suspend (List<String>) -> DiscoverySourceResult<Set<String>> = { DiscoverySourceResult(emptySet(), DiscoverySourceStatus.NOT_RUN) },
        ipv6Prefixes: List<com.langhost.data.model.Ipv6Prefix> = emptyList(),
        ipv6Gateways: List<String> = emptyList(),
        interfaceName: String = "",
        onProgress: (com.langhost.data.model.ScanStage, Int, Int) -> Unit = { _, _, _ -> }
    ): NetworkDiscoverySnapshot {
        require(maxTargets >= 0) { "maxTargets must not be negative" }
        require(maxConcurrency > 0) { "maxConcurrency must be positive" }

        val subnet = runCatching {
            require(localIp != "0.0.0.0" && netmask != "0.0.0.0")
            Ipv4Subnet.fromAddressAndNetmask(localIp, netmask)
        }.getOrNull()

        // ARP tables can contain entries for other interfaces and subnets.
        val scopedArpEntries = subnet?.let { currentSubnet ->
            arpEntries.filterKeys(currentSubnet::isUsableHost)
        }.orEmpty()

        val candidates = subnet?.let { prioritizedCandidates(it, localIp, gateway, scopedArpEntries.keys, maxTargets) }.orEmpty()
        return coroutineScope {
        // Protocol listeners start immediately, while bounded TCP probing is in progress.
        val nsdJob = async { optionalSource(subnet != null || ipv6Prefixes.isNotEmpty(), discoverNsdServiceIps) }
        val ssdpJob = async { optionalSource(subnet != null, discoverSsdpServiceIps) }
        val tcp = HostDiscovery.discoverDetailed(
            candidates = candidates,
            localIp = localIp,
            maxConcurrency = maxConcurrency,
            timeoutMs = timeoutMs,
            beforeBatch = { ensureCurrentNetworkScope(networkScope) },
            onProgress = { retry, done, total -> onProgress(
                if (retry) com.langhost.data.model.ScanStage.TCP_RETRY else com.langhost.data.model.ScanStage.TCP_FIRST_PASS, done, total) },
            probe = detailedProbe ?: { ip, budget ->
                if (probeHost(ip, budget)) HostProbeOutcome.RESPONDED else HostProbeOutcome.NO_RESPONSE
            }
        )
        val discoveredIps = tcp.responsiveIps
        // TCP connection attempts also trigger kernel neighbor resolution for candidate IPs.
        // Re-read the active interface's ARP table afterwards so hosts that answer ARP but
        // expose none of the probed TCP services are not silently omitted from inventory.
        // Scope checks on both sides prevent evidence from a previous network being committed.
        ensureCurrentNetworkScope(networkScope)
        onProgress(com.langhost.data.model.ScanStage.SUPPLEMENTAL, 0, 0)
        val supplemental = coroutineScope {
            val arpRefresh = async { refreshArpEntries() }
            val reachabilityDiscovery = async {
                try {
                    val unresolved = candidates.filter { it != localIp && it !in discoveredIps }
                    if (subnet != null && unresolved.isNotEmpty()) {
                        discoverHostReachabilityIps(unresolved)
                    } else DiscoverySourceResult(emptySet(), DiscoverySourceStatus.NOT_RUN)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The platform reachability API is best-effort and may be unavailable.
                    DiscoverySourceResult(emptySet(), DiscoverySourceStatus.UNAVAILABLE)
                }
            }
            SupplementalDiscoveryResults(
                arpEntries = arpRefresh.await(),
                nsd = nsdJob.await(),
                ssdp = ssdpJob.await(),
                reachability = reachabilityDiscovery.await()
            )
        }
        ensureCurrentNetworkScope(networkScope)
        val scopedNsdServiceIps = subnet?.let { currentSubnet ->
            supplemental.nsd.value.asSequence().filter(currentSubnet::isUsableHost).take(MAX_NSD_HOSTS).toSet()
        }.orEmpty()
        val scopedSsdpServiceIps = subnet?.let { currentSubnet ->
            supplemental.ssdp.value.asSequence().filter(currentSubnet::isUsableHost).take(MAX_SSDP_HOSTS).toSet()
        }.orEmpty()
        val scopedReachabilityIps = subnet?.let { currentSubnet ->
            supplemental.reachability.value.asSequence().filter(currentSubnet::isUsableHost)
                .take(MAX_REACHABILITY_HOSTS).toSet()
        }.orEmpty()
        val allArpEntries = (scopedArpEntries + (subnet?.let { currentSubnet ->
            supplemental.arpEntries.filterKeys(currentSubnet::isUsableHost)
        }.orEmpty()))
        val endpoints = (allArpEntries.keys + discoveredIps + scopedNsdServiceIps + scopedSsdpServiceIps + scopedReachabilityIps + setOf(localIp, gateway).filter {
            it != "0.0.0.0" && it != "—" && it.isNotBlank()
        }).toCollection(LinkedHashSet())

        val ipv6 = collectIpv6Observations(ipv6Prefixes, ipv6Gateways, interfaceName, supplemental.nsd)
        val coverage = ScanCoverage(
            subnetCidr = subnet?.let { "${it.networkAddressString()}/${it.prefixLength}" }.orEmpty(),
            checkedAddresses = tcp.checkedAddresses,
            plannedAddresses = candidates.size,
            tcpCheckedAddresses = tcp.tcpCheckedAddresses,
            unavailableAddresses = tcp.unavailableAddresses,
            hostProbeAttempts = tcp.hostAttempts,
            totalUsableAddresses = subnet?.usableHostCount ?: 0L,
            truncated = subnet != null && tcp.checkedAddresses.toLong() < subnet.usableHostCount,
            networkScope = networkScope,
            arpObservedHosts = allArpEntries.size,
            tcpResponsiveHosts = (discoveredIps - localIp).size,
            dnsSdResolvedHosts = scopedNsdServiceIps.size,
            ssdpResponsiveHosts = scopedSsdpServiceIps.size,
            reachabilityResponsiveHosts = scopedReachabilityIps.size,
            dnsSdStatus = supplemental.nsd.status,
            ipv6 = ipv6,
            ssdpStatus = supplemental.ssdp.status,
            reachabilityStatus = supplemental.reachability.status,
            tcpStatus = when {
                subnet == null || candidates.none { it != localIp } -> DiscoverySourceStatus.NOT_RUN
                tcp.tcpCheckedAddresses == 0 -> DiscoverySourceStatus.UNAVAILABLE
                tcp.unavailableAddresses > 0 -> DiscoverySourceStatus.PARTIAL
                (discoveredIps - localIp).isNotEmpty() -> DiscoverySourceStatus.RESPONDED
                else -> DiscoverySourceStatus.NO_RESPONSES
            }
        )

        NetworkDiscoverySnapshot(
            ips = endpoints,
            // HostDiscovery includes the local address without probing it; it is not a TCP response.
            tcpResponsiveIps = discoveredIps - localIp,
            arpAddresses = allArpEntries,
            nsdServiceIps = scopedNsdServiceIps,
            ssdpServiceIps = scopedSsdpServiceIps,
            hostReachabilityIps = scopedReachabilityIps,
            coverage = coverage,
            protocolEvidenceByIp = (supplemental.nsd.protocolEvidenceByIp.filterKeys { it in scopedNsdServiceIps }.entries +
                supplemental.ssdp.protocolEvidenceByIp.filterKeys { it in scopedSsdpServiceIps }.entries)
                .groupBy({ it.key }, { it.value })
                .filterKeys { it in scopedNsdServiceIps || it in scopedSsdpServiceIps }
                .mapValues { (_, evidenceLists) ->
                    evidenceLists.flatten().distinct()
                        .sortedByDescending { it.isUpnpDescription }
                        .take(MAX_PROTOCOL_EVIDENCE_PER_HOST)
                }
        )
        }
    }
}

private suspend fun optionalSource(enabled: Boolean, discover: suspend () -> DiscoverySourceResult<Set<String>>): DiscoverySourceResult<Set<String>> {
    if (!enabled) return DiscoverySourceResult(emptySet(), DiscoverySourceStatus.NOT_RUN)
    return try { discover() } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { DiscoverySourceResult(emptySet(), DiscoverySourceStatus.UNAVAILABLE) }
}

/** Prioritize local address, gateway and known neighbors without exceeding the same hard cap. */
internal fun prioritizedCandidates(subnet: Ipv4Subnet, local: String, gateway: String, neighbors: Set<String>, limit: Int): List<String> {
    require(limit >= 0)
    if (limit == 0) return emptyList()
    return sequenceOf(local, gateway).plus(neighbors.asSequence().sortedBy { Ipv4Subnet.parseAddress(it) ?: Long.MAX_VALUE })
        .plus(subnet.hostAddresses(limit, local).asSequence())
        .filter(subnet::isUsableHost).distinct().take(limit).toList()
}

private const val MAX_NSD_HOSTS = 256
private const val MAX_SSDP_HOSTS = 256
private const val MAX_REACHABILITY_HOSTS = 1_024
private const val MAX_PROTOCOL_EVIDENCE_PER_HOST = 24

private data class SupplementalDiscoveryResults(
    val arpEntries: Map<String, String>,
    val nsd: DiscoverySourceResult<Set<String>>,
    val ssdp: DiscoverySourceResult<Set<String>>,
    val reachability: DiscoverySourceResult<Set<String>>
)

internal data class NetworkDiscoverySnapshot(
    val ips: Set<String>,
    /** Hosts with a positive TCP connection response during this scan. */
    val tcpResponsiveIps: Set<String>,
    val arpAddresses: Map<String, String>,
    /** Hosts that resolved a supported DNS-SD service during this scan. */
    val nsdServiceIps: Set<String>,
    /** Hosts that returned a valid SSDP/UPnP discovery response. */
    val ssdpServiceIps: Set<String>,
    /** Hosts confirmed by the interface-bound best-effort reachability probe. */
    val hostReachabilityIps: Set<String>,
    val coverage: ScanCoverage,
    /** Sanitized DNS-SD/SSDP metadata keyed by an in-subnet IPv4 endpoint. */
    val protocolEvidenceByIp: Map<String, List<com.langhost.data.model.ProtocolEvidence>> = emptyMap()
)
