package com.langhost.ui.screens.settings

import com.langhost.data.update.*
import org.junit.Assert.*
import org.junit.Test

class UpdateCenterPresentationTest {
    private val release = ReleaseCheck.Available(
        ReleaseMetadata(1, "com.langhost", "1.0.1", 6, "LanGhost-1.0.1.apk", 123, "a".repeat(64)), "Notes")
    private val available = UpdateCheckState(result = release)

    @Test fun actionsRequireMatchingAvailableReleaseAndPhase() {
        assertEquals(UpdateAction.NONE, updateAction(UpdateCheckState(), ApkDownloadState.Verified))
        assertEquals(UpdateAction.NONE, updateAction(available.copy(checking = true), ApkDownloadState.Verified))
        assertEquals(UpdateAction.DOWNLOAD, updateAction(available, ApkDownloadState.Idle))
        assertEquals(UpdateAction.CANCEL, updateAction(available, ApkDownloadState.Verifying))
        assertEquals(UpdateAction.INSTALL, updateAction(available, ApkDownloadState.Verified))
        assertEquals(UpdateAction.RETRY, updateAction(available, ApkDownloadState.IntegrityFailure))
        assertEquals(UpdateAction.NONE, updateAction(available, ApkDownloadState.InstallerOpen))
    }

    @Test fun checksDisabledDuringOperationsOrUnavailableStorage() {
        assertTrue(updateCheckEnabled(available, ApkDownloadState.Idle, true))
        assertFalse(updateCheckEnabled(available, ApkDownloadState.Idle, false))
        assertFalse(updateCheckEnabled(available.copy(checking = true), ApkDownloadState.Idle, true))
        assertFalse(updateCheckEnabled(available, ApkDownloadState.Running(DownloadProgress(0, 1, 0)), true))
        assertFalse(updateCheckEnabled(available, ApkDownloadState.Verifying, true))
        assertFalse(updateCheckEnabled(available, ApkDownloadState.PreparingInstall, true))
        assertFalse(updateCheckEnabled(available, ApkDownloadState.InstallerOpen, true))
    }

    @Test fun progressBoundedAndNotesRenderedAsPlainText() {
        assertEquals(0f, updateFraction(1, 0), 0f)
        assertEquals(0f, updateFraction(-1, 10), 0f)
        assertEquals(.5f, updateFraction(5, 10), 0f)
        assertEquals(1f, updateFraction(20, 10), 0f)
        assertEquals("Notes\n**plain**", plainReleaseNotes(" Notes\u202e\n**plain**\u0000 "))
        assertEquals(6000, plainReleaseNotes("a".repeat(7000)).length)
    }
}
