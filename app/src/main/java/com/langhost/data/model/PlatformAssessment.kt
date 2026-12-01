package com.langhost.data.model

/** Heuristic platform hints, not fingerprint-based OS verification. */
internal object PlatformAssessment {
    data class Result(val name: String = "Unknown", val signals: List<String> = emptyList())

    fun assess(hostname: String, ports: List<Int>, http: String = "", evidence: List<ProtocolEvidence> = emptyList()): Result {
        val host = hostname.lowercase(java.util.Locale.ROOT)
        val web = http.lowercase(java.util.Locale.ROOT)
        val candidates = linkedMapOf<String, MutableSet<String>>()
        fun add(name: String, signal: String) { candidates.getOrPut(name) { linkedSetOf() }.add(signal) }
        fun token(vararg words: String): Boolean = words.any {
            Regex("(^|[^a-z0-9])" + Regex.escape(it) + "([^a-z0-9]|$)").containsMatchIn(host)
        }
        if (token("iphone", "ipad")) add("iOS / iPadOS", "hostname:apple-mobile")
        if (token("macbook", "imac", "mac-mini", "macmini")) add("macOS", "hostname:mac")
        if (token("android")) add("Android", "hostname:android")
        if (token("windows", "windows-pc")) add("Windows", "hostname:windows")
        if (token("ubuntu", "debian", "fedora", "archlinux", "raspbian", "linux")) add("Linux", "hostname:linux")
        if (token("freebsd")) add("FreeBSD", "hostname:freebsd")
        if ("routeros" in web) add("RouterOS", "http:routeros")
        if ("openwrt" in web || "luci - openwrt" in web) add("OpenWrt", "http:openwrt")
        if ("proxmox virtual environment" in web || "proxmox ve" in web) add("Proxmox VE", "http:proxmox")
        if ("synology diskstation" in web || "synology dsm" in web) add("Synology DSM", "http:dsm")
        if ("qnap qts" in web) add("QNAP QTS", "http:qts")
        // Explicit product/OS labels are hints; generic service names and brands
        // alone do not identify a platform. Do not infer Android from ADB alone.
        fun label(raw: String, signal: String) {
            val text = raw.take(256).lowercase(java.util.Locale.ROOT)
                .replace(Regex("[_\\s-]+"), " ")
            fun has(pattern: String) =
                Regex("(?<![a-z0-9])(?:$pattern)(?![a-z0-9])").containsMatchIn(text)
            if (has("iphone(?:[0-9]+)?|ipad(?:[0-9]+)?")) add("iOS / iPadOS", signal)
            if (has("macbook(?:air|pro)?|imac|mac mini|macmini")) add("macOS", signal)
            if (has("android|galaxy tab|galaxy [saz][0-9]+[a-z0-9]*|sm [xtsagf][0-9]{3,4}[a-z0-9]*|pixel tablet|pixel [0-9]+[a-z0-9]*")) add("Android", signal)
        }
        label(host, "hostname:product")
        evidence.take(32).forEach { item ->
            when (item.source) {
                ProtocolEvidenceSource.DNS_SD -> label(item.serviceName, "dns-sd:device-name")
                ProtocolEvidenceSource.SSDP -> if (item.isUpnpDescription) {
                    label(item.friendlyName, "ssdp:device-name")
                    label(item.model, "ssdp:product-model")
                }
            }
        }
        val serverHints = linkedSetOf<String>()
        evidence.take(32).filter { it.source == ProtocolEvidenceSource.SSDP }.forEach { item ->
            val server = item.server.lowercase()
            // UPnP SERVER can describe a proxy, so do not treat it as verified.
            when {
                server.startsWith("linux/") -> serverHints += "Linux"
                server.startsWith("windows/") -> serverHints += "Windows"
                server.startsWith("freebsd/") -> serverHints += "FreeBSD"
            }
        }
        // A generic Linux banner is compatible with these more specific platforms,
        // but a contradictory banner is not silently discarded. A lone SSDP
        // SERVER banner can describe a proxy/library, not the endpoint's OS.
        val linuxPlatforms = setOf("Android", "OpenWrt", "Proxmox VE", "Synology DSM", "QNAP QTS")
        if (candidates.size == 1) {
            val platform = candidates.keys.single()
            val compatible = serverHints.all { it == platform || (it == "Linux" && platform in linuxPlatforms) }
            if (!compatible) return Result()
            if (platform in serverHints) add(platform, "ssdp:server")
        }
        // Generic SSH, RDP, SMB, VNC, DNS and web services are not OS evidence.
        // WinRM + explicit Windows hostname is corroboration, not a standalone fingerprint.
        if ("Windows" in candidates && (5985 in ports || 5986 in ports)) add("Windows", "port:winrm")
        if (candidates.size != 1) return Result()
        val entry = candidates.entries.single()
        return Result(entry.key, entry.value.toList())
    }

    fun virtualHint(registrant: String, mac: String): String {
        val v = registrant.lowercase()
        return when {
            "vmware" in v -> "VMware MAC assignment"
            "parallels" in v -> "Parallels MAC assignment"
            "xensource" in v || "xen source" in v -> "Xen MAC assignment"
            mac.replace("-", ":").uppercase().startsWith("00:15:5D:") -> "Hyper-V-associated MAC prefix"
            else -> ""
        }
    }
}
