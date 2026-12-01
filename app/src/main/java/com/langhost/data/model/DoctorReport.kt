package com.langhost.data.model

enum class DoctorCheck { OPEN, REFUSED, TIMEOUT, FAILED, UNAVAILABLE, SKIPPED }
enum class DoctorStage { LOCAL, INTERNET, DNS, TLS, COMPLETE }
enum class DoctorFinding { NO_DEFAULT_NETWORK, VPN_ACTIVE, CAPTIVE_PORTAL, WEAK_WIFI, GATEWAY_UNCONFIRMED, GATEWAY_VARIABLE, EXTERNAL_UNCONFIRMED, DNS_SUSPECTED, TLS_UNCONFIRMED, TESTED_PATH_OK, INSUFFICIENT_EVIDENCE }
data class DoctorSample(val status: DoctorCheck, val latencyMs: Long? = null)
data class DoctorDns(val status: DoctorCheck, val latencyMs: Long? = null, val addressCount: Int = 0)
data class DoctorReport(
    val transport: NetworkTransport,
    val signalDbm: Int?,
    val linkSpeedMbps: Int?,
    val validated: Boolean?,
    val captivePortal: Boolean?,
    val gateway: List<DoctorSample> = emptyList(),
    val external: List<DoctorSample> = emptyList(),
    val dns: List<DoctorDns> = emptyList(),
    val tls: DoctorSample = DoctorSample(DoctorCheck.SKIPPED),
    val externalEnabled: Boolean,
    val findings: List<DoctorFinding> = emptyList(),
    val checkedAt: Long = System.currentTimeMillis(),
    val externalSeries: List<DoctorSeries> = emptyList(),
    val archiveFailed: Boolean = false
)

data class DoctorSeries(val target: String, val samples: List<DoctorSample>)
data class DoctorStats(val attempted: Int, val responses: Int, val timeouts: Int, val unavailable: Int,
                       val medianMs: Long?, val spreadMs: Long?)
data class DoctorHistoryEntry(val checkedAt: Long, val externalEnabled: Boolean, val signalDbm: Int?,
                              val gateway: DoctorStats, val findings: List<DoctorFinding>,
                              val targets: List<DoctorTargetHistory> = emptyList())
data class DoctorHistory(val available: Boolean = false, val entries: List<DoctorHistoryEntry> = emptyList())

enum class DoctorFocus { PORTAL, DNS, TLS, LOCAL_LINK, EXTERNAL_PATH, TARGET_SPECIFIC, TESTED_OK, UNKNOWN }
data class DoctorTargetHistory(val target: String, val stats: DoctorStats, val opened: Int)
