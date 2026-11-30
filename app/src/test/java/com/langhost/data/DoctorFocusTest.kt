package com.langhost.data
import com.langhost.data.model.*
import org.junit.Assert.*
import org.junit.Test

class DoctorFocusTest {
    private val open = DoctorSample(DoctorCheck.OPEN,10)
    private val timeout = DoctorSample(DoctorCheck.TIMEOUT)
    private val base = DoctorReport(NetworkTransport.WIFI,-50,100,true,false,externalEnabled=true)
    @Test fun dnsTakesPriorityOverWeakSignal() {
        assertEquals(DoctorFocus.DNS,doctorFocus(base.copy(signalDbm=-80,external=listOf(open),dns=List(2){DoctorDns(DoctorCheck.FAILED)})))
    }
    @Test fun portalTakesPriority() {
        assertEquals(DoctorFocus.PORTAL,doctorFocus(base.copy(captivePortal=true,external=listOf(open),dns=List(2){DoctorDns(DoctorCheck.FAILED)})))
    }
    @Test fun gatewayTimeoutAloneIsNotLocalDiagnosis() {
        assertEquals(DoctorFocus.UNKNOWN,doctorFocus(base.copy(gateway=List(5){timeout})))
    }
    @Test fun weakSignalAndMixedGatewayResponsesSuggestLocalLink() {
        assertEquals(DoctorFocus.LOCAL_LINK,doctorFocus(base.copy(signalDbm=-80,gateway=listOf(open,timeout,timeout))))
    }
    @Test fun differentTargetsAreNotGeneralOutage() {
        assertEquals(DoctorFocus.TARGET_SPECIFIC,doctorFocus(base.copy(external=listOf(open,timeout),externalSeries=listOf(DoctorSeries("a",List(3){open}),DoctorSeries("b",List(3){timeout})))))
    }
    @Test fun unavailableTargetIsNotEvidenceOfFiltering() {
        assertEquals(DoctorFocus.UNKNOWN,doctorFocus(base.copy(external=listOf(open),externalSeries=listOf(DoctorSeries("a",List(3){open}),DoctorSeries("b",List(3){DoctorSample(DoctorCheck.UNAVAILABLE)})))))
    }
}
