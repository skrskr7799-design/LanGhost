package com.langhost.data

import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.CancellationSignal
import androidx.annotation.RequiresApi
import com.langhost.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.ConnectException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executor
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.coroutines.resume

/** Bounded, user-initiated checks on one captured Android Network. No HTTP requests or payload uploads. */
internal class AndroidNetworkDoctor(private val connectivity: ConnectivityManager) {
    suspend fun run(network: Network, info: NetworkInfo, external: Boolean,
                    checkpoint: suspend () -> Unit, progress: (DoctorStage) -> Unit): DoctorReport {
        checkpoint()
        val caps = connectivity.getNetworkCapabilities(network)
        val link = connectivity.getLinkProperties(network)
        progress(DoctorStage.LOCAL)
        val gatewayAddress = if (info.transport in setOf(NetworkTransport.WIFI,NetworkTransport.ETHERNET)) {
            link?.routes?.filter { it.isDefaultRoute }?.mapNotNull { it.gateway }
                ?.firstOrNull { !it.isAnyLocalAddress && !it.isLoopbackAddress && !it.isMulticastAddress }
                ?.let { address ->
                    if (address is Inet6Address && address.isLinkLocalAddress) {
                        val index = runCatching { NetworkInterface.getByName(link.interfaceName.orEmpty())?.index ?: -1 }.getOrDefault(-1)
                        if (index > 0) Inet6Address.getByAddress(null,address.address,index) else null
                    } else address
                }
        } else null
        val gatewaySamples = if (gatewayAddress != null) {
            (1..5).map { index ->
                if (index > 1) delay(150)
                checkpoint()
                // A TCP refusal is evidence that a TCP response was received, not an open service.
                tcp(network,gatewayAddress,443)
            }
        } else emptyList()
        val externalSamples = mutableListOf<DoctorSample>()
        val series = mutableListOf<DoctorSeries>()
        suspend fun measure(label: String, address: InetAddress) {
            val samples = (1..3).map { index ->
                if (index > 1) delay(150)
                checkpoint()
                tcp(network,address,443)
            }
            series += DoctorSeries(label,samples)
            externalSamples += samples
        }
        val dns = mutableListOf<DoctorDns>()
        var tls = DoctorSample(DoctorCheck.SKIPPED)
        if (external) {
            progress(DoctorStage.INTERNET)
            // Fixed numeric destinations; no DNS dependency. Only families with a default route.
            val routes = link?.routes.orEmpty()
            if (routes.any { it.isDefaultRoute && it.destination.address is Inet4Address }) {
                measure("Cloudflare IPv4",InetAddress.getByAddress(byteArrayOf(1,1,1,1)))
                measure("Google IPv4",InetAddress.getByAddress(byteArrayOf(8,8,8,8)))
            }
            if (routes.any { it.isDefaultRoute && it.destination.address is Inet6Address }) {
                measure("Cloudflare IPv6",InetAddress.getByName("2606:4700:4700::1111"))
            }
            progress(DoctorStage.DNS)
            var tlsAddresses = emptyList<InetAddress>()
            for (domain in listOf("example.com","example.org")) {
                checkpoint()
                val answer = resolve(network,domain)
                dns += answer.first
                if (domain == "example.com") tlsAddresses = answer.second
            }
            progress(DoctorStage.TLS)
            val target = tlsAddresses.firstOrNull { !it.isAnyLocalAddress && !it.isLoopbackAddress && !it.isLinkLocalAddress && !it.isMulticastAddress && !it.isSiteLocalAddress }
            if (target != null) {
                checkpoint()
                tls = tls(network,target,"example.com")
            } else tls = DoctorSample(DoctorCheck.UNAVAILABLE)
        }
        checkpoint()
        val report = DoctorReport(info.transport,info.signalDbm.takeIf { info.transport == NetworkTransport.WIFI && it in -126..-1 },
            info.linkSpeedMbps.takeIf { info.transport == NetworkTransport.WIFI && it > 0 },
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
            gatewaySamples,externalSamples,dns,tls,external)
        progress(DoctorStage.COMPLETE)
        return report.copy(findings = doctorFindings(report),externalSeries = series)
    }

    private fun elapsed(start: Long): Long = ((System.nanoTime()-start)/1_000_000).coerceAtLeast(0)

    private fun tcp(network: Network,address: InetAddress,port: Int): DoctorSample {
        val started = System.nanoTime()
        return try {
            Socket().use { socket ->
                // Binding failure is not a target failure.
                try { network.bindSocket(socket) } catch (_: Exception) { return DoctorSample(DoctorCheck.UNAVAILABLE) }
                socket.connect(InetSocketAddress(address,port),700)
            }
            DoctorSample(DoctorCheck.OPEN,elapsed(started))
        } catch (_: SocketTimeoutException) { DoctorSample(DoctorCheck.TIMEOUT) }
        catch (error: ConnectException) {
            if (isConnectionRefused(error)) DoctorSample(DoctorCheck.REFUSED,elapsed(started)) else DoctorSample(DoctorCheck.UNAVAILABLE)
        } catch (_: Exception) { DoctorSample(DoctorCheck.UNAVAILABLE) }
    }

    private suspend fun resolve(network: Network,domain: String): Pair<DoctorDns,List<InetAddress>> {
        if (Build.VERSION.SDK_INT < 29) return DoctorDns(DoctorCheck.UNAVAILABLE) to emptyList()
        return resolveModern(network,domain)
    }

    @RequiresApi(29)
    private suspend fun resolveModern(network: Network,domain: String): Pair<DoctorDns,List<InetAddress>> {
        val started = System.nanoTime()
        return withTimeoutOrNull(3500L) {
            suspendCancellableCoroutine<Pair<DoctorDns,List<InetAddress>>> { continuation ->
                val signal = CancellationSignal()
                continuation.invokeOnCancellation { signal.cancel() }
                try {
                    DnsResolver.getInstance().query(network,domain,DnsResolver.FLAG_EMPTY,Executor { it.run() },signal,
                        object : DnsResolver.Callback<List<InetAddress>> {
                            override fun onAnswer(answer: List<InetAddress>, rcode: Int) {
                                if (continuation.isActive) {
                                    val valid = answer.distinct().take(16)
                                    continuation.resume(DoctorDns(if (rcode == 0 && valid.isNotEmpty()) DoctorCheck.OPEN else DoctorCheck.FAILED,elapsed(started),valid.size) to valid)
                                }
                            }
                            override fun onError(error: DnsResolver.DnsException) {
                                if (continuation.isActive) continuation.resume(DoctorDns(DoctorCheck.FAILED) to emptyList())
                            }
                        })
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resume(DoctorDns(DoctorCheck.UNAVAILABLE) to emptyList())
                }
            }
        } ?: (DoctorDns(DoctorCheck.TIMEOUT) to emptyList())
    }

    private suspend fun tls(network: Network,address: InetAddress,host: String): DoctorSample {
        currentCoroutineContext().ensureActive()
        val started = System.nanoTime()
        return try {
            Socket().use { raw ->
                try { network.bindSocket(raw) } catch (_: Exception) { return DoctorSample(DoctorCheck.UNAVAILABLE) }
                raw.connect(InetSocketAddress(address,443),1000)
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (factory.createSocket(raw,host,443,true) as SSLSocket).use { socket ->
                    socket.soTimeout = 1800
                    socket.sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                    socket.startHandshake()
                }
            }
            DoctorSample(DoctorCheck.OPEN,elapsed(started))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: SocketTimeoutException) { DoctorSample(DoctorCheck.TIMEOUT) }
        catch (_: Exception) { DoctorSample(DoctorCheck.FAILED) }
    }
}
