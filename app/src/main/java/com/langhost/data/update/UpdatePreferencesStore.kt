package com.langhost.data.update

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.updatePreferencesStore by preferencesDataStore(name = "update_preferences")

internal class UpdatePreferencesStore(context: Context) {
    private val store = context.applicationContext.updatePreferencesStore
    private val automaticKey = booleanPreferencesKey("automatic")
    private val lastAttemptKey = longPreferencesKey("last_attempt_ms")

    private fun read(prefs: Preferences) = UpdatePreferences(
        automatic = prefs[automaticKey] ?: true,
        lastAttemptMs = prefs[lastAttemptKey] ?: 0L
    )

    val preferences = store.data.map(::read).catch { error ->
        if (error is CancellationException) throw error
        if (error !is Exception) throw error
        emit(UpdatePreferences(automatic = false, available = false))
    }

    suspend fun setAutomatic(enabled: Boolean) {
        store.edit { it[automaticKey] = enabled }
    }

    /** Persist the attempt BEFORE the request, including failed/offline attempts. */
    suspend fun claim(nowMs: Long, manual: Boolean): CheckAdmission {
        var decision = CheckAdmission.STORAGE_UNAVAILABLE
        store.edit { prefs ->
            decision = UpdateCheckPolicy.admission(read(prefs), nowMs, manual)
            if (decision == CheckAdmission.ALLOWED) prefs[lastAttemptKey] = nowMs
        }
        return decision
    }
}
