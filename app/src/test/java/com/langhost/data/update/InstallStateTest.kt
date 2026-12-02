package com.langhost.data.update

import org.junit.Assert.*
import org.junit.Test

class InstallStateTest {
    @Test fun installerHandoffBlocksOtherOperations() {
        assertTrue(installInProgress(ApkDownloadState.PreparingInstall))
        assertTrue(installInProgress(ApkDownloadState.InstallerOpen))
        assertFalse(installInProgress(ApkDownloadState.Verified))
        assertFalse(installInProgress(ApkDownloadState.InstallNotCompleted))
        assertFalse(installInProgress(ApkDownloadState.Idle))
    }
}
