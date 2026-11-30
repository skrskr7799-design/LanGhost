package com.langhost.data
import com.langhost.data.model.WifiNetwork
import org.junit.Assert.*
import org.junit.Test
class WifiSignalHistoryTest {
    private fun ap(at:Long,dbm:Int=-60) = WifiNetwork("Home","aa:bb:cc:dd:ee:ff",dbm,5180,36,"WPA2",true,observedElapsedMs=at)
    @Test fun ignoresCachedDuplicateAndOtherScope() {
        val h = WifiSignalHistory()
        h.observe("a",ap(1000).bssid,listOf(ap(1000)),true,1000)
        h.observe("a",ap(1000).bssid,listOf(ap(1000)),true,2000)
        h.observe("a",ap(1000).bssid,listOf(ap(2000)),false,2000)
        assertEquals(1,h.samples.value.size)
        h.observe("b",ap(1000).bssid,listOf(ap(1000)),false,2000)
        assertTrue(h.samples.value.isEmpty())
    }
    @Test fun computesMedianAndSpread() {
        val samples = listOf(-45,-65,-55).mapIndexed { i,v -> WifiSignalSample("a","b",i.toLong(),v) }
        assertEquals(WifiSignalStats(-55,20),wifiSignalStats(samples))
        assertNull(wifiSignalStats(samples.take(2)))
    }
}
