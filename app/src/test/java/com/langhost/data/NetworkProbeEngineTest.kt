package com.langhost.data

import com.langhost.data.model.PortAuditStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

class NetworkProbeEngineTest {
    @Test
    fun discoveryTreatsTcpConnectionRefusedAsPositiveHostEvidence() = runBlocking {
        val closedPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use {
            it.localPort
        }
        val engine = NetworkProbeEngine(
            scanTimeoutMs = { 500 },
            ensureCurrentNetworkScope = {}
        )

        assertTrue(
            "A TCP refusal is a response from the target, not an absent host",
            engine.probeHost("127.0.0.1", 500, intArrayOf(closedPort))
        )
    }

    @Test
    fun onlyExplicitConnectionRefusedIsPositiveEvidence() {
        assertTrue(isConnectionRefused(ConnectException("failed: ECONNREFUSED (Connection refused)")))
        assertTrue(isConnectionRefused(ConnectException("Connection refused")))
        assertTrue(!isConnectionRefused(ConnectException("Network is unreachable")))
        assertTrue(!isConnectionRefused(ConnectException("No route to host")))
        assertTrue(!isConnectionRefused(ConnectException()))
    }

    @Test
    fun securityProbeRecordsOpenPortAndChecksNetworkScope() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val checkpoints = AtomicInteger()
            val engine = NetworkProbeEngine(
                scanTimeoutMs = { 500 },
                ensureCurrentNetworkScope = { scope ->
                    assertEquals("test-network", scope)
                    checkpoints.incrementAndGet()
                }
            )

            val evidence = engine.scanSecurityPortEvidence(
                ip = "127.0.0.1",
                ports = listOf(server.localPort),
                expectedNetworkScope = "test-network"
            )

            assertEquals(1, evidence.size)
            assertEquals(server.localPort, evidence.single().port)
            assertEquals(PortAuditStatus.OPEN, evidence.single().status)
            assertTrue("Expected batch and per-probe scope checkpoints", checkpoints.get() >= 2)
        }
    }

    @Test(expected = CancellationException::class)
    fun securityProbePropagatesNetworkScopeCancellation() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val engine = NetworkProbeEngine(
                scanTimeoutMs = { 500 },
                ensureCurrentNetworkScope = { throw CancellationException("Network changed") }
            )

            engine.scanSecurityPortEvidence(
                ip = "127.0.0.1",
                ports = listOf(server.localPort),
                expectedNetworkScope = "old-network"
            )
            Unit
        }
    }

    @Test
    fun manualProbeReturnsOnlyOpenPortsAndIgnoresInvalidDuplicates() = runBlocking {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val engine = NetworkProbeEngine(
                scanTimeoutMs = { 500 },
                ensureCurrentNetworkScope = {}
            )

            val result = engine.scanPorts(
                ip = "127.0.0.1",
                ports = listOf(server.localPort, server.localPort, 0, 65536),
                expectedNetworkScope = "test-network"
            )

            assertEquals(listOf(server.localPort), result)
        }
    }

    @Test
    fun injectedSocketFactoryIsUsedByAllTcpProbePaths() = runBlocking {
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            val count = AtomicInteger()
            val engine = NetworkProbeEngine({ 500 }, {}, {
                count.incrementAndGet()
                java.net.Socket()
            })
            val port = server.localPort
            assertTrue(engine.probeHost("127.0.0.1", 500, intArrayOf(port)))
            assertEquals(listOf(port), engine.scanPorts("127.0.0.1", listOf(port), "scope"))
            assertEquals(PortAuditStatus.OPEN,
                engine.scanSecurityPortEvidence("127.0.0.1", listOf(port), "scope").single().status)
            assertEquals(3, count.get())
        }
    }

    @Test fun noValidPortsIsUnavailableNotNoResponse() = runBlocking {
        val engine = NetworkProbeEngine({ 500 }, {})
        assertEquals(HostProbeOutcome.UNAVAILABLE, engine.probeHostDetailed("127.0.0.1", 500, intArrayOf(0, 65536)))
    }

    @Test fun timeoutAndRouteFailureHaveDistinctOutcomes() = runBlocking {
        fun engine(error: java.io.IOException) = NetworkProbeEngine({ 500 }, {}, {
            object : java.net.Socket() {
                override fun connect(endpoint: java.net.SocketAddress?, timeout: Int) { throw error }
            }
        })
        assertEquals(HostProbeOutcome.NO_RESPONSE, engine(java.net.SocketTimeoutException()).probeHostDetailed("127.0.0.1", 500, intArrayOf(80)))
        assertEquals(HostProbeOutcome.UNAVAILABLE, engine(java.net.NoRouteToHostException()).probeHostDetailed("127.0.0.1", 500, intArrayOf(80)))
    }
}
