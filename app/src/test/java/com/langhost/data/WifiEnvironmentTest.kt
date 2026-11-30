package com.langhost.data
import org.junit.Assert.*
import org.junit.Test
class WifiEnvironmentTest {
    @Test fun ageUsesMonotonicTime() {
        assertEquals(2000L,wifiObservationAge(1000,3000))
        assertNull(wifiObservationAge(4000,3000))
        assertNull(wifiObservationAge(null,3000))
        assertNull(wifiObservationAge(0,3000))
    }
    @Test fun unknownStandardIsNotGuessed() {
        assertNull(wifiStandardLabel(0))
        assertNull(wifiStandardLabel(null))
        assertEquals("Wi-Fi 7",wifiStandardLabel(8))
    }
}
