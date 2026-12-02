package com.langhost.data.update

import android.content.Context
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

internal enum class UpdateNotice { TOO_SOON, STORAGE_UNAVAILABLE }

internal data class UpdateCheckState(
    val checking: Boolean = false,
    val result: ReleaseCheck? = null,
    val notice: UpdateNotice? = null
)

/** One process-wide coordinator; activity recreation never creates a second request. */
internal class UpdateCheckCoordinator(context: Context) {
    private val app = context.applicationContext
    private val store = UpdatePreferencesStore(app)
    private val client = GitHubReleaseClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Mutex()
    private val mutableState = MutableStateFlow(UpdateCheckState())
    val state = mutableState.asStateFlow()
    val preferences = store.preferences

    fun setAutomatic(enabled: Boolean) {
        scope.launch {
            try {
                store.setAutomatic(enabled)
                mutableState.update { it.copy(notice = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(notice = UpdateNotice.STORAGE_UNAVAILABLE) }
            }
        }
    }

    fun checkAutomatically() { scope.launch { check(manual = false) } }
    fun checkManually() { scope.launch { check(manual = true) } }

    private suspend fun check(manual: Boolean) {
        if (!gate.tryLock()) return
        try {
            val admission = store.claim(System.currentTimeMillis(), manual)
            if (admission != CheckAdmission.ALLOWED) {
                if (manual) mutableState.update { it.copy(notice = when (admission) {
                    CheckAdmission.TOO_SOON -> UpdateNotice.TOO_SOON
                    CheckAdmission.STORAGE_UNAVAILABLE -> UpdateNotice.STORAGE_UNAVAILABLE
                    else -> null
                }) }
                return
            }
            mutableState.value = UpdateCheckState(checking = true)
            val installed = PackageInfoCompat.getLongVersionCode(
                app.packageManager.getPackageInfo(app.packageName, 0)
            )
            mutableState.value = UpdateCheckState(result = client.check(installed))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.value = UpdateCheckState(notice = UpdateNotice.STORAGE_UNAVAILABLE)
        } finally {
            mutableState.update { it.copy(checking = false) }
            gate.unlock()
        }
    }
}
