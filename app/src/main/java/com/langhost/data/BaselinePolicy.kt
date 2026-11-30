package com.langhost.data

import com.langhost.data.model.BaselineChange
import com.langhost.data.model.BaselineChangeKind

internal const val MAX_BASELINE_NETWORKS = 16
internal const val BASELINE_FRESHNESS_MS = 15L * 60L * 1000L

internal data class BaselineEndpoint(val identity: String, val address: String, val services: Set<String>)

/** Never resolve a multi-address or passive-only MAC token into a single endpoint. */
internal fun baselineEndpoints(rows: List<ArchivedEndpoint>): Map<String, BaselineEndpoint> =
    rows.filter { it.family == 4 && it.identityId != null }.groupBy { it.identityId!! }
        .mapNotNull { (identity, observations) ->
            val endpoint = observations.singleOrNull()?.takeIf { it.confirmed } ?: return@mapNotNull null
            identity to BaselineEndpoint(identity, endpoint.address, endpoint.serviceTypes.toSet())
        }.toMap()

internal fun compareBaseline(
    baseline: Map<String, BaselineEndpoint>,
    current: Map<String, BaselineEndpoint>,
    allowServiceComparison: Boolean,
    baselinePartial: Boolean
): List<BaselineChange> {
    val changes = mutableListOf<BaselineChange>()
    current.toSortedMap().forEach { (id, endpoint) ->
        val prior = baseline[id]
        if (prior == null) {
            changes += BaselineChange(BaselineChangeKind.NEW_CONFIRMED, endpoint.address, identityToken = id)
        } else if (prior.address != endpoint.address) {
            changes += BaselineChange(BaselineChangeKind.ADDRESS_CHANGED, endpoint.address, prior.address)
        } else if (allowServiceComparison) {
            val added = (endpoint.services - prior.services).sorted()
            if (added.isNotEmpty()) changes += BaselineChange(BaselineChangeKind.SERVICE_OBSERVED, endpoint.address, services = added)
        }
    }
    baseline.toSortedMap().forEach { (id, endpoint) ->
        if (id !in current) changes += BaselineChange(BaselineChangeKind.NOT_RECONFIRMED, endpoint.address)
    }
    return changes.sortedWith(compareBy<BaselineChange> { it.kind.ordinal }.thenBy { it.address })
}
