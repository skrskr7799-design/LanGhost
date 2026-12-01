package com.langhost.data

import com.langhost.data.network.Ipv4Subnet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class UpnpDescriptionLoaderTest {
    private fun read(response: String): String? =
        UpnpHttpResponse.read(ByteArrayInputStream(response.toByteArray(Charsets.UTF_8)))
            ?.toString(Charsets.UTF_8)

    @Test
    fun acceptsLengthAndCloseDelimitedReplies() {
        assertEquals("abc", read("HTTP/1.1 200 OK\r\nContent-Length: 3\r\n\r\nabc"))
        assertEquals("abc", read("HTTP/1.0 200 OK\r\n\r\nabc"))
    }

    @Test
    fun rejectsRedirectsInvalidFramingAndUnsupportedEncodings() {
        listOf(
            "HTTP/1.1 302 Found\r\nLocation: http://example.org/\r\n\r\nabc",
            "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nabc",
            "HTTP/1.1 200 OK\r\nContent-Length: 3\r\nContent-Length: 3\r\n\r\nabc",
            "HTTP/1.1 200 OK\r\nContent-Length : 3\r\n\r\nabc",
            "HTTP/1.1 200 OK\r\nContent-Length: 999999\r\n\r\nabc",
            "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n0\r\n\r\n",
            "HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\n\r\nabc",
            "HTTP/1.1 200 OK\n\nabc"
        ).forEach { assertNull(read(it)) }
    }

    @Test
    fun boundsHeaderAndUnframedBody() {
        assertNull(read("HTTP/1.0 200 OK\r\nX-Test: " + "a".repeat(8192) + "\r\n\r\nabc"))
        assertNull(read("HTTP/1.0 200 OK\r\n\r\n" + "a".repeat(UpnpDescriptionParser.MAX_BYTES + 1)))
        assertEquals(UpnpDescriptionParser.MAX_BYTES,
            read("HTTP/1.0 200 OK\r\n\r\n" + "a".repeat(UpnpDescriptionParser.MAX_BYTES))?.length)
    }

    @Test
    fun selectsOnlyUniqueRemoteUsableInSubnetResponders() {
        val subnet = Ipv4Subnet.fromAddressAndNetmask("192.168.1.10", "255.255.255.0")
        fun candidate(ip: String, target: String = ip) = UpnpDescriptionCandidate(ip, "http://$target/device.xml")
        val chosen = selectUpnpDescriptions(listOf(
            candidate("192.168.1.10"), candidate("192.168.1.0"), candidate("192.168.1.255"),
            candidate("192.168.2.44"), candidate("192.168.1.44", "192.168.1.45"),
            candidate("192.168.1.44"), candidate("192.168.1.44"), candidate("192.168.1.45")
        ), subnet)
        assertEquals(listOf("192.168.1.44", "192.168.1.45"), chosen.map { it.first })
        assertEquals(1, selectUpnpDescriptions(listOf(candidate("192.168.1.44"),
            candidate("192.168.1.45")), subnet, limit = 1).size)
        assertEquals(16, selectUpnpDescriptions((20..60).map { candidate("192.168.1.$it") }, subnet).size)
    }
}
