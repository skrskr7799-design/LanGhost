package com.langhost.data.update

internal data class UpdatePreferences(
    val automatic: Boolean = true,
    val lastAttemptMs: Long = 0L,
    val available: Boolean = true
)

internal enum class CheckAdmission { ALLOWED, DISABLED, TOO_SOON, STORAGE_UNAVAILABLE }

internal object UpdateCheckPolicy {
    const val AUTO_INTERVAL_MS = 24L * 60 * 60 * 1000
    const val MANUAL_INTERVAL_MS = 60L * 1000

    fun admission(preferences: UpdatePreferences, nowMs: Long, manual: Boolean): CheckAdmission {
        if (!preferences.available || nowMs <= 0) return CheckAdmission.STORAGE_UNAVAILABLE
        if (!manual && !preferences.automatic) return CheckAdmission.DISABLED
        val previous = preferences.lastAttemptMs
        // A corrected wall clock must not permanently lock out update checks.
        if (previous <= 0 || nowMs < previous) return CheckAdmission.ALLOWED
        val interval = if (manual) MANUAL_INTERVAL_MS else AUTO_INTERVAL_MS
        return if (nowMs - previous >= interval) CheckAdmission.ALLOWED else CheckAdmission.TOO_SOON
    }
}
