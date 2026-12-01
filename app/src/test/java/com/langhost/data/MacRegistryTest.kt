package com.langhost.data

import org.junit.Assert.*
import org.junit.Test

class MacRegistryTest {
    private val registry = MacRegistry.read("""
        # fixture
        001122	General registrant
        0011223	Medium registrant
        001122345	Small registrant
    """.trimIndent().reader())

    @Test fun longestPrefixWinsAcrossAllThreeRegistries() {
        assertEquals(MacAssignment("Small registrant", 36), registry.lookup("00:11:22:34:5A:BC"))
        assertEquals(MacAssignment("Medium registrant", 28), registry.lookup("00-11-22-3F-00-00"))
        assertEquals(MacAssignment("General registrant", 24), registry.lookup("001122900000"))
    }

    @Test fun localMulticastInvalidAndUnknownAddressesHaveNoRegistrant() {
        for (mac in listOf("02:11:22:34:5A:BC", "01:11:22:34:5A:BC", "00:00:00:00:00:00",
            "00:11:22", "0011-2234:5ABC", "FF:FF:FF:FF:FF:FF", "00:44:55:66:77:88")) assertNull(registry.lookup(mac))
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicatePrefixRejected() {
        MacRegistry.read("001122\tOne\n001122\tTwo".reader())
    }

    @Test fun oldFallbackRemainsUsable() {
        assertEquals(MacAssignment("VMware", 24), MacRegistry.fromLegacy(mapOf("00:50:56" to "VMware")).lookup("00:50:56:12:34:56"))
    }
}
