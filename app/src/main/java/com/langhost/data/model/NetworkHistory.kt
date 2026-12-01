package com.langhost.data.model

data class HistoryScan(
    val finishedAt: Long,
    val checkedIpv4: Int,
    val plannedIpv4: Int,
    val observedIpv4: Int,
    val confirmedIpv4: Int,
    val observedIpv6: Int,
    val confirmedIpv6: Int,
    val partial: Boolean
)

enum class HistoryStatus { READY, UNTRUSTED_NETWORK, UNAVAILABLE }

data class NetworkHistory(
    val status: HistoryStatus = HistoryStatus.UNTRUSTED_NETWORK,
    val scans: List<HistoryScan> = emptyList(),
    val retainedIdentities: Int = 0,
    val totalScans: Int = 0,
    val lastWriteFailed: Boolean = false,
    val events: List<HistoryEvent> = emptyList(),
    val baseline: BaselineComparison? = null
)

enum class HistoryEventKind { NEW_CONFIRMED, ADDRESS_CHANGED }

data class HistoryEvent(
    val kind: HistoryEventKind,
    val at: Long,
    val address: String,
    val previousAddress: String? = null
)

data class DeviceHistoryObservation(
    val at: Long,
    val address: String,
    val confirmed: Boolean,
    val serviceTypes: List<String> = emptyList()
)

data class DeviceServiceCheck(val at: Long, val address: String, val openPorts: List<Int>)

data class DeviceHistory(
    val status: HistoryStatus = HistoryStatus.UNTRUSTED_NETWORK,
    val observations: List<DeviceHistoryObservation> = emptyList(),
    val events: List<HistoryEvent> = emptyList(),
    val serviceChecks: List<DeviceServiceCheck> = emptyList()
)

enum class BaselineChangeKind { NEW_CONFIRMED, ADDRESS_CHANGED, SERVICE_OBSERVED, NOT_RECONFIRMED }

data class BaselineChange(
    val kind: BaselineChangeKind,
    val address: String,
    val previousAddress: String? = null,
    val services: List<String> = emptyList(),
    val identityToken: String? = null
)

data class BaselineComparison(
    val capturedAt: Long,
    val comparedAt: Long?,
    val baselinePartial: Boolean,
    val comparisonPartial: Boolean,
    val baselineCount: Int,
    val currentCount: Int,
    val changes: List<BaselineChange>,
    val totalChanges: Int
)

enum class BaselineAction { SAVED, REMOVED, NO_FRESH_SCAN, LIMIT_REACHED, UNAVAILABLE }
