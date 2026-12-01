package com.langhost.data

import com.langhost.data.model.DiscoverySourceStatus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException

class AndroidSsdpDiscoveryTest {
    @Test
    fun acceptsValidUpnpDiscoveryResponse() {
        val response = (
            "HTTP/1.1 200 OK\r\n" +
                "CACHE-CONTROL: max-age=120\r\n" +
                "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
                "USN: uuid:device-123::urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
            ).toByteArray(Charsets.US_ASCII)

        assertTrue(SsdpResponseParser.isValidResponse(response, response.size))
    }

    @Test
    fun acceptsValidResponseWithLocationInsteadOfUsnAndCaseInsensitiveHeaders() {
        val response = (
            "HTTP/1.1 200 OK\r\n" +
                "sT: upnp:rootdevice\r\n" +
                "lOcAtIoN: http://192.168.1.1:1900/device.xml\r\n\r\n"
            ).toByteArray(Charsets.US_ASCII)

        assertTrue(SsdpResponseParser.isValidResponse(response, response.size))
    }

    @Test
    fun rejectsInvalidLengthAndResponsesMissingIdentityHeaders() {
        val validStatusOnly = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=10\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)
        val validStatusAndStOnly = "HTTP/1.1 200 OK\r\nST: ssdp:all\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)
        val response = "HTTP/1.1 200 OK\r\nST: ssdp:all\r\nUSN: uuid:x\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)

        assertFalse(SsdpResponseParser.isValidResponse(response, 0))
        assertFalse(SsdpResponseParser.isValidResponse(response, response.size + 1))
        assertFalse(SsdpResponseParser.isValidResponse(validStatusOnly, validStatusOnly.size))
        assertFalse(SsdpResponseParser.isValidResponse(validStatusAndStOnly, validStatusAndStOnly.size))
    }

    @Test
    fun rejectsNonSuccessAndMalformedResponses() {
        val notFound = "HTTP/1.1 404 Not Found\r\nST: ssdp:all\r\nUSN: uuid:x\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)
        val invalidStatus = "HTTP/1.1 2000 OK\r\nST: ssdp:all\r\nUSN: uuid:x\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)
        val missingHeaders = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=10\r\n\r\n"
            .toByteArray(Charsets.US_ASCII)

        assertFalse(SsdpResponseParser.isValidResponse(notFound, notFound.size))
        assertFalse(SsdpResponseParser.isValidResponse(invalidStatus, invalidStatus.size))
        assertFalse(SsdpResponseParser.isValidResponse(missingHeaders, missingHeaders.size))
    }

    @Test
    fun duplicateLocationHeadersNeverProduceDescriptionTarget() {
        val packet = ("HTTP/1.1 200 OK\r\nST: upnp:rootdevice\r\n" +
            "LOCATION: http://192.168.1.44/a.xml\r\n" +
            "Location: http://192.168.1.44/b.xml\r\n\r\n").toByteArray()
        val parsed = requireNotNull(SsdpResponseParser.parseWithLocation(packet, packet.size))
        assertEquals(null, parsed.location)
        assertTrue(SsdpResponseParser.isValidResponse(packet, packet.size))
    }

    private val responder = InetAddress.getByName("192.168.1.44")
    private val validPacket = (
        "HTTP/1.1 200 OK\r\n" +
            "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
            "USN: uuid:living-room-speaker\r\n\r\n"
        ).toByteArray(Charsets.US_ASCII)

    @Test
    fun receiveLoopKeepsResponderWhenSocketFailsAfterAValidReply() = runBlocking {
        val results = SsdpDiscoveryResults()
        var calls = 0

        runSsdpReceiveLoop(
            results = results,
            deadlineNanos = 10,
            nowNanos = { 0L },
            receive = {
                calls++
                if (calls == 1) SsdpReceivedDatagram(responder, validPacket, validPacket.size)
                else throw IOException("simulated socket failure")
            }
        )

        assertEquals(setOf("192.168.1.44"), results.snapshot())
        assertEquals(DiscoverySourceStatus.PARTIAL, results.status())
        assertEquals(1, results.protocolEvidenceByIp().getValue("192.168.1.44").size)
    }

    @Test
    fun receiveLoopReportsUnavailableWhenSocketFailsBeforeAnyReply() = runBlocking {
        val results = SsdpDiscoveryResults()

        runSsdpReceiveLoop(
            results = results,
            deadlineNanos = 10,
            nowNanos = { 0L },
            receive = { throw IOException("simulated socket failure") }
        )

        assertTrue(results.snapshot().isEmpty())
        assertEquals(DiscoverySourceStatus.UNAVAILABLE, results.status())
    }

    @Test
    fun receiveLoopContinuesAfterExpectedTimeoutAndIgnoresMalformedPackets() = runBlocking {
        val results = SsdpDiscoveryResults()
        var clockReads = 0
        var receives = 0

        runSsdpReceiveLoop(
            results = results,
            deadlineNanos = 10,
            nowNanos = {
                clockReads++
                if (clockReads < 4) 0L else 10L
            },
            receive = {
                receives++
                when (receives) {
                    1 -> throw SocketTimeoutException("expected receive timeout")
                    2 -> SsdpReceivedDatagram(responder, byteArrayOf(1, 2, 3), 3)
                    else -> SsdpReceivedDatagram(responder, validPacket, validPacket.size)
                }
            }
        )

        assertEquals(3, receives)
        assertEquals(setOf("192.168.1.44"), results.snapshot())
        assertEquals(DiscoverySourceStatus.RESPONDED, results.status())
    }


    @Test
    fun transportFactoryFailureIsReportedAsUnavailable() = runBlocking {
        val results = SsdpDiscoveryResults()
        var sessionStarted = false

        runSsdpTransportFactorySession(
            results = results,
            createTransport = { throw IOException("socket creation failed") }
        ) {
            sessionStarted = true
        }

        assertFalse(sessionStarted)
        assertEquals(DiscoverySourceStatus.UNAVAILABLE, results.status())
    }

    @Test
    fun transportFactoryRunsSessionForCreatedTransport() = runBlocking {
        val results = SsdpDiscoveryResults()
        var receivedTransport = ""

        runSsdpTransportFactorySession(
            results = results,
            createTransport = { "socket" }
        ) { transport ->
            receivedTransport = transport
        }

        assertEquals("socket", receivedTransport)
        assertEquals(DiscoverySourceStatus.NO_RESPONSES, results.status())
    }

    @Test
    fun transportSessionPreparesBeforeSendingAndAlwaysCloses() = runBlocking {
        val results = SsdpDiscoveryResults()
        val events = mutableListOf<String>()

        runSsdpTransportSession(
            results = results,
            deadlineNanos = 0,
            prepare = { events += "prepare" },
            sendSearch = { events += "send" },
            receive = { error("receive must not run after an empty deadline") },
            close = { events += "close" }
        )

        assertEquals(listOf("prepare", "send", "close"), events)
        assertEquals(DiscoverySourceStatus.NO_RESPONSES, results.status())
    }

    @Test
    fun transportSessionClosesWhenPreparationFailsAndDoesNotSend() = runBlocking {
        val results = SsdpDiscoveryResults()
        val events = mutableListOf<String>()

        runSsdpTransportSession(
            results = results,
            deadlineNanos = 10,
            prepare = {
                events += "prepare"
                throw IOException("bind failed")
            },
            sendSearch = { events += "send" },
            receive = { error("receive must not run") },
            close = { events += "close" }
        )

        assertEquals(listOf("prepare", "close"), events)
        assertEquals(DiscoverySourceStatus.UNAVAILABLE, results.status())
    }

    @Test
    fun transportSessionClosesAndPropagatesCancellation() = runBlocking {
        val results = SsdpDiscoveryResults()
        val events = mutableListOf<String>()

        try {
            runSsdpTransportSession(
                results = results,
                deadlineNanos = Long.MAX_VALUE,
                prepare = { events += "prepare" },
                sendSearch = { events += "send" },
                receive = {
                    events += "receive"
                    throw kotlinx.coroutines.CancellationException("cancel scan")
                },
                close = { events += "close" }
            )
            throw AssertionError("Cancellation must propagate")
        } catch (_: kotlinx.coroutines.CancellationException) {
            // Expected: cancellation is not converted into source unavailability.
        }

        assertEquals(listOf("prepare", "send", "receive", "close"), events)
        assertEquals(DiscoverySourceStatus.NO_RESPONSES, results.status())
    }

}
