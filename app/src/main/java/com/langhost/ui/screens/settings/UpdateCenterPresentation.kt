package com.langhost.ui.screens.settings

import com.langhost.data.update.ApkDownloadState
import com.langhost.data.update.ReleaseCheck
import com.langhost.data.update.UpdateCheckState
import com.langhost.data.update.installInProgress

internal enum class UpdateAction { NONE, DOWNLOAD, RETRY, CANCEL, INSTALL }

internal fun updateAction(check: UpdateCheckState, download: ApkDownloadState): UpdateAction {
    if (check.checking || check.result !is ReleaseCheck.Available || installInProgress(download)) return UpdateAction.NONE
    return when (download) {
        ApkDownloadState.Idle -> UpdateAction.DOWNLOAD
        is ApkDownloadState.Running, ApkDownloadState.Verifying -> UpdateAction.CANCEL
        ApkDownloadState.Verified -> UpdateAction.INSTALL
        ApkDownloadState.Cancelled, ApkDownloadState.Failed, ApkDownloadState.IntegrityFailure,
        is ApkDownloadState.VerificationFailed, ApkDownloadState.InstallNotCompleted -> UpdateAction.RETRY
        else -> UpdateAction.NONE
    }
}

internal fun updateCheckEnabled(check: UpdateCheckState, download: ApkDownloadState, preferencesAvailable: Boolean): Boolean =
    preferencesAvailable && !check.checking && download !is ApkDownloadState.Running &&
        download != ApkDownloadState.Verifying && !installInProgress(download)

internal fun updateFraction(received: Long, total: Long): Float =
    if (total <= 0) 0f else (received.toDouble() / total).coerceIn(0.0, 1.0).toFloat()

internal fun plainReleaseNotes(notes: String): String =
    notes.take(6000).filter { (!Character.isISOControl(it) || it == '\n' || it == '\t') &&
        Character.getType(it) != Character.FORMAT.toInt() }.trim()
