package com.langhost.data

import com.langhost.data.model.ScanProgress
import com.langhost.data.model.ScanStage
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Single inventory scan lifecycle; late updates cannot revive a cancelled or finished scan. */
internal class ScanSessionController {
    private val lock = Any()
    private var owner: Job? = null
    private val state = MutableStateFlow(ScanProgress())
    val progress = state.asStateFlow()

    fun begin(job: Job): Boolean = synchronized(lock) {
        if (owner != null || !job.isActive) return@synchronized false
        owner = job
        state.value = ScanProgress(ScanStage.PREPARING)
        true
    }

    fun update(job: Job, stage: ScanStage, completed: Int = 0, total: Int = 0): Boolean = synchronized(lock) {
        if (owner !== job || !job.isActive || !state.value.canCancel) return@synchronized false
        val count = total.coerceAtLeast(0)
        state.value = ScanProgress(stage, completed.coerceIn(0, count), count)
        true
    }

    fun cancel(): Boolean {
        val job = synchronized(lock) {
            if (!state.value.canCancel) return false
            val current = owner ?: return false
            state.value = state.value.copy(stage = ScanStage.CANCELLING)
            current
        }
        job.cancel(CancellationException("Inventory scan cancelled"))
        return true
    }

    fun finish(job: Job, stage: ScanStage) = synchronized(lock) {
        if (owner !== job) return@synchronized
        state.value = ScanProgress(stage)
        owner = null
    }
}
