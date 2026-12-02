package com.langhost.data.update

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.CancellationException

class ApkDownloadTest {
    private val bytes = "test payload".toByteArray()
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private val metadata = ReleaseMetadata(1, "com.langhost", "1.0.1", 6,
        "LanGhost-1.0.1.apk", bytes.size.toLong(), hash)

    @Test fun streamsExactPayloadAndReportsProgress() {
        val output = ByteArrayOutputStream()
        var progress = 0L
        copyApk(ByteArrayInputStream(bytes), output, bytes.size.toLong(), hash, progress = { progress = it })
        assertArrayEquals(bytes, output.toByteArray())
        assertEquals(bytes.size.toLong(), progress)
    }

    @Test fun rejectsTruncatedOversizedAndWrongHashPayloads() {
        for ((payload, expectedHash) in listOf(bytes.copyOf(2) to hash,
            (bytes + byteArrayOf(1)) to hash, bytes to "0".repeat(64))) {
            try {
                copyApk(ByteArrayInputStream(payload), ByteArrayOutputStream(), bytes.size.toLong(), expectedHash)
                fail("Expected rejection")
            } catch (_: DownloadIntegrityException) {}
        }
    }

    @Test fun cancellationPropagatesBeforeWriting() {
        val output = ByteArrayOutputStream()
        try {
            copyApk(ByteArrayInputStream(bytes), output, bytes.size.toLong(), hash,
                checkpoint = { throw CancellationException() })
            fail("Expected cancellation")
        } catch (_: CancellationException) {}
        assertEquals(0, output.size())
    }

    @Test fun constructsOnlyCanonicalAssetUrl() {
        assertEquals("https://github.com/skrskr7799-design/LanGhost/releases/download/v1.0.1/LanGhost-1.0.1.apk",
            GitHubReleaseUrls.apk(metadata).toString())
        assertNull(GitHubReleaseUrls.apk(metadata.copy(apkAsset = "../other.apk")))
        assertNull(GitHubReleaseUrls.apk(metadata.copy(versionName = "1.0.1-beta")))
        assertNull(GitHubReleaseUrls.apk(metadata.copy(sizeBytes = ReleaseContract.MAX_APK_BYTES + 1)))
    }
}
