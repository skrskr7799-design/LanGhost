package com.langhost.ui.screens.dashboard
import org.junit.Assert.*
import org.junit.Test
class RadarCapacityTest {
 @Test fun narrowRadarDoesNotOverlapCenter() { assertEquals(0,radarCapacity(59f)) }
 @Test fun regularRadarSupportsEightNodes() { assertEquals(8,radarCapacity(100f)) }
 @Test fun smallerRadarReducesNodes() { assertTrue(radarCapacity(65f) in 2..7) }
}
