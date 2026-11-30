package com.langhost.data
import com.langhost.data.model.*
import org.junit.Assert.*
import org.junit.Test
class DriftIdentityTest {
    @Test fun newDeviceCarriesIdentityNotAddress() {
        val changes = compareBaseline(emptyMap(),mapOf("token" to BaselineEndpoint("token","192.168.1.5",emptySet())),false,false)
        assertEquals("token",changes.single().identityToken)
    }
    @Test fun addressChangeCannotBeAcknowledgedAsNewDevice() {
        val changes = compareBaseline(mapOf("token" to BaselineEndpoint("token","192.168.1.5",emptySet())),mapOf("token" to BaselineEndpoint("token","192.168.1.6",emptySet())),false,false)
        assertNull(changes.single().identityToken)
    }
}
