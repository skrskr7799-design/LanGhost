package com.langhost.data
import com.langhost.data.model.*
import org.junit.Assert.*
import org.junit.Test

class DoctorStatsTest {
    @Test fun countsRefusalAsResponseAndExcludesTimeoutFromLatency() {
        val stats=doctorStats(listOf(DoctorSample(DoctorCheck.OPEN,10),DoctorSample(DoctorCheck.REFUSED,30),DoctorSample(DoctorCheck.TIMEOUT),DoctorSample(DoctorCheck.UNAVAILABLE)))
        assertEquals(DoctorStats(4,2,1,1,20,20),stats)
    }
    @Test fun emptyAndSingleSamplesHaveNoSpread() {
        assertNull(doctorStats(emptyList()).medianMs)
        assertNull(doctorStats(listOf(DoctorSample(DoctorCheck.OPEN,3))).spreadMs)
    }
    @Test fun medianResistsOutlier() {
        assertEquals(5L,doctorStats(listOf(1L,5L,100L).map { DoctorSample(DoctorCheck.OPEN,it) }).medianMs)
    }
    @Test fun skippedAndInvalidLatencyAreNotMeasurements() {
        val stats=doctorStats(listOf(DoctorSample(DoctorCheck.SKIPPED),DoctorSample(DoctorCheck.OPEN,-1)))
        assertEquals(1,stats.attempted)
        assertNull(stats.medianMs)
    }
}
