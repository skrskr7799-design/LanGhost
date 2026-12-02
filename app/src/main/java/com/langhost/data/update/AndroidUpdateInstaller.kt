package com.langhost.data.update

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** Release-only provider; no grant is made until the user explicitly requests installation. */
class UpdateFileProvider : FileProvider()

internal enum class InstallNotice { UNSUPPORTED, PERMISSION_REQUIRED, UNAVAILABLE, NOT_COMPLETED, COMPLETED }

internal fun installInProgress(state: ApkDownloadState): Boolean =
    state == ApkDownloadState.PreparingInstall || state == ApkDownloadState.InstallerOpen

internal class AndroidUpdateInstaller(context: Context) {
    private val app = context.applicationContext

    @Suppress("DEPRECATION")
    fun supported(): Boolean = app.packageManager.getPackageInfo(
        app.packageName, PackageManager.GET_PERMISSIONS
    ).requestedPermissions.orEmpty().contains(Manifest.permission.REQUEST_INSTALL_PACKAGES)

    fun permissionGranted(): Boolean = supported() && app.packageManager.canRequestPackageInstalls()

    @Suppress("DEPRECATION")
    fun intent(apk: VerifiedApk): Intent {
        check(permissionGranted())
        val root = File(app.cacheDir, "update_staging").canonicalFile
        val file = apk.file.canonicalFile
        check(file.parentFile == root && file.name.startsWith("pending-") && file.name.endsWith(".apk"))
        val uri = FileProvider.getUriForFile(app, app.packageName + ".updates", file)
        val request = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
        val candidates = app.packageManager.queryIntentActivities(request,
            PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY)
            .mapNotNull { it.activityInfo }
            .filter { it.exported && (it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 }
            .map { ComponentName(it.packageName, it.name) }.distinct()
        val resolved = app.packageManager.resolveActivity(request,
            PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY)?.activityInfo
            ?.let { ComponentName(it.packageName, it.name) }
        val component = candidates.singleOrNull() ?: resolved?.takeIf { it in candidates }
            ?: throw IllegalStateException("No unambiguous system installer")
        return request.setComponent(component)
    }

    fun revoke(apk: VerifiedApk) {
        val uri: Uri = FileProvider.getUriForFile(app, app.packageName + ".updates", apk.file)
        app.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
