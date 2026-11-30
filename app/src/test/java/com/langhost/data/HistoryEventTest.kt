package com.langhost.data

import com.langhost.data.model.*
import org.junit.Assert.*
import org.junit.Test

class HistoryEventTest {
    private fun row(address: String, id: String? = "id", confirmed: Boolean = true) =
        ArchivedEndpoint(4,address,id,100,"TCP_RESPONSE",confirmed,"PC")

    @Test fun firstScanDoesNotGenerateEvents() {
        assertTrue(historyEvents(false,emptyMap(),emptySet(),listOf(row("10.0.0.2"))).isEmpty())
    }

    @Test fun firstConfirmedAfterBaselineIsNewButReturningKnownIsNot() {
        assertEquals(HistoryEventKind.NEW_CONFIRMED,historyEvents(true,emptyMap(),emptySet(),listOf(row("10.0.0.2"))).single().kind)
        assertTrue(historyEvents(true,emptyMap(),setOf("id"),listOf(row("10.0.0.2"))).isEmpty())
    }

    @Test fun singleConfirmedAddressChangeIsRecorded() {
        val event = historyEvents(true,mapOf("id" to setOf("10.0.0.2")),setOf("id"),listOf(row("10.0.0.3"))).single()
        assertEquals(HistoryEventKind.ADDRESS_CHANGED,event.kind)
        assertEquals("10.0.0.2",event.previousAddress)
        assertEquals("10.0.0.3",event.address)
    }

    @Test fun ambiguousPassiveAndMissingEndpointsNeverTriggerChanges() {
        assertTrue(historyEvents(true,mapOf("id" to setOf("10.0.0.2")),setOf("id"),listOf(row("10.0.0.3"),row("10.0.0.4",confirmed=false))).isEmpty())
        assertTrue(historyEvents(true,mapOf("id" to setOf("10.0.0.2","10.0.0.4")),setOf("id"),listOf(row("10.0.0.3"))).isEmpty())
        assertTrue(historyEvents(true,emptyMap(),emptySet(),listOf(row("10.0.0.3",null),row("10.0.0.4",confirmed=false))).isEmpty())
        assertTrue(historyEvents(true,mapOf("id" to setOf("10.0.0.2")),setOf("id"),emptyList()).isEmpty())
    }

    @Test fun onlyValidatedProtocolTypeTokensAreStored() {
        val data = listOf(ProtocolEvidence(ProtocolEvidenceSource.DNS_SD,serviceType="_IPP._tcp.local.",serviceName="private"),
            ProtocolEvidence(ProtocolEvidenceSource.DNS_SD,serviceType="_ipp._tcp."),
            ProtocolEvidence(ProtocolEvidenceSource.DNS_SD,serviceType="http://private.local"),
            ProtocolEvidence(ProtocolEvidenceSource.SSDP,serviceType="_ssh._tcp"))
        assertEquals(listOf("_ipp._tcp"),serviceTypeTokens(data))
    }
}
