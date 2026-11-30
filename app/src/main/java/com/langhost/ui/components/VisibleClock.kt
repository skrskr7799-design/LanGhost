package com.langhost.ui.components

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

@Composable
internal fun rememberVisibleClock(monotonic: Boolean = false): State<Long> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun now(): Long = if (monotonic) SystemClock.elapsedRealtime() else System.currentTimeMillis()
    return produceState(now(), lifecycle, monotonic) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = now()
                delay(15_000)
            }
        }
    }
}
