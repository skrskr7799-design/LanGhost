package com.langhost.data.update

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class UpdateAuditTest {
    @Test fun missingStagingDirectoryIsAlreadyClean() {
        val root = Files.createTempDirectory("update-audit").toFile()
        try {
            ApkDownloader(File(root, "missing")).clear()
        } finally { root.deleteRecursively() }
    }

    @Test fun invalidStagingDirectoryFailsClosed() {
        val root = Files.createTempDirectory("update-audit").toFile()
        try {
            val invalid = File(root, "file").apply { writeText("not directory") }
            try {
                ApkDownloader(invalid).clear()
                fail("Expected cleanup failure")
            } catch (_: IOException) {}
        } finally { root.deleteRecursively() }
    }

    @Test fun cleanupRemovesOnlyStagedEntries() {
        val root = Files.createTempDirectory("update-audit").toFile()
        try {
            val staged = File(root, "pending-test.apk").apply { writeText("partial") }
            val unrelated = File(root, "other.txt").apply { writeText("keep") }
            ApkDownloader(root).clear()
            assertFalse(staged.exists())
            assertTrue(unrelated.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun invalidUtf8MetadataIsRejected() = runBlocking {
        val bytes = byteArrayOf(0xc3.toByte(), 0x28)
        val release = StableRelease("v1.0.1", false, false,
            listOf(ReleaseAsset("update.json", bytes.size.toLong())), "")
        assertEquals(ReleaseCheck.InvalidRelease, evaluateRelease(release, 5) { _, _ -> bytes })
    }
}
