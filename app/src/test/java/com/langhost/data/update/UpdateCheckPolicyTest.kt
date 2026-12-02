package com.langhost.data.update

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateCheckPolicyTest {
    private val now = 2_000_000_000_000L

    @Test fun automaticChecksDefaultToEnabledAndRespectDailyInterval() {
        assertEquals(CheckAdmission.ALLOWED, UpdateCheckPolicy.admission(UpdatePreferences(), now, false))
        val previous = UpdatePreferences(lastAttemptMs = now - UpdateCheckPolicy.AUTO_INTERVAL_MS + 1)
        assertEquals(CheckAdmission.TOO_SOON, UpdateCheckPolicy.admission(previous, now, false))
        assertEquals(CheckAdmission.ALLOWED, UpdateCheckPolicy.admission(previous, now + 1, false))
    }

    @Test fun disabledAutomaticChecksDoNotDisableManualChecks() {
        val disabled = UpdatePreferences(automatic = false)
        assertEquals(CheckAdmission.DISABLED, UpdateCheckPolicy.admission(disabled, now, false))
        assertEquals(CheckAdmission.ALLOWED, UpdateCheckPolicy.admission(disabled, now, true))
    }

    @Test fun manualAttemptsHaveShortCooldownAndAlsoCountForAutomaticChecks() {
        val previous = UpdatePreferences(lastAttemptMs = now)
        assertEquals(CheckAdmission.TOO_SOON, UpdateCheckPolicy.admission(previous, now + 59_999, true))
        assertEquals(CheckAdmission.ALLOWED, UpdateCheckPolicy.admission(previous, now + 60_000, true))
        assertEquals(CheckAdmission.TOO_SOON, UpdateCheckPolicy.admission(previous, now + 60_000, false))
    }

    @Test fun storageFailureFailsClosedAndClockCorrectionCanRecover() {
        val unavailable = UpdatePreferences(available = false)
        assertEquals(CheckAdmission.STORAGE_UNAVAILABLE, UpdateCheckPolicy.admission(unavailable, now, true))
        assertEquals(CheckAdmission.STORAGE_UNAVAILABLE, UpdateCheckPolicy.admission(UpdatePreferences(), 0, false))
        assertEquals(CheckAdmission.ALLOWED, UpdateCheckPolicy.admission(UpdatePreferences(lastAttemptMs = now + 1), now, false))
    }
}
