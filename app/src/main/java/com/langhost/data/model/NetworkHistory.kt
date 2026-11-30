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
    val lastWriteFailed: Boolean = false
)
