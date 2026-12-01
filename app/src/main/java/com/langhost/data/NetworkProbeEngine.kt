package com.langhost.data

import com.langhost.data.model.PortAuditResult
import com.langhost.data.model.PortAuditStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.Inet6Address
import java.util.concurrent.TimeUnit

/**
 * Owns bounded TCP probing mechanics. Repository policy (active network identity and
 * scan configuration) is supplied through callbacks, keeping this engine independent
 * from Android Context and persistence.
 */
internal class NetworkProbeEngine(
    private val scanTimeoutMs: suspend () -> Int,
    private val ensureCurrentNetworkScope: suspend (String) -> Unit,
    private val createSocket: suspend () -> Socket = { Socket() }
) {
    private val portProbeSemaphore = Semaphore(PORT_SCAN_CONCURRENCY)
    private val discoveryProbeSemaphore = Semaphore(DISCOVERY_PORT_CONCURRENCY)

    suspend fun probeHost(
        ip: String,
        budgetMs: Int,
        portsToTry: IntArray = DISCOVERY_PORTS
    ): Boolean = probeHostDetailed(ip, budgetMs, portsToTry) == HostProbeOutcome.RESPONDED

    suspend fun probeHostDetailed(
        ip: String,
        budgetMs: Int,
        portsToTry: IntArray = DISCOVERY_PORTS
    ): HostProbeOutcome = withContext(Dispatchers.IO) {
        val boundedBudgetMs = budgetMs.coerceIn(100, 1_000)
        val connectTimeout = boundedBudgetMs.toLong().coerceAtMost(MAX_DISCOVERY_CONNECT_TIMEOUT_MS).toInt()

        // Probe candidate services concurrently: a silently filtered first port must not
        // consume the time budget before the remaining ports are attempted.
        val positiveEvidence = AtomicBoolean(false)
        val timedOut = AtomicBoolean(false)
        val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
        coroutineScope {
            portsToTry.distinct().filter { it in 1..65535 }.map { port ->
                async(Dispatchers.IO) {
                    discoveryProbeSemaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        if (positiveEvidence.get()) return@withPermit false
                        // Queue time is not network response time. Start the bounded connect
                        // only after admission, instead of silently skipping queued targets.
                        val socket = createSocket()
                        activeSockets.add(socket)
                        var responded = false
                        try {
                            // A sibling may have produced positive evidence while this task was queued.
                            if (positiveEvidence.get()) return@withPermit false
                            socket.connect(InetSocketAddress(ip, port), connectTimeout)
                            responded = true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: SocketTimeoutException) {
                            timedOut.set(true)
                        } catch (error: ConnectException) {
                            // Only an explicit refusal proves the remote TCP stack responded.
                            // ConnectException can also represent routing/connectivity failures.
                            responded = isConnectionRefused(error)
                        } catch (_: Exception) {
                            // Timeouts and routing failures remain unknown.
                        } finally {
                            activeSockets.remove(socket)
                            runCatching { socket.close() }
                        }

                        if (responded && positiveEvidence.compareAndSet(false, true)) {
                            // Stop slower sibling connects as soon as any port proves the host responded.
                            activeSockets.toList().forEach { sibling ->
                                runCatching { sibling.close() }
                            }
                        }
                        responded
                    }
                }
            }.awaitAll()
        }
        when {
            positiveEvidence.get() -> HostProbeOutcome.RESPONDED
            timedOut.get() -> HostProbeOutcome.NO_RESPONSE
            else -> HostProbeOutcome.UNAVAILABLE
        }
    }

    /** Limited IPv6 reachability verification; no port inventory or brute force. */
    suspend fun probeIpv6Target(address: Inet6Address, expectedScope: String): HostProbeOutcome = withContext(Dispatchers.IO) {
        var timeout = false
        for (port in intArrayOf(443, 80, 22)) {
            val outcome = discoveryProbeSemaphore.withPermit {
                currentCoroutineContext().ensureActive()
                ensureCurrentNetworkScope(expectedScope)
                try {
                    createSocket().use { it.connect(InetSocketAddress(address, port), 300) }
                    HostProbeOutcome.RESPONDED
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: SocketTimeoutException) {
                    HostProbeOutcome.NO_RESPONSE
                } catch (error: ConnectException) {
                    if (isConnectionRefused(error)) HostProbeOutcome.RESPONDED else HostProbeOutcome.UNAVAILABLE
                } catch (_: Exception) { HostProbeOutcome.UNAVAILABLE }
            }
            if (outcome == HostProbeOutcome.RESPONDED) return@withContext outcome
            if (outcome == HostProbeOutcome.NO_RESPONSE) timeout = true
        }
        if (timeout) HostProbeOutcome.NO_RESPONSE else HostProbeOutcome.UNAVAILABLE
    }

    suspend fun scanPorts(
        ip: String,
        ports: List<Int>,
        expectedNetworkScope: String
    ): List<Int> = withContext(Dispatchers.IO) {
        val timeoutMs = (scanTimeoutMs() * 2).coerceIn(100, 800)
        val validPorts = ports.distinct().filter { it in 1..65535 }
        HostDiscovery.mapBounded(
            items = validPorts,
            maxConcurrency = PORT_SCAN_CONCURRENCY,
            beforeBatch = { ensureCurrentNetworkScope(expectedNetworkScope) }
        ) { port ->
            portProbeSemaphore.withPermit {
                currentCoroutineContext().ensureActive()
                ensureCurrentNetworkScope(expectedNetworkScope)
                try {
                    createSocket().use { socket ->
                        socket.connect(InetSocketAddress(ip, port), timeoutMs)
                        port
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }.filterNotNull().sorted()
    }

    /**
     * Records every attempted port, not just successful connections. Refused connections are
     * CLOSED; connect timeouts are FILTERED/NO RESPONSE; routing and other IO failures are UNKNOWN.
     */
    suspend fun scanSecurityPortEvidence(
        ip: String,
        ports: List<Int>,
        expectedNetworkScope: String
    ): List<PortAuditResult> = withContext(Dispatchers.IO) {
        val timeoutMs = (scanTimeoutMs() * 2).coerceIn(100, 800)
        val validPorts = ports.distinct().filter { it in 1..65535 }
        HostDiscovery.mapBounded(
            items = validPorts,
            maxConcurrency = PORT_SCAN_CONCURRENCY,
            beforeBatch = { ensureCurrentNetworkScope(expectedNetworkScope) }
        ) { port ->
            portProbeSemaphore.withPermit {
                currentCoroutineContext().ensureActive()
                ensureCurrentNetworkScope(expectedNetworkScope)
                val startedAt = System.nanoTime()
                try {
                    createSocket().use { socket ->
                        socket.connect(InetSocketAddress(ip, port), timeoutMs)
                    }
                    PortAuditResult(
                        port = port,
                        status = PortAuditStatus.OPEN,
                        latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    PortAuditResult.fromFailure(
                        port = port,
                        error = error,
                        latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                    )
                }
            }
        }.sortedBy { it.port }
    }

    private companion object {
        val DISCOVERY_PORTS = intArrayOf(80, 443, 22, 445, 8080, 53)
        const val PORT_SCAN_CONCURRENCY = 16
        const val DISCOVERY_PORT_CONCURRENCY = 64
        const val MAX_DISCOVERY_CONNECT_TIMEOUT_MS = 400L
    }
}


/** A refusal (ECONNREFUSED/TCP RST) is positive evidence; generic connect failures are not. */
internal fun isConnectionRefused(error: ConnectException): Boolean {
    val message = error.message?.lowercase().orEmpty()
    return "econnrefused" in message || "connection refused" in message
}
