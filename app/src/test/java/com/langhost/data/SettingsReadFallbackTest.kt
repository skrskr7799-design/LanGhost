package com.langhost.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SettingsReadFallbackTest {
    @Test fun persistedPreferencesRemainAuthoritative() = runBlocking {
        val value = AppSettingsData(watchModeEnabled = true, maskNetworkIdentifiers = false)
        assertEquals(listOf(value), settingsWithReadFallback(flowOf(value)).toList())
    }

    @Test fun readFailureDisablesAutomationAndMasksIdentifiers() = runBlocking {
        var failures = 0
        val values = settingsWithReadFallback(flow<AppSettingsData> {
            emit(AppSettingsData(watchModeEnabled = true, notifyNewDevices = true))
            throw java.io.IOException("read failure")
        }) { failures++ }.toList()
        assertEquals(1, failures)
        assertEquals(2, values.size)
        assertEquals(AppSettingsData(maskNetworkIdentifiers = true), values.last())
    }

    @Test fun cancellationIsNotConvertedToFallback() = runBlocking {
        var failures = 0
        try {
            settingsWithReadFallback(flow<AppSettingsData> {
                throw CancellationException("cancelled")
            }) { failures++ }.toList()
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {
            assertEquals(0, failures)
        }
    }
}
