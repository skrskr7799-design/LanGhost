package com.langhost.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import com.langhost.data.model.Device
import com.langhost.data.model.DeviceType
import com.langhost.data.model.NetworkInfo
import com.langhost.data.model.SecurityPortAuditPolicy
import com.langhost.data.model.PortAuditStatus
import com.langhost.data.model.ScanCoverage
import com.langhost.data.model.DiscoverySourceStatus
import com.langhost.data.model.WifiNetwork
import com.langhost.data.network.NetworkIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import com.langhost.data.model.ScanStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import java.net.Socket
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.currentCoroutineContext
import java.io.BufferedReader
import java.io.FileReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean


// A scan captures the actual Android route, not just its logical inventory key.
private class ScanRoute(val network: Network?, val generation: Long) :
    AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ScanRoute>
}

private data class ArpTableReadResult(
    val entries: Map<String, String>,
    val available: Boolean
)

class NetworkRepository(context: Context) {

    private val appContext = context.applicationContext
    private val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val nsdDiscovery = AndroidNsdDiscovery(appContext)
    private val ssdpDiscovery = AndroidSsdpDiscovery()
    private val icmpDiscovery = AndroidIcmpDiscovery()
    private val wifiScanCoordinator = WifiScanCoordinator(
        AndroidWifiScanPlatform(appContext, wifiManager) {
            _networkInfo.value.bssid.takeIf { it.isNotBlank() && it != "—" }
        }
    )
    private val networkStateLock = Any()
    private val networkRefreshLock = Any()
    @Volatile private var publishedActiveNetwork: Network? = null
    private var routeGeneration = 0L
    private val _diagnosticRouteRevision = MutableStateFlow(0L)
    val diagnosticRouteRevision: StateFlow<Long> = _diagnosticRouteRevision.asStateFlow()
    private val networkMonitor = AndroidNetworkMonitor(connectivityManager, wifiManager) {
        refreshNetworkInfo()
    }
    private val devicePreferences = DevicePreferences(appContext)
    private val deviceEnrichmentEngine = DeviceEnrichmentEngine(
        loadCustomization = { stableId, legacyIds ->
            devicePreferences.getCustomizationOnce(stableId, legacyIds)
        },
        resolveHostname = { ip -> DeviceProbe.netBiosName(ip, requireScanNetwork()) },
        lookupVendor = { mac -> lookupVendor(mac) }
    )

    private val appSettings = AppSettings(appContext)
    private val macRegistry: MacRegistry by lazy {
        // Loaded on the inventory IO path; fallback is explicitly limited to legacy entries.
        runCatching {
            appContext.assets.open("ieee_mac_registry.tsv").reader(Charsets.UTF_8).use { MacRegistry.read(it) }
        }.getOrElse { MacRegistry.fromLegacy(OUI_MAP) }
    }

    private val devicesCache = ConcurrentHashMap<String, Device>()
    private val scanMutex = Mutex()
    private val scanSession = ScanSessionController()
    private val historyStore = NetworkHistoryStore(appContext)
    @Volatile private var historyWriteFailureScope: String? = null
    private val _historyRevision = MutableStateFlow(0L)
    val historyRevision: StateFlow<Long> = _historyRevision.asStateFlow()
    val scanProgress = scanSession.progress

    fun cancelInventoryScan(): Boolean = scanSession.cancel()
    private val probeEngine = NetworkProbeEngine(
        scanTimeoutMs = { appSettings.getOnce().scanTimeoutMs },
        ensureCurrentNetworkScope = { expectedScope -> ensureCurrentNetworkScope(expectedScope) },
        createSocket = { createBoundScanSocket() }
    )
    private val discoveryEngine = NetworkDiscoveryEngine(
        probeHost = { ip, budgetMs -> probeEngine.probeHost(ip, budgetMs) },
        ensureCurrentNetworkScope = { expectedScope -> ensureCurrentNetworkScope(expectedScope) },
        detailedProbe = { ip, budgetMs -> probeEngine.probeHostDetailed(ip, budgetMs) }
    )
    private val deviceLifecycleEngine = DeviceLifecycleEngine()

    private val _networkInfo = MutableStateFlow(NetworkInfo())
    val networkInfo: StateFlow<NetworkInfo> = _networkInfo.asStateFlow()

    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    val devices: StateFlow<List<Device>> = _devices.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _lastScanTime = MutableStateFlow(0L)
    val lastScanTime: StateFlow<Long> = _lastScanTime.asStateFlow()

    private val _scanCoverage = MutableStateFlow(ScanCoverage())
    val scanCoverage: StateFlow<ScanCoverage> = _scanCoverage.asStateFlow()

    private val _lastDiff = MutableStateFlow<ScanDiffResult?>(null)
    val lastDiff: StateFlow<ScanDiffResult?> = _lastDiff.asStateFlow()

    private val _nearbyNetworks = MutableStateFlow<List<WifiNetwork>>(emptyList())
    val nearbyNetworks: StateFlow<List<WifiNetwork>> = _nearbyNetworks.asStateFlow()

    private val _nearbyScanCompleted = MutableStateFlow(false)
    val nearbyScanCompleted: StateFlow<Boolean> = _nearbyScanCompleted.asStateFlow()

    private val _nearbyScanTime = MutableStateFlow(0L)
    val nearbyScanTime: StateFlow<Long> = _nearbyScanTime.asStateFlow()

    private val securityPortsScanMutex = Mutex()
    private val _securityPortsScanCompleted = MutableStateFlow(false)
    val securityPortsScanCompleted: StateFlow<Boolean> = _securityPortsScanCompleted.asStateFlow()
    private val _securityPortsScanTime = MutableStateFlow(0L)
    val securityPortsScanTime: StateFlow<Long> = _securityPortsScanTime.asStateFlow()

    private val _isSecurityScanning = MutableStateFlow(false)
    val isSecurityScanning: StateFlow<Boolean> = _isSecurityScanning.asStateFlow()

    // Start Android callbacks only after every StateFlow is initialized.
    init {
        networkMonitor.start()
    }

    fun refreshNetworkInfo() {
        synchronized(networkRefreshLock) {
            val snapshot = networkMonitor.readSnapshot()
            publishNetworkInfo(snapshot.info, snapshot.activeNetwork)
        }
    }

    private fun networkScope(info: NetworkInfo): String? {
        if (!info.isConnected) return null
        return NetworkIdentity.observationScopeId(
            ssid = info.ssid,
            gateway = info.gateway,
            ipAddress = info.ipAddress,
            netmask = info.netmask,
            bssid = info.bssid
        )
    }

    private fun currentNetworkScope(): String? = networkScope(_networkInfo.value)

    private suspend fun captureScanRoute(): ScanRoute = withContext(Dispatchers.IO) {
        refreshNetworkInfo()
        synchronized(networkStateLock) {
            ScanRoute(publishedActiveNetwork, routeGeneration)
        }
    }

    private fun routeMatchesLocked(route: ScanRoute): Boolean =
        route.network != null && route.network == publishedActiveNetwork &&
            route.network == connectivityManager.activeNetwork && route.generation == routeGeneration

    private suspend fun requireScanNetwork(): Network {
        currentCoroutineContext().ensureActive()
        val route = currentCoroutineContext()[ScanRoute]
            ?: throw CancellationException("Missing scan route")
        return synchronized(networkStateLock) {
            if (!routeMatchesLocked(route)) throw CancellationException("Active network changed during scan")
            route.network ?: throw CancellationException("No active network")
        }
    }

    private suspend fun createBoundScanSocket(): Socket {
        val network = requireScanNetwork()
        val socket = Socket()
        try {
            network.bindSocket(socket)
            return socket
        } catch (error: Exception) {
            runCatching { socket.close() }
            // Binding failure must not silently fall back to the default route.
            throw CancellationException("Cannot bind scan socket").apply { initCause(error) }
        }
    }

    /**
     * Refreshes the active Android network before each bounded scan batch.
     * A network switch cancels the operation instead of probing the old subnet
     * or attaching old-network results to a new device with the same IP.
     */
    private suspend fun ensureCurrentNetworkScope(expectedScope: String) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        refreshNetworkInfo()
        val route = currentCoroutineContext()[ScanRoute]
        if (route != null) requireScanNetwork()
        if (currentNetworkScope() != expectedScope) {
            throw CancellationException("Active network changed during scan")
        }
    }

    private fun publishNetworkInfo(next: NetworkInfo, activeNetwork: Network?) {
        synchronized(networkStateLock) {
            // Concurrent refreshes can finish out of order. Never let a snapshot for an
            // older Android Network overwrite the currently active default network.
            if (connectivityManager.activeNetwork != activeNetwork) return
            val previousScope = networkScope(_networkInfo.value)
            val nextScope = networkScope(next)
            val previous = _networkInfo.value
            if (previousScope != nextScope || publishedActiveNetwork != activeNetwork ||
                previous.interfaceName != next.interfaceName || previous.transport != next.transport ||
                previous.ipv6Addresses.toSet() != next.ipv6Addresses.toSet() ||
                previous.ipv6Gateways.toSet() != next.ipv6Gateways.toSet() ||
                previous.dns1 != next.dns1 || previous.dns2 != next.dns2 ||
                previous.ipv6DnsServers != next.ipv6DnsServers) {
                routeGeneration++
                _diagnosticRouteRevision.value = routeGeneration
                // Do not carry device, port, or nearby-AP evidence across logical networks.
                // Device customizations live in DataStore; the in-memory cache is scoped and bounded
                // to the active network so moving between many networks cannot grow it indefinitely.
                devicesCache.clear()
                ScanDiff.clear()
                _devices.value = emptyList()
                _lastDiff.value = null
                _lastScanTime.value = 0L
                _scanCoverage.value = ScanCoverage()
                _securityPortsScanCompleted.value = false
                _securityPortsScanTime.value = 0L
                _nearbyNetworks.value = emptyList()
                _nearbyScanCompleted.value = false
                _nearbyScanTime.value = 0L
            }
            publishedActiveNetwork = activeNetwork
            _networkInfo.value = next
        }
    }

    /**
     * Serializes evidence commits with network publication and verifies Android's
     * current default Network as well as the logical scope. This closes the window
     * where a callback is queued but an old scan publishes against the old snapshot.
     */
    private suspend inline fun commitIfCurrentNetwork(expectedScope: String, action: () -> Unit): Boolean {
        currentCoroutineContext().ensureActive()
        val route = currentCoroutineContext()[ScanRoute]
        return synchronized(networkStateLock) {
            val activeNetwork = connectivityManager.activeNetwork
            if (activeNetwork != publishedActiveNetwork || currentNetworkScope() != expectedScope ||
                (route != null && !routeMatchesLocked(route))) {
                false
            } else {
                action()
                true
            }
        }

    }

    private val signalHistory = WifiSignalHistory()
    internal val wifiSignalSamples = signalHistory.samples

    suspend fun scanNearbyNetworks(): List<WifiNetwork> = withContext(Dispatchers.IO + captureScanRoute()) {
        refreshNetworkInfo()
        val scanScope = currentNetworkScope()
        val batch = wifiScanCoordinator.scan()

        refreshNetworkInfo()
        if (currentNetworkScope() != scanScope) return@withContext emptyList()

        val completedAt = System.currentTimeMillis()
        val committed = scanScope?.let { expected ->
            commitIfCurrentNetwork(expected) {
                _nearbyNetworks.value = batch.results
                val trustedScope = trustedHistoryScope(_networkInfo.value)
                val bssid = _networkInfo.value.bssid
                signalHistory.observe(trustedScope, bssid, batch.results, batch.updated, android.os.SystemClock.elapsedRealtime())
                if (batch.updated) _nearbyScanTime.value = completedAt
                else _nearbyScanTime.value = 0L
                _nearbyScanCompleted.value = batch.updated
            }
        } ?: false
        if (committed) batch.results else emptyList()
    }

    suspend fun scanDevices(): DiscoveryScanResult? = withContext(Dispatchers.IO + captureScanRoute()) {
        if (!scanMutex.tryLock()) return@withContext null
        val owner = currentCoroutineContext()[Job] ?: error("Missing scan job")
        if (!scanSession.begin(owner)) {
            scanMutex.unlock()
            return@withContext null
        }
        _isScanning.value = true
        var terminal = ScanStage.UNAVAILABLE
        val startedAt = System.currentTimeMillis()
        try {
            refreshNetworkInfo()
            val networkInfo = _networkInfo.value
            if (!networkInfo.isConnected || (!networkInfo.hasIpv4 && !networkInfo.hasIpv6)) {
                return@withContext null
            }

            val settings = appSettings.getOnce()
            val timeoutMs = settings.scanTimeoutMs
            val localIp = networkInfo.ipAddress
            val gateway = networkInfo.gateway
            val bssid = networkInfo.bssid
            val activeNetwork = requireScanNetwork()
            val networkScope = networkScope(networkInfo) ?: return@withContext null
            // An old SSID/subnet key cannot establish that it belongs to this AP.
            // Preserve old records, but do not silently attach them to a new AP scope.
            val legacyNetworkScope = networkScope // No automatic migration from ambiguous identities.
            val knownBefore = devicePreferences.getKnownIds()
            // Keep ARP parsing and interface selection in the Android repository;
            // discovery orchestration itself is platform-independent and independently tested.
            val arpReadable = AtomicBoolean(false)
            val initialArp = (if (networkInfo.hasIpv4) readArpTable(networkInfo.interfaceName)
                else ArpTableReadResult(emptyMap(), false)).also { snapshot ->
                if (snapshot.available) arpReadable.set(true)
            }
            val discovery = discoveryEngine.discover(
                localIp = localIp,
                gateway = gateway,
                netmask = networkInfo.netmask,
                arpEntries = initialArp.entries,
                networkScope = networkScope,
                timeoutMs = timeoutMs,
                maxTargets = MAX_DISCOVERY_TARGETS,
                maxConcurrency = MAX_CONCURRENT_HOST_PROBES,
                refreshArpEntries = {
                    (if (networkInfo.hasIpv4) readArpTable(networkInfo.interfaceName)
                        else ArpTableReadResult(emptyMap(), false)).also { snapshot ->
                        if (snapshot.available) arpReadable.set(true)
                    }.entries
                },
                discoverNsdServiceIps = { nsdDiscovery.discover(activeNetwork) },
                discoverSsdpServiceIps = {
                    val subnet = runCatching {
                        com.langhost.data.network.Ipv4Subnet.fromAddressAndNetmask(localIp, networkInfo.netmask)
                    }.getOrNull()
                    ssdpDiscovery.discover(activeNetwork, subnet) { ensureCurrentNetworkScope(networkScope) }
                },
                discoverHostReachabilityIps = { candidates ->
                    icmpDiscovery.discover(
                        candidateIps = candidates,
                        interfaceName = networkInfo.interfaceName,
                        activeNetwork = activeNetwork,
                        maxConcurrency = MAX_CONCURRENT_HOST_PROBES,
                        timeoutMs = 250,
                        beforeWindow = { ensureCurrentNetworkScope(networkScope) }
                    )
                },
                ipv6Prefixes = networkInfo.ipv6Addresses,
                ipv6Gateways = networkInfo.ipv6Gateways,
                interfaceName = networkInfo.interfaceName,
                onProgress = { stage, done, total -> scanSession.update(owner, stage, done, total) }
            )
            val arpDevices = discovery.arpAddresses
            val allIps = discovery.ips
            val now = System.currentTimeMillis()
            val verifiedIpv6 = verifyIpv6Observations(
                summary = discovery.coverage.ipv6,
                beforeBatch = { ensureCurrentNetworkScope(networkScope) },
                onProgress = { done, total -> scanSession.update(owner, ScanStage.IPV6_VERIFY, done, total) },
                probe = { raw ->
                    ensureCurrentNetworkScope(networkScope)
                    val route = requireScanNetwork()
                    val link = connectivityManager.getLinkProperties(route)
                    val iface = link?.interfaceName.orEmpty()
                    val index = runCatching { java.net.NetworkInterface.getByName(iface)?.index ?: -1 }.getOrDefault(-1)
                    val address = scopedIpv6Target(raw, iface, index)
                    // A matching advertised prefix alone does not establish an on-link route.
                    val matching = if (address != null) link?.routes.orEmpty().filter { it.destination.contains(address) } else emptyList()
                    val longest = matching.maxOfOrNull { it.destination.prefixLength }
                    val best = matching.filter { it.destination.prefixLength == longest }
                    val onLink = iface == networkInfo.interfaceName && longest != null && longest > 0 &&
                        best.isNotEmpty() && best.all { candidate ->
                            (android.os.Build.VERSION.SDK_INT < 33 || candidate.type == 1) &&
                                (candidate.gateway == null || candidate.gateway?.isAnyLocalAddress == true) &&
                                (candidate.`interface` == iface || candidate.`interface` == null)
                        }
                    if (address != null && onLink) probeEngine.probeIpv6Target(address, networkScope)
                    else HostProbeOutcome.UNAVAILABLE
                }
            )
            val completedCoverage = discovery.coverage.copy(
                ipv6 = verifiedIpv6,
                scannedAt = now,
                arpAvailable = arpReadable.get(),
                arpStatus = if (networkInfo.hasIpv4) arpSourceStatus(arpReadable.get(), discovery.arpAddresses)
                    else com.langhost.data.model.DiscoverySourceStatus.NOT_RUN
            )
            val cachedByIp = devicesCache.values.filter { it.networkScope == networkScope }.associateBy { it.ip }
            scanSession.update(owner, ScanStage.ENRICHING, 0, allIps.size)
            val onlineDevices = HostDiscovery.mapBounded(
                items = allIps.toList(),
                maxConcurrency = DEVICE_ENRICHMENT_CONCURRENCY,
                beforeBatch = { ensureCurrentNetworkScope(networkScope) },
                onCompleted = { done, total -> scanSession.update(owner, ScanStage.ENRICHING, done, total) }
            ) { ip ->
                val existingByIp = cachedByIp[ip]
                // Never infer a current MAC from an old DHCP address.
                val mac = arpDevices[ip].orEmpty()
                deviceEnrichmentEngine.enrich(
                    ip = ip,
                    mac = mac,
                    bssid = bssid,
                    networkScope = networkScope,
                    legacyNetworkScope = legacyNetworkScope,
                    localIp = localIp,
                    gateway = gateway,
                    hasTcpResponse = ip in discovery.tcpResponsiveIps,
                    hasNsdServiceObservation = ip in discovery.nsdServiceIps,
                    hasSsdpObservation = ip in discovery.ssdpServiceIps,
                    hasHostReachabilityProbe = ip in discovery.hostReachabilityIps,
                    protocolEvidence = discovery.protocolEvidenceByIp[ip].orEmpty(),
                    replaceProtocolEvidence = true,
                    existing = existingByIp,
                    existingByStableId = devicesCache[
                        if (mac.isNotBlank()) "${mac.uppercase()}@${networkScope}" else "ip:${networkScope}:$ip"
                    ],
                    now = now,
                    allowPersistentIdentity = NetworkIdentity.knownBssid(bssid) != null
                )
            }

            val result = deviceLifecycleEngine.reconcile(
                discoveredOnline = onlineDevices,
                cachedDevices = devicesCache.values,
                networkScope = networkScope,
                now = now
            )

            ensureCurrentNetworkScope(networkScope)
            // Persist a completed observation batch in one transaction; do not rewrite
            // existing user customizations using a snapshot taken before a user edit.
            val confirmed = onlineDevices.filter { it.lastConfirmedOnline == now }
            val knownDevices = confirmed.filter { canPersistDeviceIdentity(it) && !it.isLocalDevice && !it.isGateway }
            if (!scanSession.update(owner, ScanStage.FINALIZING)) {
                currentCoroutineContext().ensureActive()
                throw CancellationException("Scan stopped before publication")
            }
            refreshNetworkInfo()
            currentCoroutineContext().ensureActive()
            var published = emptyList<Device>()
            val committed = commitIfCurrentNetwork(networkScope) {
                val currentById = _devices.value.associateBy { it.stableId }
                published = result.map { snapshot ->
                    val current = currentById[snapshot.stableId]
                    if (current != null && canPersistDeviceIdentity(current)) snapshot.copy(
                        nickname = current.nickname, notes = current.notes,
                        isFavorite = current.isFavorite, isWatched = current.isWatched
                    ) else snapshot
                }
                _securityPortsScanCompleted.value = false
                _securityPortsScanTime.value = 0L
                _lastDiff.value = ScanDiff.updateAndDiff(published, networkScope)
                _devices.value = published
                _lastScanTime.value = now
                _scanCoverage.value = completedCoverage.copy(scannedAt = System.currentTimeMillis())
                devicesCache.clear()
                published.forEach { devicesCache[it.stableId] = it }
            }
            if (!committed) {
                terminal = ScanStage.NETWORK_CHANGED
                return@withContext null
            }
            // Archive only the actual fresh observations, never the retained inventory cache.
            val archive = historyBatch(networkInfo, completedCoverage, onlineDevices.map { device ->
                device.copy(protocolEvidence = discovery.protocolEvidenceByIp[device.ip].orEmpty())
            }, now, startedAt, System.currentTimeMillis())
            if (archive != null) {
                currentCoroutineContext().ensureActive()
                try {
                    historyStore.append(archive)
                    _historyRevision.update { it + 1 }
                    if (historyWriteFailureScope == archive.scope) historyWriteFailureScope = null
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { historyWriteFailureScope = archive.scope; _historyRevision.update { it + 1 } }
            }
            // Persist only a published observation batch, not an abandoned scan.
            devicePreferences.saveKnownIds(knownDevices.map { it.stableId }, onlineDevices)
            terminal = ScanStage.COMPLETED
            DiscoveryScanResult(
                devices = published,
                newConfirmedDevices = newConfirmedDevices(networkScope, bssid, knownBefore, knownDevices)
            )
        } catch (cancelled: CancellationException) {
            val route = currentCoroutineContext()[ScanRoute]
            terminal = if (route != null && synchronized(networkStateLock) { !routeMatchesLocked(route) })
                ScanStage.NETWORK_CHANGED else ScanStage.CANCELLED
            throw cancelled
        } catch (error: Exception) {
            terminal = ScanStage.FAILED
            throw error
        } finally {
            scanSession.finish(owner, terminal)
            _isScanning.value = false
            scanMutex.unlock()
        }
    }

    internal suspend fun readTcpDrift(): List<TcpDrift> = withContext(Dispatchers.IO) {
        val scope = trustedHistoryScope(_networkInfo.value) ?: return@withContext emptyList()
        val revision = diagnosticRouteRevision.value
        val result = try { historyStore.readTcpDrift(scope,System.currentTimeMillis()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { emptyList() }
        if(revision == diagnosticRouteRevision.value && scope == trustedHistoryScope(_networkInfo.value)) result else emptyList()
    }

    suspend fun readDriftAcknowledgements(): Set<String> = withContext(Dispatchers.IO) {
        val scope = trustedHistoryScope(_networkInfo.value) ?: return@withContext emptySet()
        val revision = diagnosticRouteRevision.value
        val result = DriftAcknowledgements(appContext).read(scope)
        if (revision == diagnosticRouteRevision.value) result else emptySet()
    }

    suspend fun setDriftAcknowledgement(expectedRevision: Long, identity: String, accepted: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!scanMutex.tryLock()) return@withContext false
        try {
            refreshNetworkInfo()
            val scope = trustedHistoryScope(_networkInfo.value) ?: return@withContext false
            if (expectedRevision != diagnosticRouteRevision.value) return@withContext false
            if (!Regex("[0-9a-f]{64}").matches(identity)) return@withContext false
            val comparison = currentDrift(readNetworkHistory(),System.currentTimeMillis()) ?: return@withContext false
            if (comparison.changes.none { it.kind == com.langhost.data.model.BaselineChangeKind.NEW_CONFIRMED && it.identityToken == identity }) return@withContext false
            if (expectedRevision != diagnosticRouteRevision.value) return@withContext false
            val saved = DriftAcknowledgements(appContext).set(scope,identity,accepted)
            if (saved) _historyRevision.update { it + 1 }
            saved && expectedRevision == diagnosticRouteRevision.value
        } finally { scanMutex.unlock() }
    }

    suspend fun readNetworkHistory(): com.langhost.data.model.NetworkHistory = withContext(Dispatchers.IO) {
        val scope = trustedHistoryScope(_networkInfo.value)
            ?: return@withContext com.langhost.data.model.NetworkHistory()
        val revision = diagnosticRouteRevision.value
        val result = try { historyStore.read(scope, System.currentTimeMillis()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { com.langhost.data.model.NetworkHistory(com.langhost.data.model.HistoryStatus.UNAVAILABLE) }
        if (revision == diagnosticRouteRevision.value && trustedHistoryScope(_networkInfo.value) == scope)
            result.copy(lastWriteFailed = historyWriteFailureScope == scope)
        else com.langhost.data.model.NetworkHistory()
    }

    suspend fun readDeviceHistory(device: Device): com.langhost.data.model.DeviceHistory = withContext(Dispatchers.IO) {
        val scope = trustedHistoryScope(_networkInfo.value)
        val revision = diagnosticRouteRevision.value
        val identity = archivedIdentity(device)
        if (scope == null || scope != device.networkScope || identity == null)
            return@withContext com.langhost.data.model.DeviceHistory()
        val result = try { historyStore.readDevice(scope, identity, System.currentTimeMillis()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { com.langhost.data.model.DeviceHistory(com.langhost.data.model.HistoryStatus.UNAVAILABLE) }
        if (revision == diagnosticRouteRevision.value && trustedHistoryScope(_networkInfo.value) == scope) result else com.langhost.data.model.DeviceHistory()
    }

    suspend fun changeNetworkBaseline(expectedScope: String, expectedScanTime: Long, remove: Boolean):
        com.langhost.data.model.BaselineAction = withContext(Dispatchers.IO) {
        val unavailable = com.langhost.data.model.BaselineAction.UNAVAILABLE
        if (!scanMutex.tryLock()) return@withContext unavailable
        try {
            refreshNetworkInfo()
            if (trustedHistoryScope(_networkInfo.value) != expectedScope) return@withContext unavailable
            val action = if (remove) historyStore.removeBaseline(expectedScope)
                else {
                    if (expectedScanTime <= 0L || expectedScanTime != _lastScanTime.value || historyWriteFailureScope == expectedScope)
                        return@withContext com.langhost.data.model.BaselineAction.NO_FRESH_SCAN
                    historyStore.saveBaseline(expectedScope, expectedScanTime, System.currentTimeMillis())
                }
            _historyRevision.update { it + 1 }
            if (trustedHistoryScope(_networkInfo.value) == expectedScope) action else unavailable
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { unavailable }
        finally { scanMutex.unlock() }
    }

    suspend fun clearNetworkHistory(): Boolean = withContext(Dispatchers.IO) {
        if (!scanMutex.tryLock()) return@withContext false
        try {
            // Clear acknowledgements first: a failed preference write must not leave old
            // acknowledgements attached to a newly emptied history.
            if (!DriftAcknowledgements(appContext).clear()) return@withContext false
            historyStore.clear()
            historyWriteFailureScope = null
            _historyRevision.update { it + 1 }
            true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { false }
        finally { scanMutex.unlock() }
    }

    private fun readArpTable(interfaceName: String): ArpTableReadResult {
        if (interfaceName.isBlank()) {
            AppLog.warning(AppLog.Component.NETWORK_DISCOVERY, AppLog.Event.ARP_TABLE_READ_FAILED)
            return ArpTableReadResult(entries = emptyMap(), available = false)
        }
        return try {
            val entries = BufferedReader(FileReader("/proc/net/arp")).use { reader ->
                parseArpTable(reader.readText(), interfaceName)
            }
            ArpTableReadResult(entries = entries, available = true)
        } catch (_: Exception) {
            AppLog.warning(AppLog.Component.NETWORK_DISCOVERY, AppLog.Event.ARP_TABLE_READ_FAILED)
            ArpTableReadResult(entries = emptyMap(), available = false)
        }
    }

    private fun lookupVendor(mac: String): String {
        if (Device.isRandomMacAddress(mac)) return "Random MAC"
        return macRegistry.lookup(mac)?.registrant.orEmpty()
    }

    /**
     * Checks the small set of security-relevant TCP services on every currently discovered
     * non-local host. Both host fan-out and per-host port fan-out are bounded.
     */
    suspend fun scanSecurityPorts(): Int = withContext(Dispatchers.IO + captureScanRoute()) {
        // Serialize subnet discovery and the dedicated service audit, while the semaphore
        // below also caps sockets shared with manual device-detail scans.
        if (!scanMutex.tryLock()) return@withContext 0
        if (!securityPortsScanMutex.tryLock()) {
            scanMutex.unlock()
            return@withContext 0
        }
        _isSecurityScanning.value = true
        _securityPortsScanCompleted.value = false
        _securityPortsScanTime.value = 0L
        try {
            refreshNetworkInfo()
            val scanScope = currentNetworkScope() ?: return@withContext 0
            requireScanNetwork()
            val coverage = _scanCoverage.value
            val now = System.currentTimeMillis()
            val coverageFresh = coverage.scannedAt > 0L && now >= coverage.scannedAt &&
                now - coverage.scannedAt <= NEARBY_SCAN_FRESHNESS_MS
            if (
                coverage.checkedAddresses <= 0 ||
                coverage.networkScope != scanScope ||
                !coverageFresh
            ) return@withContext 0

            val observedAt = _lastScanTime.value
            val targets = _devices.value.filter {
                it.networkScope == scanScope && it.isOnline && !it.isLocalDevice &&
                    it.lastSeen == observedAt && it.lastConfirmedOnline == observedAt
            }
            val scanned = HostDiscovery.mapBounded(
                items = targets,
                maxConcurrency = SECURITY_HOST_SCAN_CONCURRENCY,
                beforeBatch = { ensureCurrentNetworkScope(scanScope) }
            ) { device ->
                val evidence = probeEngine.scanSecurityPortEvidence(device.ip, SecurityPortAuditPolicy.ports, scanScope)
                // Keep focused security evidence separate from the broader device-detail inventory.
                device.copy(
                    auditedPorts = evidence.filter { it.status == PortAuditStatus.OPEN }.map { it.port },
                    auditedPortResults = evidence
                )
            }

            // A network switch during the port scan invalidates its results.
            refreshNetworkInfo()
            val scannedById = scanned.associateBy { it.stableId }
            var auditedPortCount = 0
            var accepted = emptyList<Device>()
            var auditTime = 0L
            val committed = commitIfCurrentNetwork(scanScope) {
                // Merge only the dedicated audit result into the latest device snapshots. A manual
                // detail scan, DHCP address change or customization may have updated the device
                // while this scan ran; endpoint identity must still match before evidence is attached.
                _devices.update { current ->
                    current.map { device ->
                        val scannedDevice = scannedById[device.stableId]
                        if (scannedDevice != null && sameObservedEndpoint(device, scannedDevice)) {
                            device.copy(
                                auditedPorts = scannedDevice.auditedPorts,
                                auditedPortResults = scannedDevice.auditedPortResults
                            )
                        } else device
                    }
                }
                _devices.value.filter { it.networkScope == scanScope }.forEach { device ->
                    devicesCache[device.stableId] = device
                }
                accepted = scanned.filter { observed -> _devices.value.any { sameObservedEndpoint(it, observed) } }
                auditTime = System.currentTimeMillis()
                _securityPortsScanCompleted.value = accepted.isNotEmpty() && accepted.size == targets.size
                _securityPortsScanTime.value = if (_securityPortsScanCompleted.value) auditTime else 0L
                auditedPortCount = accepted.sumOf { it.auditedPorts.size }
            }
            if (committed && accepted.isNotEmpty() && trustedHistoryScope(_networkInfo.value) == scanScope) {
                try {
                    requireScanNetwork()
                    historyStore.appendTcpAudit(scanScope,auditTime,accepted)
                    _historyRevision.update { it + 1 }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { historyWriteFailureScope = scanScope; _historyRevision.update { it + 1 } }
            }
            if (committed) auditedPortCount else 0
        } finally {
            _isSecurityScanning.value = false
            securityPortsScanMutex.unlock()
            scanMutex.unlock()
        }
    }

    /**
     * Scans only a device snapshot that still belongs to the active logical network.
     * Returns null when the device became stale or the network changed during the scan.
     */
    suspend fun scanDevicePorts(device: Device): List<Int>? = withContext(Dispatchers.IO + captureScanRoute()) {
        if (!scanMutex.tryLock()) return@withContext null
        try {
        refreshNetworkInfo()
        val expectedScope = currentNetworkScope() ?: return@withContext null
        if (device.networkScope != expectedScope) return@withContext null
        val currentDevice = _devices.value.firstOrNull {
            sameObservedEndpoint(it, device)
        } ?: return@withContext null

        requireScanNetwork()
        val ports = probeEngine.scanPorts(currentDevice.ip, COMMON_PORTS, expectedScope)
        ensureCurrentNetworkScope(expectedScope)
        val updated = updateDevicePorts(currentDevice, ports)
            ?: return@withContext null
        ensureCurrentNetworkScope(expectedScope)
        val identity = archivedIdentity(updated)
        if (identity != null && trustedHistoryScope(_networkInfo.value) == expectedScope) {
            try {
                if (historyStore.appendServiceCheck(expectedScope, identity, updated.ip, updated.portsScannedAt, ports))
                    _historyRevision.update { it + 1 }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { historyWriteFailureScope = expectedScope; _historyRevision.update { it + 1 } }
        }
        ports
        } finally {
            scanMutex.unlock()
        }
    }

    private suspend fun updateDevicePorts(
        expected: Device,
        ports: List<Int>
    ): Device? {
        val expectedScope = expected.networkScope
        ensureCurrentNetworkScope(expectedScope)
        var updated: Device? = null
        val committed = commitIfCurrentNetwork(expectedScope) {
            val current = _devices.value.firstOrNull {
                sameObservedEndpoint(it, expected)
            } ?: return@commitIfCurrentNetwork
            val next = current.withUpdatedPorts(ports)
            devicesCache[next.stableId] = next
            _devices.update { list ->
                list.map { if (it.hasSameEndpointAs(next)) next else it }
            }
            updated = next
        }
        if (committed) updated?.let { enrichDevice(it) }
        return updated.takeIf { committed }
    }

    /** Enrichment results are committed only if the originating network/device is still current. */
    private suspend fun enrichDevice(device: Device) {
        ensureCurrentNetworkScope(device.networkScope)
        val (nb, http) = DeviceProbe.enrichHostnamesAndFingerprint(device.ip, device.openPorts, requireScanNetwork())
        ensureCurrentNetworkScope(device.networkScope)
        commitIfCurrentNetwork(device.networkScope) {
            val current = _devices.value.firstOrNull { sameObservedEndpoint(it, device) } ?: return@commitIfCurrentNetwork
            val hostname = current.hostname.ifBlank { nb }
            val fingerprint = http.ifBlank { current.httpFingerprint }
            val classification = com.langhost.data.model.DeviceTypeClassifier.classify(
                hostname, current.vendor, current.openPorts, current.isGateway, fingerprint, current.protocolEvidence
            )
            val updated = current.copy(
                hostname = hostname,
                httpFingerprint = fingerprint,
                osGuess = Device.guessOs(current.openPorts, current.vendor, hostname, fingerprint, current.protocolEvidence),
                deviceType = classification.type,
                typeConfidence = classification.confidence,
                typeEvidence = classification.signals
            )
            devicesCache[updated.stableId] = updated
            _devices.update { list ->
                list.map {
                    if (sameObservedEndpoint(it, device)) updated else it
                }
            }
        }
    }

    suspend fun updateDeviceCustomization(stableId: String, customization: DeviceCustomization) {
        require(stableId.isNotBlank() && !stableId.startsWith("ip:")) { "Provisional identity" }

        refreshNetworkInfo()
        val expectedScope = currentNetworkScope()
        val target = expectedScope?.let { scope ->
            _devices.value.firstOrNull { it.stableId == stableId && it.networkScope == scope }
        }

        // Persist by stable identity even if the detail screen became stale, but never apply
        // that old screen's edits to a different device that now owns the same IP address.
        check(target != null && expectedScope != null && canPersistDeviceIdentity(target)) { "Device identity not confirmed" }
        devicePreferences.saveCustomization(stableId, customization)

        refreshNetworkInfo()
        commitIfCurrentNetwork(expectedScope) {
            _devices.update { list ->
                list.map { device ->
                    if (device.stableId == stableId && device.networkScope == expectedScope) {
                        device.copy(
                            nickname = customization.nickname,
                            notes = customization.notes,
                            isFavorite = customization.isFavorite,
                            isWatched = customization.isWatched
                        ).also { devicesCache[it.stableId] = it }
                    } else device
                }
            }
        }
    }

    fun getDevice(ip: String): Device? {
        val scope = currentNetworkScope() ?: return null
        return _devices.value.firstOrNull { it.ip == ip && it.networkScope == scope }
    }

    /** General diagnostics follow the captured default route (including a VPN).
     * A route change invalidates the result; never silently select a physical interface.
     */
    internal suspend fun <T> withDiagnosticNetwork(block: suspend (Network) -> T): T =
        withContext(Dispatchers.IO + captureScanRoute()) {
            val network = requireScanNetwork()
            val result = block(network)
            refreshNetworkInfo()
            requireScanNetwork()
            result
        }

    suspend fun readDoctorHistory(): com.langhost.data.model.DoctorHistory = withContext(Dispatchers.IO) {
        val revision = diagnosticRouteRevision.value
        val scope = trustedHistoryScope(_networkInfo.value) ?: return@withContext com.langhost.data.model.DoctorHistory()
        val result = try { historyStore.readDoctor(scope,System.currentTimeMillis()) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { com.langhost.data.model.DoctorHistory() }
        if (revision == diagnosticRouteRevision.value && scope == trustedHistoryScope(_networkInfo.value)) result
        else com.langhost.data.model.DoctorHistory()
    }

    suspend fun runNetworkDoctor(external: Boolean, progress: (com.langhost.data.model.DoctorStage) -> Unit): com.langhost.data.model.DoctorReport? =
        withContext(Dispatchers.IO + captureScanRoute()) {
            if (!scanMutex.tryLock()) return@withContext null
            try {
                val network = requireScanNetwork()
                val info = _networkInfo.value
                val report = AndroidNetworkDoctor(connectivityManager).run(network,info,external,
                    checkpoint = { refreshNetworkInfo(); requireScanNetwork(); Unit }, progress = progress)
                requireScanNetwork()
                val scope = trustedHistoryScope(info)
                if (scope == null || trustedHistoryScope(_networkInfo.value) != scope) report
                else try {
                    historyStore.appendDoctor(scope,report)
                    _historyRevision.update { it + 1 }
                    requireScanNetwork()
                    report
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { report.copy(archiveFailed = true) }
            } finally { scanMutex.unlock() }
        }

    suspend fun sendWakePacket(mac: String, broadcast: String = "255.255.255.255", port: Int = 9,
                               expectedScope: String? = null, device: Device? = null): Boolean =
        withContext(Dispatchers.IO + captureScanRoute()) {
            try {
                val network = requireScanNetwork()
                val info = _networkInfo.value
                val scope = currentNetworkScope() ?: return@withContext false
                if (expectedScope != null && expectedScope != scope) return@withContext false
                if (device != null && _devices.value.none { sameObservedEndpoint(it, device) }) return@withContext false
                val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return@withContext false
                if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) return@withContext false
                val target = localWakeBroadcast(info.ipAddress, info.netmask, broadcast) ?: return@withContext false
                ensureCurrentNetworkScope(scope)
                WakeOnLan.send(mac, target, port, network)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
        }

    /** A history check is bound to the same route and observed endpoint as its detail screen. */
    suspend fun probeDeviceTcp(device: Device): Long? = withContext(Dispatchers.IO + captureScanRoute()) {
        ensureCurrentNetworkScope(device.networkScope)
        fun checkTarget() {
            check(_devices.value.any { sameObservedEndpoint(it, device) }) {
                "Device observation changed"
            }
        }
        checkTarget()
        var latency: Long? = null
        for (port in listOf(80, 443, 22)) {
            ensureCurrentNetworkScope(device.networkScope)
            checkTarget()
            latency = createBoundScanSocket().use { socket ->
                val started = System.nanoTime()
                try {
                    socket.connect(java.net.InetSocketAddress(device.ip, port), 500)
                    java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
                } catch (_: java.io.IOException) {
                    null
                }
            }
            if (latency != null) break
        }
        ensureCurrentNetworkScope(device.networkScope)
        checkTarget()
        latency
    }

    suspend fun getKnownIds(): Set<String> = devicePreferences.getKnownIds()

    companion object {
        private const val MAX_DISCOVERY_TARGETS = 1024
        private const val MAX_CONCURRENT_HOST_PROBES = 32
        private const val DEVICE_ENRICHMENT_CONCURRENCY = 16
        private const val SECURITY_HOST_SCAN_CONCURRENCY = 4
        private const val NEARBY_SCAN_FRESHNESS_MS = 5 * 60 * 1000L

        val COMMON_PORTS = listOf(
            21, 22, 23, 25, 53, 80, 110, 111, 135, 139, 143,
            443, 445, 548, 993, 995, 1723, 3306, 3389, 5900, 8008, 8009, 8080, 8443, 9100
        )

        private val OUI_MAP = mapOf(
            "00:50:56" to "VMware", "00:0C:29" to "VMware", "00:05:69" to "VMware",
            "B8:27:EB" to "Raspberry Pi", "DC:A6:32" to "Raspberry Pi", "E4:5F:01" to "Raspberry Pi",
            "00:1B:63" to "Apple", "00:25:00" to "Apple", "F0:18:98" to "Apple",
            "AC:BC:32" to "Apple", "00:17:F2" to "Apple", "00:1C:B3" to "Apple",
            "00:1A:11" to "Google", "3C:5A:B4" to "Google", "F4:F5:D8" to "Google",
            "00:50:F2" to "Microsoft", "00:15:5D" to "Microsoft",
            "08:D4:2B" to "Samsung", "00:26:5A" to "Samsung",
            "00:1E:10" to "Huawei", "28:6C:07" to "Xiaomi",
            "50:C7:BF" to "TP-Link", "00:27:19" to "TP-Link",
            "2C:4D:54" to "ASUS", "00:1D:0F" to "ASUS",
            "00:22:6B" to "Linksys", "00:1D:7E" to "Cisco-Linksys", "00:25:9C" to "Cisco",
            "00:24:01" to "D-Link", "04:92:26" to "Nokia"
        )

        @Volatile
        private var INSTANCE: NetworkRepository? = null

        fun getInstance(context: Context): NetworkRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: NetworkRepository(context).also { INSTANCE = it }
            }
        }
    }
}
