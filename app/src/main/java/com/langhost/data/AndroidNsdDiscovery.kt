package com.langhost.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.ext.SdkExtensions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet6Address
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import com.langhost.data.model.DiscoverySourceStatus
import com.langhost.data.model.ProtocolEvidence
import com.langhost.data.model.ProtocolEvidenceSource

/**
 * Bounded foreground DNS-SD discovery.
 *
 * This is deliberately complementary to subnet probing and ARP: it only finds
 * hosts that advertise one of the supported service types over mDNS/DNS-SD.
 */
internal class AndroidNsdDiscovery(context: Context) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    @SuppressLint("NewApi")
    suspend fun discover(activeNetwork: Network?): DiscoverySourceResult<Set<String>> = withContext(Dispatchers.IO) {
        // Never silently fall back to the process default network when the
        // scan's captured Android Network is unavailable.
        if (activeNetwork == null) {
            return@withContext DiscoverySourceResult(emptySet(), DiscoverySourceStatus.UNAVAILABLE)
        }

        val results = NsdResolutionResults()
        val activeInfoCallbacks = NsdCallbackRegistry<NsdManager.ServiceInfoCallback>()
        val pendingResolutions = AtomicInteger(0)
        val multicastLock = acquireMulticastLockIfRequired()

        val legacyQueue = Channel<LegacyRequest>(64)
        try {
            val startedTypes = coroutineScope {
                val worker = launch {
                    for (request in legacyQueue) {
                        val finished = CompletableDeferred<Unit>()
                        resolveServiceLegacy(request.service, request.key, request.generation, results, finished)
                        finished.await()
                    }
                }
                try {
                SERVICE_TYPES.map { serviceType ->
                    async {
                        discoverServiceType(
                            serviceType = serviceType,
                            activeNetwork = activeNetwork,
                            results = results,
                            activeInfoCallbacks = activeInfoCallbacks,
                            pendingResolutions = pendingResolutions,
                            legacyQueue = legacyQueue
                        )
                    }
                }.awaitAll()
                } finally {
                    legacyQueue.close()
                    worker.cancel()
                    // A bounded window may expire with unresolved announcements.
                    if (legacyQueue.tryReceive().isSuccess) results.resolutionFailed()
                }
            }
            val resolved = results.addresses()
            DiscoverySourceResult(
                value = resolved,
                status = nsdDiscoveryStatus(
                    startedTypes = startedTypes,
                    resolvedAddresses = resolved,
                    observedServices = results.hasObservedServices(),
                    resolutionFailures = results.hasResolutionFailures(),
                    trackingLimitReached = results.hasTrackingLimitReached()
                ),
                protocolEvidenceByIp = results.protocolEvidenceByIp()
            )
        } finally {
            // A cancelled scan must not leave service-info listeners registered.
            activeInfoCallbacks.closeAndSnapshot().forEach { callback ->
                runCatching { nsdManager.unregisterServiceInfoCallback(callback) }
            }
            withTimeoutOrNull(STOP_TIMEOUT_MS) {
                while (!activeInfoCallbacks.isEmpty()) delay(10)
            }
            multicastLock?.let { lock ->
                if (lock.isHeld) runCatching { lock.release() }
            }
        }
    }

    @SuppressLint("NewApi")
    private suspend fun discoverServiceType(
        serviceType: String,
        activeNetwork: Network?,
        results: NsdResolutionResults,
        activeInfoCallbacks: NsdCallbackRegistry<NsdManager.ServiceInfoCallback>,
        pendingResolutions: AtomicInteger,
        legacyQueue: Channel<LegacyRequest>
    ): Boolean {
        val started = CompletableDeferred<Boolean>()
        val stopped = CompletableDeferred<Unit>()
        lateinit var listener: NsdManager.DiscoveryListener

        listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                started.complete(true)
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                val key = "${service.serviceName}|${service.serviceType}"
                val generation = results.serviceObserved(
                    key,
                    ProtocolEvidence(
                        source = ProtocolEvidenceSource.DNS_SD,
                        serviceType = ProtocolEvidence.sanitize(service.serviceType),
                        serviceName = ProtocolEvidence.sanitize(service.serviceName)
                    )
                ) ?: return
                if (!supportsServiceInfoCallbacks()) {
                    if (legacyQueue.trySend(LegacyRequest(service, key, generation)).isFailure) results.resolutionFailed()
                    return
                }
                if (pendingResolutions.incrementAndGet() > MAX_PENDING_RESOLUTIONS) {
                    pendingResolutions.decrementAndGet()
                    results.resolutionFailed()
                    return
                }

                registerResolvedServiceCallback(service, key, generation, results, activeInfoCallbacks, pendingResolutions)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                // DiscoveryListener exposes no advertisement generation/token. A delayed
                // loss event can therefore be indistinguishable from a loss for a newer
                // reappearance with the same service key. Do not delete current evidence
                // from this ambiguous callback; API 34+ ServiceInfoCallback has a captured
                // generation and performs safe, versioned removal. Legacy observations are
                // scan-scoped and naturally discarded when this bounded scan completes.
            }

            override fun onDiscoveryStopped(serviceType: String) {
                stopped.complete(Unit)
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                // The session lifecycle performs the single stop attempt in finally.
                started.complete(false)
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                stopped.complete(Unit)
            }
        }

        return runNsdDiscoverySession(
            startDiscovery = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && activeNetwork != null) {
                    nsdManager.discoverServices(
                        serviceType,
                        NsdManager.PROTOCOL_DNS_SD,
                        activeNetwork,
                        DIRECT_EXECUTOR,
                        listener
                    )
                } else {
                    nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                }
            },
            awaitStarted = { started.await() },
            runDiscoveryWindow = {
                delay(DISCOVERY_WINDOW_MS)
                // Give service-resolution callbacks a short bounded opportunity to finish.
                delay(RESOLUTION_GRACE_MS)
            },
            stopDiscovery = { nsdManager.stopServiceDiscovery(listener) },
            awaitStopped = { stopped.await() },
            sessionTimeoutMs = START_TIMEOUT_MS + DISCOVERY_WINDOW_MS + RESOLUTION_GRACE_MS,
            stopTimeoutMs = STOP_TIMEOUT_MS
        )
    }

    @SuppressLint("NewApi")
    private fun registerResolvedServiceCallback(
        service: NsdServiceInfo,
        serviceKey: String,
        generation: Long,
        results: NsdResolutionResults,
        activeInfoCallbacks: NsdCallbackRegistry<NsdManager.ServiceInfoCallback>,
        pendingResolutions: AtomicInteger
    ) {
        lateinit var callback: NsdManager.ServiceInfoCallback

        fun release() {
            if (activeInfoCallbacks.release(callback)) {
                pendingResolutions.decrementAndGet()
            }
        }

        callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                results.resolved(serviceKey, generation, resolvedAddresses(serviceInfo.hostAddresses))
                runCatching { nsdManager.unregisterServiceInfoCallback(this) }
            }

            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                results.resolutionFailed()
                release()
            }

            override fun onServiceInfoCallbackUnregistered() {
                release()
            }

            override fun onServiceLost() {
                results.serviceLost(serviceKey, generation)
                runCatching { nsdManager.unregisterServiceInfoCallback(this) }
            }
        }

        try {
            val registered = activeInfoCallbacks.trackAndRun(callback) {
                nsdManager.registerServiceInfoCallback(service, DIRECT_EXECUTOR, callback)
            }
            if (!registered) pendingResolutions.decrementAndGet()
        } catch (_: Exception) {
            results.resolutionFailed()
            release()
        }
    }

    private data class LegacyRequest(val service: NsdServiceInfo, val key: String, val generation: Long)

    private fun resolveServiceLegacy(
        service: NsdServiceInfo,
        serviceKey: String,
        generation: Long,
        results: NsdResolutionResults,
        finished: CompletableDeferred<Unit>
    ) {
        try {
            @Suppress("DEPRECATION")
            nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    results.resolutionFailed()
                    results.serviceLost(serviceKey, generation)
                    finished.complete(Unit)
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    results.resolved(serviceKey, generation, resolvedAddresses(listOfNotNull(resolved.host)))
                    finished.complete(Unit)
                }
            })
        } catch (_: Exception) {
            results.resolutionFailed()
            finished.complete(Unit)
        }
    }

    private fun resolvedAddresses(
        hosts: Collection<InetAddress>
    ): Set<String> {
        return hosts.mapNotNull { host ->
            if (
                !host.isAnyLocalAddress &&
                !host.isLoopbackAddress &&
                (host is Inet4Address && !host.isLinkLocalAddress ||
                    host is Inet6Address && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) &&
                !host.isMulticastAddress
            ) {
                host.hostAddress
            } else null
        }.distinct().take(MAX_RESOLVED_HOSTS).toSet()
    }

    private fun supportsServiceInfoCallbacks(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 7

    private fun acquireMulticastLockIfRequired(): WifiManager.MulticastLock? {
        val needsLock = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            (Build.VERSION.SDK_INT == Build.VERSION_CODES.TIRAMISU &&
                SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) < 7)
        if (!needsLock) return null

        return runCatching {
            wifiManager.createMulticastLock("LanGhost-Nsd").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.getOrNull()
    }

    private companion object {
        // Common LAN service types; DNS-SD does not provide a universal host inventory.
        val SERVICE_TYPES = listOf(
            "_http._tcp.",
            "_https._tcp.",
            "_ssh._tcp.",
            "_smb._tcp.",
            "_googlecast._tcp.",
            "_airplay._tcp.",
            "_raop._tcp.",
            "_adb-tls-connect._tcp.",
            "_workstation._tcp.",
            "_printer._tcp.",
            "_ipp._tcp.",
            "_ipps._tcp.",
            "_hap._tcp.",
            "_matter._tcp.",
            "_rtsp._tcp."
        )
        val DIRECT_EXECUTOR = Executor { command -> command.run() }
        const val START_TIMEOUT_MS = 2_000L
        const val STOP_TIMEOUT_MS = 500L
        const val DISCOVERY_WINDOW_MS = 3_000L
        const val RESOLUTION_GRACE_MS = 1_000L
        const val MAX_PENDING_RESOLUTIONS = 16
        const val MAX_RESOLVED_HOSTS = 256
    }
}
