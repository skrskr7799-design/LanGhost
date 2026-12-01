package com.langhost.ui.screens.device

import com.langhost.data.model.Device
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DiagnosticPanelsTest {
    @Test fun operationPhaseDoesNotTreatFailureAsEmptySuccess() {
        assertEquals(DiagnosticPhase.IDLE, diagnosticPhase(false, false, false))
        assertEquals(DiagnosticPhase.RUNNING, diagnosticPhase(true, false, true))
        assertEquals(DiagnosticPhase.READY, diagnosticPhase(false, false, true))
        assertEquals(DiagnosticPhase.FAILED, diagnosticPhase(false, true, true))
        assertEquals(DiagnosticPhase.FAILED, diagnosticPhase(false, true, false))
    }

    @Test fun metadataAndPortUpdatesKeepDiagnosticIdentity() {
        val device = Device("192.168.1.2", mac = "00:11:22:33:44:55", networkScope = "scope", lastSeen = 100)
        assertEquals(diagnosticEndpointKey(device), diagnosticEndpointKey(device.copy(
            hostname = "TV", openPorts = listOf(80), lastSeen = 200)))
        assertNotEquals(diagnosticEndpointKey(device), diagnosticEndpointKey(device.copy(ip = "192.168.1.3")))
        assertNotEquals(diagnosticEndpointKey(device), diagnosticEndpointKey(device.copy(networkScope = "other")))
        assertNotEquals(diagnosticEndpointKey(device), diagnosticEndpointKey(device.copy(networkBssid = "11:22:33:44:55:66")))
    }

    @Test fun provisionalEndpointDoesNotCarryUiStateToNewObservation() {
        val device = Device("192.168.1.2", lastSeen = 100)
        assertNotEquals(diagnosticEndpointKey(device), diagnosticEndpointKey(device.copy(lastSeen = 200)))
    }
}
