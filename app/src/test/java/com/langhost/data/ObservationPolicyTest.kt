package com.langhost.data

import com.langhost.data.model.Device
import org.junit.Assert.*
import org.junit.Test

class ObservationPolicyTest {
    private val device = Device("192.168.1.20", "00:11:22:33:44:55", networkScope = "home", networkBssid = "00:11:22:33:44:66")
    @Test fun historyNeverMixesNetworksMacsOrEndpoints() {
        val id = endpointHistoryId(device)
        assertNotNull(id)
        assertNotEquals(id, endpointHistoryId(device.copy(networkScope = "office")))
        assertNotEquals(id, endpointHistoryId(device.copy(mac = "00:11:22:33:44:77")))
        assertNotEquals(id, endpointHistoryId(device.copy(ip = "192.168.1.21")))
        assertNotEquals(id, endpointHistoryId(device.copy(networkBssid = "00:11:22:33:44:77")))
        assertNull(endpointHistoryId(device.copy(mac = "")))
        assertNull(endpointHistoryId(device.copy(networkBssid = "—")))
    }
    @Test fun ipOnlyObservationCannotBeReusedAfterNewScan() {
        val provisional = device.copy(mac = "", lastSeen = 100)
        assertTrue(sameObservedEndpoint(provisional, provisional))
        assertFalse(sameObservedEndpoint(provisional.copy(lastSeen = 200), provisional))
        assertFalse(sameObservedEndpoint(device, provisional))
    }
    @Test fun watchRequiresBaselineInSameIdentifiedNetwork() {
        val other = device.copy(mac = "00:11:22:33:44:77")
        val confirmed = listOf(device, other, device.copy(mac = ""), device.copy(mac = "00:11:22:33:44:88", isGateway = true))
        assertTrue(newConfirmedDevices("home", device.networkBssid, emptySet(), confirmed).isEmpty())
        assertTrue(newConfirmedDevices("home", device.networkBssid, setOf("00:11:22:33:44:55@office"), confirmed).isEmpty())
        assertEquals(listOf(other), newConfirmedDevices("home", device.networkBssid, setOf(device.stableId), confirmed))
        assertTrue(newConfirmedDevices("home", "—", setOf(device.stableId), confirmed).isEmpty())
    }

    @Test fun persistentCustomizationRequiresIdentifiedNetworkAndMac() {
        assertTrue(canPersistDeviceIdentity(device))
        assertFalse(canPersistDeviceIdentity(device.copy(mac = "")))
        assertFalse(canPersistDeviceIdentity(device.copy(networkBssid = "—")))
        assertFalse(canPersistDeviceIdentity(device.copy(networkScope = "unknown")))
    }
}
