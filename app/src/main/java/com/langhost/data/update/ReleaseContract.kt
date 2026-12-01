package com.langhost.data.update

/** Integrity metadata, not proof of APK authenticity. */
internal data class ReleaseMetadata(
    val schemaVersion: Int,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val apkAsset: String,
    val sizeBytes: Long,
    val sha256: String
)

internal data class ReleaseAsset(val name: String, val sizeBytes: Long)

internal object ReleaseContract {
    const val PACKAGE_NAME = "com.langhost"
    const val METADATA_ASSET = "update.json"
    const val MAX_APK_BYTES = 128L * 1024 * 1024
    const val MAX_METADATA_BYTES = 8192L
    const val MAX_VERSION_CODE = 2_100_000_000L
    private val versionPattern = Regex("(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})")
    private val hashPattern = Regex("[0-9a-f]{64}")

    fun valid(metadata: ReleaseMetadata, tag: String, assets: List<ReleaseAsset>): Boolean {
        if (metadata.schemaVersion != 1 || metadata.packageName != PACKAGE_NAME) return false
        if (!versionPattern.matches(metadata.versionName) || tag != "v" + metadata.versionName) return false
        if (metadata.versionCode !in 1L..MAX_VERSION_CODE ||
            metadata.sizeBytes !in 1L..MAX_APK_BYTES || !hashPattern.matches(metadata.sha256)) return false
        if (metadata.apkAsset != "LanGhost-" + metadata.versionName + ".apk") return false
        val apk = assets.filter { it.name == metadata.apkAsset }.singleOrNull() ?: return false
        val manifest = assets.filter { it.name == METADATA_ASSET }.singleOrNull() ?: return false
        return apk.sizeBytes == metadata.sizeBytes && manifest.sizeBytes in 1L..MAX_METADATA_BYTES
    }

    fun newer(metadata: ReleaseMetadata, installedCode: Long): Boolean =
        installedCode > 0 && metadata.versionCode in 1L..MAX_VERSION_CODE && metadata.versionCode > installedCode
}
