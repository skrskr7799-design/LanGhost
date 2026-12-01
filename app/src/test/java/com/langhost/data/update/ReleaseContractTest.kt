package com.langhost.data.update

import org.junit.Assert.*
import org.junit.Test

class ReleaseContractTest {
    private val metadata = ReleaseMetadata(1, "com.langhost", "1.0.1", 6,
        "LanGhost-1.0.1.apk", 14_000_000, "a".repeat(64))
    private val assets = listOf(ReleaseAsset(metadata.apkAsset, metadata.sizeBytes), ReleaseAsset("update.json", 200))

    @Test fun validatesMatchingReleaseAndStrictlyNewerBuild() {
        assertTrue(ReleaseContract.valid(metadata, "v1.0.1", assets))
        assertTrue(ReleaseContract.newer(metadata, 5))
        assertFalse(ReleaseContract.newer(metadata, 6))
        assertFalse(ReleaseContract.newer(metadata, 7))
        assertFalse(ReleaseContract.newer(metadata, 0))
    }

    @Test fun rejectsMalformedOrInconsistentMetadata() {
        listOf(metadata.copy(schemaVersion = 2), metadata.copy(packageName = "other.app"),
            metadata.copy(versionName = "1.0.1-beta"), metadata.copy(versionName = "01.0.1"),
            metadata.copy(versionCode = 0), metadata.copy(versionCode = Long.MAX_VALUE),
            metadata.copy(apkAsset = "../LanGhost-1.0.1.apk"), metadata.copy(sizeBytes = 0),
            metadata.copy(sizeBytes = ReleaseContract.MAX_APK_BYTES + 1), metadata.copy(sha256 = "A".repeat(64)))
            .forEach { assertFalse(ReleaseContract.valid(it, "v1.0.1", assets)) }
        assertFalse(ReleaseContract.valid(metadata, "v1.0.2", assets))
    }

    @Test fun rejectsMissingDuplicatedAndWrongSizedAssets() {
        assertFalse(ReleaseContract.valid(metadata, "v1.0.1", assets.take(1)))
        assertFalse(ReleaseContract.valid(metadata, "v1.0.1", assets + assets.first()))
        assertFalse(ReleaseContract.valid(metadata, "v1.0.1", assets + assets.last()))
        assertFalse(ReleaseContract.valid(metadata, "v1.0.1",
            listOf(assets.first().copy(sizeBytes = 1), assets.last())))
        assertFalse(ReleaseContract.valid(metadata, "v1.0.1",
            listOf(assets.first(), assets.last().copy(sizeBytes = 8193))))
    }
}
