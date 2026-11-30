package com.langhost.data

import com.langhost.data.model.*
import org.junit.Assert.*
import org.junit.Test

class NetworkDoctorPolicyTest {
    private fun report(external: Boolean = true) = DoctorReport(NetworkTransport.WIFI,-55,866,true,false,externalEnabled=external)
    private val open=DoctorSample(DoctorCheck.OPEN,10)
    private val timeout=DoctorSample(DoctorCheck.TIMEOUT)
    @Test fun refusedGatewayIsPositiveNotFailure() {
        val findings=doctorFindings(report(false).copy(gateway=List(3){DoctorSample(DoctorCheck.REFUSED,2)}))
        assertFalse(DoctorFinding.GATEWAY_UNCONFIRMED in findings)
    }
    @Test fun unavailableGatewayDoesNotImplyFailure() {
        assertFalse(DoctorFinding.GATEWAY_UNCONFIRMED in doctorFindings(report(false).copy(gateway=List(3){DoctorSample(DoctorCheck.UNAVAILABLE)})))
    }
    @Test fun repeatedTimeoutAndMixedResponsesAreDifferent() {
        assertTrue(DoctorFinding.GATEWAY_UNCONFIRMED in doctorFindings(report(false).copy(gateway=List(3){timeout})))
        assertTrue(DoctorFinding.GATEWAY_VARIABLE in doctorFindings(report(false).copy(gateway=listOf(timeout,open,timeout))))
    }
    @Test fun dnsSuspicionRequiresExternalOpenAndTwoFailures() {
        val failing=List(2){DoctorDns(DoctorCheck.FAILED)}
        assertTrue(DoctorFinding.DNS_SUSPECTED in doctorFindings(report().copy(external=listOf(open),dns=failing)))
        assertFalse(DoctorFinding.DNS_SUSPECTED in doctorFindings(report().copy(external=listOf(timeout),dns=failing)))
        assertFalse(DoctorFinding.DNS_SUSPECTED in doctorFindings(report().copy(external=listOf(open),dns=List(2){DoctorDns(DoctorCheck.UNAVAILABLE)})))
    }
    @Test fun tlsSuccessAndFailureAreDistinct() {
        val base=report().copy(external=listOf(open),dns=List(2){DoctorDns(DoctorCheck.OPEN,5,1)})
        assertTrue(DoctorFinding.TESTED_PATH_OK in doctorFindings(base.copy(tls=open)))
        assertTrue(DoctorFinding.TLS_UNCONFIRMED in doctorFindings(base.copy(tls=timeout)))
        assertFalse(DoctorFinding.TESTED_PATH_OK in doctorFindings(base.copy(tls=open,captivePortal=true)))
    }
    @Test fun localOnlyDoesNotClaimInternetHealth() {
        assertFalse(DoctorFinding.TESTED_PATH_OK in doctorFindings(report(false).copy(external=listOf(open),dns=List(2){DoctorDns(DoctorCheck.OPEN)},tls=open)))
    }
    @Test fun wifiAndVpnAreSeparateEvidence() {
        assertTrue(DoctorFinding.WEAK_WIFI in doctorFindings(report(false).copy(signalDbm=-80)))
        assertFalse(DoctorFinding.WEAK_WIFI in doctorFindings(report(false).copy(transport=NetworkTransport.VPN,signalDbm=-80)))
        assertTrue(DoctorFinding.VPN_ACTIVE in doctorFindings(report(false).copy(transport=NetworkTransport.VPN)))
    }
}
