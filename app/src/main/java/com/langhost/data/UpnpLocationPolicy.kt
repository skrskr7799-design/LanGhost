package com.langhost.data

import java.net.URI

/**
 * Untrusted SSDP LOCATION: only a literal private IPv4 URL matching the sender.
 * Future transport must also check captured subnet, bind to captured Network,
 * disallow redirects and never persist or log the returned URI.
 */
internal object UpnpLocationPolicy {
    fun eligible(location: String?, responderIp: String): URI? {
        if (location.isNullOrBlank() || location.length > 2048) return null
        if (!DeviceProbe.isPrivateIpv4(responderIp)) return null
        if (location.any { it.isWhitespace() || Character.isISOControl(it) }) return null
        val uri = try { URI(location) } catch (_: Exception) { return null }
        if (!uri.scheme.equals("http", ignoreCase = true) || uri.isOpaque) return null
        if (uri.host != responderIp || uri.rawUserInfo != null) return null
        if (uri.rawQuery != null || uri.rawFragment != null) return null
        if (uri.port != -1 && uri.port !in 1..65535) return null
        val authority = if (uri.port == -1) responderIp else "$responderIp:${uri.port}"
        if (uri.rawAuthority != authority) return null
        if (uri.rawPath.isNullOrEmpty() || !uri.rawPath.startsWith("/")) return null
        return uri
    }
}
