package com.langhost.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpnpLocationPolicyTest {
    private val ip = "192.168.1.44"

    @Test
    fun acceptsSameResponder() {
        assertEquals("http://192.168.1.44/device.xml",
            UpnpLocationPolicy.eligible("http://192.168.1.44/device.xml", ip).toString())
        assertEquals(49152, UpnpLocationPolicy.eligible("http://192.168.1.44:49152/root.xml", ip)?.port)
    }

    @Test
    fun rejectsUnsafeOrAmbiguousLocations() {
        listOf(
            "http://192.168.1.1/device.xml",
            "http://127.0.0.1/device.xml",
            "http://169.254.169.254/device.xml",
            "http://example.org/device.xml",
            "http://192.168.1.044/device.xml",
            "http://192.168.1.44.example.org/device.xml",
            "http://192.168.1.44@192.168.1.1/device.xml",
            "http://user:secret@192.168.1.44/device.xml",
            "http://192.168.1.44:/device.xml",
            "http://192.168.1.44:0/device.xml",
            "http://192.168.1.44:65536/device.xml",
            "http://192.168.1.44:0044/device.xml",
            "https://192.168.1.44/device.xml",
            "file:///device.xml",
            "//192.168.1.44/device.xml",
            "http://192.168.1.44/device.xml?token=secret",
            "http://192.168.1.44/device.xml#fragment",
            "http://192.168.1.44/device.xml\r\n"
        ).forEach { assertNull(it, UpnpLocationPolicy.eligible(it, ip)) }
    }

    @Test
    fun rejectsNonPrivateRespondersAndMissingOrOversizedLocations() {
        assertNull(UpnpLocationPolicy.eligible("http://8.8.8.8/device.xml", "8.8.8.8"))
        assertNull(UpnpLocationPolicy.eligible("http://127.0.0.1/device.xml", "127.0.0.1"))
        assertNull(UpnpLocationPolicy.eligible(null, ip))
        assertNull(UpnpLocationPolicy.eligible("http://$ip/" + "a".repeat(2048), ip))
    }
}
