package com.langhost.data
import com.langhost.data.model.*

internal enum class DriftPriority { REVIEW, INFORMATION }
internal fun driftPriority(kind: BaselineChangeKind): DriftPriority = when(kind) {
    BaselineChangeKind.NEW_CONFIRMED -> DriftPriority.REVIEW
    else -> DriftPriority.INFORMATION
}
internal fun currentDrift(history: NetworkHistory, now: Long): BaselineComparison? {
    if (history.status != HistoryStatus.READY || history.lastWriteFailed) return null
    val comparison = history.baseline ?: return null
    val at = comparison.comparedAt ?: return null
    if (at < comparison.capturedAt && comparison.capturedAt-at > BASELINE_FRESHNESS_MS) return null
    return comparison.takeIf { at > 0 && now >= at && now-at <= BASELINE_FRESHNESS_MS }
}
