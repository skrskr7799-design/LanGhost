package com.langhost.data

internal fun wifiObservationAge(observedElapsedMs: Long?, nowElapsedMs: Long): Long? =
    observedElapsedMs?.takeIf { it > 0 && it <= nowElapsedMs }?.let { nowElapsedMs-it }

internal fun wifiStandardLabel(standard: Int?): String? = when(standard) {
    1 -> "802.11a/b/g"
    4 -> "Wi-Fi 4"
    5 -> "Wi-Fi 5"
    6 -> "Wi-Fi 6"
    7 -> "WiGig (802.11ad)"
    8 -> "Wi-Fi 7"
    else -> null
}
