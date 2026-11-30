package com.langhost.data

import com.langhost.data.model.BaselineChangeKind
import org.junit.Assert.*
import org.junit.Test

class BaselinePolicyTest {
    private fun row(id: String?, address: String, confirmed: Boolean = true, services: List<String> = emptyList()) =
        ArchivedEndpoint(4,address,id,100,"TCP_RESPONSE",confirmed,"PC",services)
    @Test fun excludesProvisionalAndAmbiguousIdentities() {
        val rows = listOf(row(null,"10.0.0.1"),row("a","10.0.0.2"),row("a","10.0.0.3",false),row("b","10.0.0.4",false),row("c","10.0.0.5"))
        assertEquals(setOf("c"),baselineEndpoints(rows).keys)
    }
    @Test fun comparesNewChangedAndUnconfirmedSeparately() {
        val baseline = baselineEndpoints(listOf(row("a","10.0.0.2"),row("b","10.0.0.3")))
        val current = baselineEndpoints(listOf(row("a","10.0.0.4"),row("c","10.0.0.5")))
        val result = compareBaseline(baseline,current,true,false)
        assertEquals(setOf(BaselineChangeKind.ADDRESS_CHANGED,BaselineChangeKind.NEW_CONFIRMED,BaselineChangeKind.NOT_RECONFIRMED),result.map { it.kind }.toSet())
        assertEquals("10.0.0.2",result.single { it.kind == BaselineChangeKind.ADDRESS_CHANGED }.previousAddress)
    }
    @Test fun onlyPositiveAdditionalServiceAnnouncementsAreReported() {
        val baseline = baselineEndpoints(listOf(row("a","10.0.0.2",services=listOf("_ssh._tcp","_ipp._tcp"))))
        val current = baselineEndpoints(listOf(row("a","10.0.0.2",services=listOf("_ssh._tcp","_smb._tcp"))))
        assertEquals(listOf("_smb._tcp"),compareBaseline(baseline,current,true,false).single().services)
        assertTrue(compareBaseline(baseline,current,false,false).isEmpty())
    }
    @Test fun noServiceComparisonAcrossAddressChange() {
        val a=baselineEndpoints(listOf(row("a","10.0.0.2",services=listOf("_ssh._tcp"))))
        val b=baselineEndpoints(listOf(row("a","10.0.0.3",services=listOf("_ipp._tcp"))))
        assertEquals(BaselineChangeKind.ADDRESS_CHANGED,compareBaseline(a,b,true,false).single().kind)
    }
    @Test fun incompleteBaselineDoesNotClaimPreviouslyUnknownDeviceIsNewToNetwork() {
        val a=baselineEndpoints(emptyList())
        val b=baselineEndpoints(listOf(row("a","10.0.0.3")))
        assertEquals(BaselineChangeKind.NEW_CONFIRMED,compareBaseline(a,b,false,true).single().kind)
    }
}
