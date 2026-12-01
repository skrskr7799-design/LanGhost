package com.langhost.data

import com.langhost.data.model.*

internal fun DoctorSample.responded(): Boolean = status == DoctorCheck.OPEN || status == DoctorCheck.REFUSED

internal fun doctorFindings(report: DoctorReport): List<DoctorFinding> {
    val findings = mutableListOf<DoctorFinding>()
    if (report.transport == NetworkTransport.VPN) findings += DoctorFinding.VPN_ACTIVE
    if (report.captivePortal == true) findings += DoctorFinding.CAPTIVE_PORTAL
    if (report.transport == NetworkTransport.WIFI && report.signalDbm != null && report.signalDbm <= -75)
        findings += DoctorFinding.WEAK_WIFI
    val gatewayAttempts = report.gateway.filter { it.status in setOf(DoctorCheck.OPEN,DoctorCheck.REFUSED,DoctorCheck.TIMEOUT) }
    val gatewayResponses = gatewayAttempts.filter { it.responded() }
    if (gatewayAttempts.size >= 2 && gatewayResponses.isEmpty()) findings += DoctorFinding.GATEWAY_UNCONFIRMED
    else if (gatewayAttempts.size >= 3 && gatewayResponses.size in 1 until gatewayAttempts.size)
        findings += DoctorFinding.GATEWAY_VARIABLE
    if (report.externalEnabled) {
        val externalOpen = report.external.any { it.status == DoctorCheck.OPEN }
        if (report.external.isNotEmpty() && !externalOpen &&
            report.external.any { it.status in setOf(DoctorCheck.TIMEOUT,DoctorCheck.REFUSED,DoctorCheck.FAILED) })
            findings += DoctorFinding.EXTERNAL_UNCONFIRMED
        if (externalOpen && report.dns.size >= 2 &&
            report.dns.all { it.status == DoctorCheck.TIMEOUT || it.status == DoctorCheck.FAILED })
            findings += DoctorFinding.DNS_SUSPECTED
        if (report.dns.any { it.status == DoctorCheck.OPEN } && report.tls.status in setOf(DoctorCheck.TIMEOUT,DoctorCheck.FAILED,DoctorCheck.REFUSED))
            findings += DoctorFinding.TLS_UNCONFIRMED
        if (externalOpen && report.dns.all { it.status == DoctorCheck.OPEN } && report.dns.isNotEmpty() &&
            report.tls.status == DoctorCheck.OPEN && report.captivePortal != true)
            findings += DoctorFinding.TESTED_PATH_OK
    }
    if (findings.isEmpty() || findings == listOf(DoctorFinding.VPN_ACTIVE)) findings += DoctorFinding.INSUFFICIENT_EVIDENCE
    return findings
}
