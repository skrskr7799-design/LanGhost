package com.langhost.data

import com.langhost.data.model.Device

/**
 * Presentation-only masking for network identifiers.
 * Raw values remain untouched for discovery, diagnostics and network actions.
 */
object PrivacyFormatter {
    fun ip(value: String, enabled: Boolean): String {
        if (!enabled || value.isBlank() || value == "—") return value
        return if (value.contains(':')) {
            // Full IPv6 mask avoids leaking embedded IPv4 or interface scope identifiers.
            "••••:••••"
        } else if (value.contains('.')) {
            val parts = value.split('.')
            if (parts.size == 4) "${parts[0]}.${parts[1]}.••.••" else "••••"
        } else "••••"
    }

    fun mac(value: String, enabled: Boolean): String {
        if (!enabled || value.isBlank() || value == "—") return value
        val separator = if (value.contains('-')) "-" else ":"
        val parts = value.split(separator)
        return if (parts.size == 6) "••$separator••$separator••$separator••$separator••$separator${parts.last()}" else "••:••:••:••:••:••"
    }

    fun bssid(value: String, enabled: Boolean): String = mac(value, enabled)

    /** Mask the known endpoint identifiers even when reused in a device label. */
    fun deviceText(value: String, device: Device, enabled: Boolean): String {
        if (!enabled) return value
        var result = value
        if (device.ip.isNotBlank()) result = result.replace(device.ip, ip(device.ip, true))
        if (device.mac.isNotBlank()) {
            result = result.replace(device.mac, mac(device.mac, true), ignoreCase = true)
            val alternate = if (device.mac.contains(':')) device.mac.replace(':', '-')
                else device.mac.replace('-', ':')
            result = result.replace(alternate, mac(alternate, true), ignoreCase = true)
        }
        return result
    }

    /** Saved WoL profile names may have originated from an advertised label. */
    fun savedProfileName(name: String, enabled: Boolean): String =
        if (enabled) "Устройство" else name

    fun deviceName(device: Device, enabled: Boolean): String {
        if (!enabled) return device.displayName
        // Advertised labels can embed personal names or arbitrary identifiers
        // that cannot be reliably redacted. Hide these automatic fallbacks.
        val label = when {
            device.nickname.isNotBlank() -> device.nickname
            device.hostname.isNotBlank() && device.hostname != device.ip -> device.hostname
            device.vendor.isNotBlank() && device.vendor != "Random MAC" -> device.vendor
            else -> device.ip
        }
        return deviceText(label, device, true)
    }
}
