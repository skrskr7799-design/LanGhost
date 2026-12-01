package com.langhost.data
import com.langhost.data.model.WifiNetwork
import org.junit.Assert.*
import org.junit.Test
class WifiRecommendationsTest {
    private val ap = WifiNetwork("Home","aa:bb:cc:dd:ee:ff",-80,2412,1,"WEP",true)
    @Test fun staleDoesNotRecommendChanges() {
        assertFalse(wifiRecommendations(listOf(ap),ap.bssid,emptyList(),false).any { it.review })
    }
    @Test fun currentApWeakAndLegacySecurity() {
        assertEquals(2,wifiRecommendations(listOf(ap),ap.bssid,emptyList(),true).count { it.review })
    }
    @Test fun foreignApDoesNotTriggerSecurityAdvice() {
        assertFalse(wifiRecommendations(listOf(ap),"other",emptyList(),true).any { it.review })
    }
}
