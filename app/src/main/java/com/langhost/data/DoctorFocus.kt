package com.langhost.data
import com.langhost.data.model.*

internal fun doctorFocus(report: DoctorReport): DoctorFocus {
    val f = doctorFindings(report)
    val targets = report.externalSeries
    val mixed = targets.any { it.samples.any { s -> s.status == DoctorCheck.OPEN } } &&
        targets.any { it.samples.size >= 3 && it.samples.all { s -> s.status == DoctorCheck.TIMEOUT || s.status == DoctorCheck.REFUSED } }
    return when {
        DoctorFinding.CAPTIVE_PORTAL in f -> DoctorFocus.PORTAL
        DoctorFinding.DNS_SUSPECTED in f -> DoctorFocus.DNS
        DoctorFinding.TLS_UNCONFIRMED in f -> DoctorFocus.TLS
        DoctorFinding.WEAK_WIFI in f && DoctorFinding.GATEWAY_VARIABLE in f -> DoctorFocus.LOCAL_LINK
        mixed -> DoctorFocus.TARGET_SPECIFIC
        DoctorFinding.EXTERNAL_UNCONFIRMED in f && report.gateway.any { it.responded() } -> DoctorFocus.EXTERNAL_PATH
        DoctorFinding.TESTED_PATH_OK in f -> DoctorFocus.TESTED_OK
        else -> DoctorFocus.UNKNOWN
    }
}
