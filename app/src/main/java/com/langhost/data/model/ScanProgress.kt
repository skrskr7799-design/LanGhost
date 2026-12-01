package com.langhost.data.model

enum class ScanStage {
    IDLE, PREPARING, TCP_FIRST_PASS, TCP_RETRY, SUPPLEMENTAL, IPV6_VERIFY, ENRICHING,
    FINALIZING, COMPLETED, CANCELLING, CANCELLED, NETWORK_CHANGED, UNAVAILABLE, FAILED
}

data class ScanProgress(
    val stage: ScanStage = ScanStage.IDLE,
    val completed: Int = 0,
    val total: Int = 0
) {
    val running: Boolean get() = stage in setOf(
        ScanStage.PREPARING, ScanStage.TCP_FIRST_PASS, ScanStage.TCP_RETRY,
        ScanStage.SUPPLEMENTAL, ScanStage.IPV6_VERIFY, ScanStage.ENRICHING, ScanStage.FINALIZING, ScanStage.CANCELLING
    )
    val canCancel: Boolean get() = running && stage != ScanStage.FINALIZING && stage != ScanStage.CANCELLING
}
