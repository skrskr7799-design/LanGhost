package com.langhost.data.update

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.URI

class GitHubReleaseClientTest {
    private val json = """{"schemaVersion":1,"packageName":"com.langhost","versionName":"1.0.1","versionCode":6,"apkAsset":"LanGhost-1.0.1.apk","sizeBytes":14000000,"sha256":"HASH"}"""
        .replace("HASH", "a".repeat(64))
    private val bytes = json.toByteArray()
    private val release = StableRelease("v1.0.1", false, false,
        listOf(ReleaseAsset("LanGhost-1.0.1.apk", 14_000_000), ReleaseAsset("update.json", bytes.size.toLong())), "Notes")

    @Test fun strictMetadataRejectsDuplicateMissingCoercedAndTrailingValues() {
        assertEquals(6L, ReleaseMetadataParser.parse(" \n" + json + "\r\n")?.versionCode)
        listOf(json.replace("\"versionCode\":6", "\"versionCode\":\"6\""),
            json.replace("\"versionCode\":6", "\"versionCode\":06"),
            json.replace("\"versionCode\":6", "\"versionCode\":6,\"versionCode\":7"),
            json.replace("\"versionCode\":6,", ""),
            json.dropLast(1) + ",\"other\":1}",
            json + " false", json.replace("\"versionCode\":6", "\"versionCode\":6.0")
        ).forEach { assertNull(it, ReleaseMetadataParser.parse(it)) }
    }

    @Test fun selectsOnlyNewerValidStableRelease() = runBlocking {
        val result = evaluateRelease(release, 5) { uri, limit ->
            assertEquals("https://github.com/skrskr7799-design/LanGhost/releases/download/v1.0.1/update.json", uri.toString())
            assertEquals(bytes.size, limit)
            bytes
        }
        assertTrue(result is ReleaseCheck.Available)
        assertEquals(ReleaseCheck.Current, evaluateRelease(release, 6) { _, _ -> bytes })
        assertEquals(ReleaseCheck.Current, evaluateRelease(release, 7) { _, _ -> bytes })
        for (bad in listOf(release.copy(draft = true), release.copy(prerelease = true),
            release.copy(tag = "v1.0.1-beta"), release.copy(assets = release.assets.take(1)),
            release.copy(assets = release.assets + release.assets.last()))) {
            assertEquals(ReleaseCheck.InvalidRelease, evaluateRelease(bad, 5) { _, _ -> error("must not fetch") })
        }
        assertEquals(ReleaseCheck.InvalidRelease, evaluateRelease(release, 5) { _, _ -> byteArrayOf() })
    }

    @Test fun onlyKnownLegacyReleaseIsAcceptedWithoutManifest() = runBlocking {
        val legacy = release.copy(tag = "v1.0.0", assets = emptyList())
        assertEquals(ReleaseCheck.Current, evaluateRelease(legacy, 5) { _, _ -> error("must not fetch") })
        assertEquals(ReleaseCheck.InvalidRelease, evaluateRelease(legacy, 4) { _, _ -> error("must not fetch") })
        assertEquals(ReleaseCheck.InvalidRelease, evaluateRelease(legacy.copy(tag = "v1.0.2"), 5) { _, _ -> error("must not fetch") })
    }

    @Test fun redirectsAreRestrictedToExactHttpsAssetHosts() {
        val initial = requireNotNull(GitHubReleaseUrls.metadata("v1.0.1"))
        assertNotNull(GitHubReleaseUrls.assetRedirect(initial, "https://release-assets.githubusercontent.com/path?token=example"))
        listOf("http://release-assets.githubusercontent.com/path", "https://evil.test/path",
            "https://release-assets.githubusercontent.com.evil.test/path",
            "https://user@release-assets.githubusercontent.com/path",
            "https://objects.githubusercontent.com:444/path",
            "https://objects.githubusercontent.com/path#fragment", "/other"
        ).forEach { assertNull(it, GitHubReleaseUrls.assetRedirect(initial, it)) }
        assertNull(GitHubReleaseUrls.metadata("v1.0.1/other"))
    }
}
