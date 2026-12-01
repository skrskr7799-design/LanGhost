package com.langhost.data.model

data class NetworkInfo(
    val ssid: String = "—",
    val bssid: String = "—",
    val signalDbm: Int = 0,
    val frequencyMhz: Int = 0,
    val linkSpeedMbps: Int = 0,
    val channel: Int = 0,
    val security: String = "—",
    val ipAddress: String = "—",
    val gateway: String = "—",
    val netmask: String = "—",
    val dns1: String = "—",
    val dns2: String = "—",
    val networkId: Int = -1,
    /** Active Android interface used to scope interface-specific observations such as ARP. */
    val interfaceName: String = "",
    val isConnected: Boolean = false,
    val ipv6Addresses: List<Ipv6Prefix> = emptyList(),
    val ipv6Gateways: List<String> = emptyList(),
    val ipv6DnsServers: List<String> = emptyList(),
    val transport: NetworkTransport = NetworkTransport.UNKNOWN
) {
    val hasIpv4: Boolean get() = ipAddress.isNotBlank() && ipAddress != "—" && ipAddress != "0.0.0.0"
    val hasIpv6: Boolean get() = ipv6Addresses.isNotEmpty()

    val signalLevel: Int
        get() = when {
            signalDbm == 0 -> 0 // 0 means unavailable in this model, not an exceptionally strong signal.
            signalDbm >= -50 -> 4
            signalDbm >= -60 -> 3
            signalDbm >= -70 -> 2
            signalDbm >= -80 -> 1
            else -> 0
        }

    val frequencyBand: String
        get() = when {
            frequencyMhz in 2400..2500 -> "2.4 GHz"
            frequencyMhz in 4900..5900 -> "5 GHz"
            frequencyMhz in 5900..7200 -> "6 GHz"
            else -> "—"
        }
}

/** Address of the current Android interface, with its advertised prefix length. */
data class Ipv6Prefix(val address: String, val prefixLength: Int)

enum class NetworkTransport { WIFI, ETHERNET, VPN, CELLULAR, OTHER, UNKNOWN }
