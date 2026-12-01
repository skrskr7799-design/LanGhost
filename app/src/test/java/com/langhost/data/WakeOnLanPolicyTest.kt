package com.langhost.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeOnLanPolicyTest {
    @Test fun limitedBroadcastMapsToActualSubnet() {
        assertEquals("192.168.10.255", localWakeBroadcast("192.168.10.2", "255.255.255.0", "255.255.255.255"))
        assertEquals("10.0.3.255", localWakeBroadcast("10.0.2.20", "255.255.254.0", "10.0.3.255"))
    }
    @Test fun refusesRemoteUnicastInvalidAndPointToPointTargets() {
        assertNull(localWakeBroadcast("192.168.10.2", "255.255.255.0", "192.168.11.255"))
        assertNull(localWakeBroadcast("192.168.10.2", "255.255.255.0", "192.168.10.3"))
        assertNull(localWakeBroadcast("192.168.10.2", "255.255.255.0", "example.com"))
        assertNull(localWakeBroadcast("192.168.10.2", "255.255.255.254", "255.255.255.255"))
        assertNull(localWakeBroadcast("192.168.10.2", "0.0.0.0", "255.255.255.255"))
    }
}
