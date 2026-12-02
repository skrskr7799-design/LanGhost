package com.langhost.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest

internal data class ApkIdentity(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val signerSha256: Set<String>
)

internal enum class ApkRejection { UNREADABLE, PACKAGE, VERSION, SIGNER }

internal object ApkIdentityPolicy {
    private val hash = Regex("[0-9a-f]{64}")

    fun reject(metadata: ReleaseMetadata, installed: ApkIdentity, candidate: ApkIdentity): ApkRejection? {
        if (installed.packageName != ReleaseContract.PACKAGE_NAME ||
            candidate.packageName != installed.packageName ||
            candidate.packageName != metadata.packageName) return ApkRejection.PACKAGE
        if (!ReleaseContract.newer(metadata, installed.versionCode) ||
            candidate.versionCode != metadata.versionCode ||
            candidate.versionName != metadata.versionName) return ApkRejection.VERSION
        if (installed.signerSha256.isEmpty() || candidate.signerSha256.isEmpty() ||
            installed.signerSha256.any { !hash.matches(it) } ||
            candidate.signerSha256 != installed.signerSha256) return ApkRejection.SIGNER
        return null
    }
}

internal class ApkVerificationException(val reason: ApkRejection) :
    java.io.IOException("APK identity rejected")

/** A preflight-passed file; Android's package installer still enforces signature verification. */
internal data class VerifiedApk(val file: File, val metadata: ReleaseMetadata)

internal class ApkVerifier(context: Context) {
    private val app = context.applicationContext

    suspend fun verify(file: File, metadata: ReleaseMetadata): VerifiedApk {
        val coroutine = currentCoroutineContext()
        if (!file.isFile) throw ApkVerificationException(ApkRejection.UNREADABLE)
        if (file.length() != metadata.sizeBytes) throw DownloadIntegrityException()
        // Re-read the actual on-disk APK. Do not rely on a hash calculated before the write.
        try {
            file.inputStream().use { input ->
                copyApk(input, object : OutputStream() {
                    override fun write(b: Int) {}
                    override fun write(b: ByteArray, off: Int, len: Int) {}
                }, metadata.sizeBytes, metadata.sha256, checkpoint = { coroutine.ensureActive() })
            }
        } catch (mismatch: DownloadIntegrityException) {
            throw mismatch
        } catch (_: java.io.IOException) {
            throw ApkVerificationException(ApkRejection.UNREADABLE)
        } catch (_: SecurityException) {
            throw ApkVerificationException(ApkRejection.UNREADABLE)
        }
        coroutine.ensureActive()
        val (installed, candidate) = try {
            readIdentities(file)
        } catch (rejected: ApkVerificationException) {
            throw rejected
        } catch (_: PackageManager.NameNotFoundException) {
            throw ApkVerificationException(ApkRejection.UNREADABLE)
        } catch (_: RuntimeException) {
            throw ApkVerificationException(ApkRejection.UNREADABLE)
        }
        val rejected = ApkIdentityPolicy.reject(metadata, installed, candidate)
        if (rejected != null) throw ApkVerificationException(rejected)
        coroutine.ensureActive()
        return VerifiedApk(file, metadata)
    }

    @Suppress("DEPRECATION")
    private fun readIdentities(file: File): Pair<ApkIdentity, ApkIdentity> {
        val pm = app.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(app.packageName, flags)
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw ApkVerificationException(ApkRejection.UNREADABLE)
        return identity(installed) to identity(archive)
    }

    @Suppress("DEPRECATION")
    private fun identity(info: PackageInfo): ApkIdentity {
        // Exact current signer set only, never trust a historical certificate alone.
        // No fallback to a weaker flag if modern Android cannot read signing info.
        val certificates = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners
            else info.signatures
        val signers = certificates.orEmpty().map { certificate ->
            MessageDigest.getInstance("SHA-256").digest(certificate.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 255) }
        }.toSet()
        return ApkIdentity(info.packageName.orEmpty(), info.versionName.orEmpty(),
            PackageInfoCompat.getLongVersionCode(info), signers)
    }
}
