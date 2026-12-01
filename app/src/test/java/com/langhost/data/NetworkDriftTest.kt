package com.langhost.data
import com.langhost.data.model.*
import org.junit.Assert.*
import org.junit.Test
class NetworkDriftTest {
    private val now = 10000000L
    private val baseline = BaselineComparison(now-1000,now,false,false,2,2,emptyList(),0)
    private val history = NetworkHistory(status=HistoryStatus.READY,baseline=baseline)
    @Test fun freshComparisonAccepted() { assertEquals(baseline,currentDrift(history,now)) }
    @Test fun staleAndFutureComparisonsRejected() {
        assertNull(currentDrift(history,now+BASELINE_FRESHNESS_MS+1))
        assertNull(currentDrift(history,now-1))
    }
    @Test fun failedArchiveRejected() { assertNull(currentDrift(history.copy(lastWriteFailed=true),now)) }
    @Test fun addressChangeIsInformational() {
        assertEquals(DriftPriority.INFORMATION,driftPriority(BaselineChangeKind.ADDRESS_CHANGED))
        assertEquals(DriftPriority.REVIEW,driftPriority(BaselineChangeKind.NEW_CONFIRMED))
    }
}
