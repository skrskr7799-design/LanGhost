package com.langhost.data

import android.net.Network
import com.langhost.data.model.ProtocolEvidence
import com.langhost.data.network.Ipv4Subnet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit

/** Transient discovery input: never persist or log LOCATION. */
internal data class UpnpDescriptionCandidate(val responderIp: String, val location: String)

/** One eligible description per remote, usable host on the captured subnet. */
internal fun selectUpnpDescriptions(
    candidates: List<UpnpDescriptionCandidate>,
    subnet: Ipv4Subnet,
    limit: Int = 16
): List<Pair<String, URI>> {
    val selected = linkedMapOf<String, URI>()
    for (candidate in candidates) {
        if (selected.size >= limit.coerceIn(0, 16)) break
        val ip = candidate.responderIp
        if (!subnet.isUsableHost(ip) || Ipv4Subnet.parseAddress(ip) == subnet.address || ip in selected) continue
        val uri = UpnpLocationPolicy.eligible(candidate.location, ip) ?: continue
        selected[ip] = uri
    }
    return selected.toList()
}

/**
 * Read-only local HTTP transport. No DNS lookup, proxy, redirects, credentials,
 * global cleartext-policy changes or requests outside the captured subnet.
 * HTTP/1.0 close-delimited and Content-Length replies are supported.
 */
internal class UpnpDescriptionLoader {
    suspend fun load(
        network: Network?,
        subnet: Ipv4Subnet,
        candidates: List<UpnpDescriptionCandidate>,
        beforeBatch: suspend () -> Unit = {}
    ): Map<String, ProtocolEvidence> = withContext(Dispatchers.IO) {
        if (network == null) return@withContext emptyMap()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(5_000)
        val result = linkedMapOf<String, ProtocolEvidence>()
        for (batch in selectUpnpDescriptions(candidates, subnet).chunked(4)) {
            currentCoroutineContext().ensureActive()
            if (deadline - System.nanoTime() <= 0) break
            beforeBatch()
            if (deadline - System.nanoTime() <= 0) break
            val replies = coroutineScope {
                batch.map { (ip, uri) ->
                    async { ip to fetch(network, ip, uri, deadline) }
                }.awaitAll()
            }
            replies.forEach { (ip, evidence) -> if (evidence != null) result[ip] = evidence }
        }
        result
    }

    private suspend fun fetch(network: Network, ip: String, uri: URI, scanDeadline: Long): ProtocolEvidence? {
        val context = currentCoroutineContext()
        val deadline = minOf(scanDeadline, System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1_200))
        fun remaining(): Int {
            context.ensureActive()
            val nanos = deadline - System.nanoTime()
            if (nanos <= 0) throw SocketTimeoutException("Description deadline")
            return TimeUnit.NANOSECONDS.toMillis(nanos).coerceAtLeast(1).toInt()
        }
        return try {
            Socket().use { socket ->
                network.bindSocket(socket)
                val address = InetAddress.getByAddress(ip.split('.').map { it.toInt().toByte() }.toByteArray())
                val port = if (uri.port == -1) 80 else uri.port
                socket.connect(InetSocketAddress(address, port), remaining())
                socket.soTimeout = remaining()
                val path = URI(uri.toASCIIString()).rawPath
                val host = if (uri.port == -1) ip else "$ip:$port"
                val request = "GET $path HTTP/1.0\r\nHost: $host\r\n" +
                    "Accept: application/xml, text/xml\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
                val input = BufferedInputStream(socket.getInputStream())
                val body = UpnpHttpResponse.read(input) { socket.soTimeout = remaining() }
                    ?: return null
                remaining()
                UpnpDescriptionParser.parse(body)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
}

/** Bounded response framing, independent of Android for unit tests. */
internal object UpnpHttpResponse {
    private const val MAX_HEADER_BYTES = 8192

    fun read(input: InputStream, beforeRead: () -> Unit = {}): ByteArray? {
        var headerBytes = 0
        fun line(): String? {
            val out = ByteArrayOutputStream()
            while (headerBytes < MAX_HEADER_BYTES) {
                beforeRead()
                val value = input.read()
                if (value < 0) return null
                headerBytes++
                if (value == 13) {
                    if (headerBytes >= MAX_HEADER_BYTES) return null
                    beforeRead()
                    headerBytes++
                    if (input.read() != 10) return null
                    return out.toString(Charsets.US_ASCII.name())
                }
                if (value !in 32..126 && value != 9) return null
                out.write(value)
            }
            return null
        }
        val status = line() ?: return null
        if (!Regex("HTTP/1\\.[01] 200(?: .*)?").matches(status)) return null
        var length: Int? = null
        while (true) {
            val header = line() ?: return null
            if (header.isEmpty()) break
            val separator = header.indexOf(':')
            if (separator <= 0) return null
            val name = header.substring(0, separator)
            if (!Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+").matches(name)) return null
            val value = header.substring(separator + 1).trim()
            when (name.lowercase(java.util.Locale.ROOT)) {
                "content-length" -> {
                    if (length != null || value.isEmpty() || value.any { it !in '0'..'9' }) return null
                    length = value.toIntOrNull()?.takeIf { it in 1..UpnpDescriptionParser.MAX_BYTES } ?: return null
                }
                "transfer-encoding" -> return null
                "content-encoding" -> if (!value.equals("identity", ignoreCase = true)) return null
            }
        }
        val body = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        val limit = length ?: UpnpDescriptionParser.MAX_BYTES + 1
        while (body.size() < limit) {
            beforeRead()
            val count = input.read(buffer, 0, minOf(buffer.size, limit - body.size()))
            if (count < 0) break
            if (count == 0) return null
            body.write(buffer, 0, count)
        }
        if (length != null && body.size() != length) return null
        if (body.size() !in 1..UpnpDescriptionParser.MAX_BYTES) return null
        return body.toByteArray()
    }
}
