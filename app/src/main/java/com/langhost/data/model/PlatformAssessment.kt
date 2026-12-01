package com.langhost.data.model

/** Heuristic platform hints, not fingerprint-based OS verification. */
internal object PlatformAssessment {
    data class Result(val name: String = "Unknown", val signals: List<String> = emptyList())

    fun assess(hostname: String, ports: List<Int>, http: String = "", evidence: List<ProtocolEvidence> = emptyList()): Result {
        val host = hostname.lowercase()
        val web = http.lowercase()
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
        evidence.take(32).filter { it.source == ProtocolEvidenceSource.SSDP }.forEach { item ->
            val server = item.server.lowercase()
            // UPnP SERVER can describe a proxy, so do not treat it as verified.
            when {
                server.startsWith("linux/") -> add("Linux", "ssdp:server")
                server.startsWith("windows/") -> add("Windows", "ssdp:server")
                server.startsWith("freebsd/") -> add("FreeBSD", "ssdp:server")
            }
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
