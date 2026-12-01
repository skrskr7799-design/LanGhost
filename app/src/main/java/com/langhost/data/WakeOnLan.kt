package com.langhost.data

import android.net.Network
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import com.langhost.data.network.Ipv4Subnet
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

object WakeOnLan {

    /**
     * Send magic packet to wake device by MAC address.
     * @return true if packet was sent successfully
     */
    internal suspend fun send(macAddress: String, broadcastIp: String, port: Int, network: Network): Boolean =
        withContext(Dispatchers.IO) {
            try {
                if (port !in 1..65535 || Ipv4Subnet.parseAddress(broadcastIp) == null) return@withContext false
                val macBytes = parseMac(macAddress) ?: return@withContext false
                if (macBytes.all { it == 0.toByte() } || (macBytes[0].toInt() and 1) != 0) return@withContext false
                val packetData = ByteArray(6 + 16 * macBytes.size)

                // First 6 bytes: 0xFF
                for (i in 0 until 6) {
                    packetData[i] = 0xFF.toByte()
                }

                // Repeat MAC 16 times
                for (i in 0 until 16) {
                    System.arraycopy(macBytes, 0, packetData, 6 + i * macBytes.size, macBytes.size)
                }

                val address = InetAddress.getByName(broadcastIp)
                DatagramSocket().use { socket ->
                    network.bindSocket(socket)
                    socket.broadcast = true
                    val packet = DatagramPacket(packetData, packetData.size, address, port)
                    socket.send(packet)
                }
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                false
            }
        }

    private fun parseMac(mac: String): ByteArray? {
        val clean = mac.replace(":", "").replace("-", "").replace(".", "")
        if (clean.length != 12) return null
        return try {
            ByteArray(6) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (e: Exception) {
            null
        }
    }
}

/** Only the broadcast of the connected IPv4 subnet is permitted. No DNS or remote relay. */
internal fun localWakeBroadcast(ip: String, netmask: String, requested: String): String? {
    val subnet = runCatching { Ipv4Subnet.fromAddressAndNetmask(ip, netmask) }.getOrNull() ?: return null
    if (subnet.prefixLength !in 1..30 || !subnet.isUsableHost(ip)) return null
    val actual = subnet.broadcastAddressString()
    return actual.takeIf { requested == "255.255.255.255" || requested == actual }
}
