package com.langhost.data.update

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex

internal sealed interface ApkDownloadState {
    data object Idle : ApkDownloadState
    data class Running(val progress: DownloadProgress) : ApkDownloadState
    data object Cancelled : ApkDownloadState
    data object Failed : ApkDownloadState
    data object IntegrityFailure : ApkDownloadState
    data object Verifying : ApkDownloadState
    data class VerificationFailed(val reason: ApkRejection) : ApkDownloadState
    data object Verified : ApkDownloadState
    data object PreparingInstall : ApkDownloadState
    data object InstallerOpen : ApkDownloadState
    data object InstallNotCompleted : ApkDownloadState
}

internal enum class UpdateNotice { TOO_SOON, STORAGE_UNAVAILABLE }

internal data class UpdateCheckState(
    val checking: Boolean = false,
    val result: ReleaseCheck? = null,
    val notice: UpdateNotice? = null
)

/** One process-wide coordinator; activity recreation never creates a second request. */
internal class UpdateCheckCoordinator(context: Context) {
    private val app = context.applicationContext
    private val store = UpdatePreferencesStore(app)
    private val client = GitHubReleaseClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Mutex()
    private val mutableState = MutableStateFlow(UpdateCheckState())
    val state = mutableState.asStateFlow()
    val preferences = store.preferences
    private val downloader = ApkDownloader(File(app.cacheDir, "update_staging"))
    private val mutableDownload = MutableStateFlow<ApkDownloadState>(ApkDownloadState.Idle)
    val downloadState = mutableDownload.asStateFlow()
    private var downloadJob: Job? = null
    private var stagingInitialized = false
    private var stagedFile: File? = null
    private var verifiedApk: VerifiedApk? = null
    private val verifier = ApkVerifier(app)
    private val installer = AndroidUpdateInstaller(app)
    private val mutableInstallNotice = MutableStateFlow<InstallNotice?>(null)
    val installNotice = mutableInstallNotice.asStateFlow()

    /** Called from the foreground settings coroutine; launch only on the caller's UI context. */
    suspend fun install(launchInstaller: (Intent) -> Unit) {
        if (!gate.tryLock()) return
        try {
            if (mutableDownload.value != ApkDownloadState.Verified) return
            val apk = verifiedApk ?: return
            mutableInstallNotice.value = null
            if (!installer.supported()) {
                mutableInstallNotice.value = InstallNotice.UNSUPPORTED
                return
            }
            if (!installer.permissionGranted()) {
                mutableInstallNotice.value = InstallNotice.PERMISSION_REQUIRED
                return
            }
            mutableDownload.value = ApkDownloadState.PreparingInstall
            val intent = withContext(Dispatchers.IO) {
                val rechecked = verifier.verify(apk.file, apk.metadata)
                currentCoroutineContext().ensureActive()
                installer.intent(rechecked)
            }
            currentCoroutineContext().ensureActive()
            mutableDownload.value = ApkDownloadState.InstallerOpen
            try {
                launchInstaller(intent)
            } catch (error: Exception) {
                mutableDownload.value = ApkDownloadState.Verified
                try { installer.revoke(apk) } catch (_: Exception) {}
                throw error
            }
        } catch (cancelled: CancellationException) {
            if (mutableDownload.value == ApkDownloadState.PreparingInstall) {
                mutableDownload.value = ApkDownloadState.Verified
            }
            throw cancelled
        } catch (rejected: ApkVerificationException) {
            discardStaged()
            mutableDownload.value = ApkDownloadState.VerificationFailed(rejected.reason)
        } catch (_: DownloadIntegrityException) {
            discardStaged()
            mutableDownload.value = ApkDownloadState.IntegrityFailure
        } catch (_: Exception) {
            if (mutableDownload.value == ApkDownloadState.PreparingInstall) {
                mutableDownload.value = ApkDownloadState.Verified
            }
            mutableInstallNotice.value = InstallNotice.UNAVAILABLE
        } finally {
            gate.unlock()
        }
    }

    private suspend fun discardStaged() {
        withContext(Dispatchers.IO) {
            verifiedApk?.let { try { installer.revoke(it) } catch (_: Exception) {} }
            verifiedApk = null
            stagedFile = null
            try { downloader.clear() } catch (_: Exception) { stagingInitialized = false }
        }
    }

    /** Never infer success from the activity result alone. A successful self-update normally kills this process. */
    fun installerReturned() {
        scope.launch {
            gate.lock()
            try {
                if (mutableDownload.value != ApkDownloadState.InstallerOpen) return@launch
                val target = verifiedApk?.metadata?.versionCode
                val installed = try {
                    PackageInfoCompat.getLongVersionCode(app.packageManager.getPackageInfo(app.packageName, 0))
                } catch (_: Exception) { 0L }
                discardStaged()
                if (target != null && installed >= target) {
                    mutableState.value = UpdateCheckState(result = ReleaseCheck.Current)
                    mutableDownload.value = ApkDownloadState.Idle
                    mutableInstallNotice.value = InstallNotice.COMPLETED
                } else {
                    mutableDownload.value = ApkDownloadState.InstallNotCompleted
                    mutableInstallNotice.value = InstallNotice.NOT_COMPLETED
                }
            } finally {
                gate.unlock()
            }
        }
    }

    fun permissionSettingsReturned() {
        mutableInstallNotice.value = try {
            if (installer.permissionGranted()) null else InstallNotice.PERMISSION_REQUIRED
        } catch (_: Exception) { InstallNotice.UNAVAILABLE }
    }

    private fun initializeStaging() {
        if (!stagingInitialized) {
            downloader.clear()
            stagingInitialized = true
        }
    }

    @Synchronized
    fun startDownload() {
        if (downloadJob?.isCompleted == false) return
        if (mutableState.value.checking || mutableDownload.value == ApkDownloadState.Verified || installInProgress(mutableDownload.value)) return
        val release = mutableState.value.result as? ReleaseCheck.Available ?: return
        val job = scope.launch(start = CoroutineStart.LAZY) { download(release) }
        downloadJob = job
        job.start()
    }

    @Synchronized
    fun cancelDownload() { downloadJob?.cancel() }

    private suspend fun download(release: ReleaseCheck.Available) {
        if (!gate.tryLock()) return
        var completed = false
        try {
            if (mutableState.value.result != release || installInProgress(mutableDownload.value)) return
            mutableInstallNotice.value = null
            mutableDownload.value = ApkDownloadState.Running(DownloadProgress(0, release.metadata.sizeBytes, 0))
            initializeStaging()
            val installed = PackageInfoCompat.getLongVersionCode(app.packageManager.getPackageInfo(app.packageName, 0))
            if (!ReleaseContract.newer(release.metadata, installed)) throw DownloadIntegrityException()
            val file = downloader.download(release.metadata) {
                mutableDownload.value = ApkDownloadState.Running(it)
            }
            stagedFile = file
            currentCoroutineContext().ensureActive()
            mutableDownload.value = ApkDownloadState.Verifying
            verifiedApk = verifier.verify(file, release.metadata)
            currentCoroutineContext().ensureActive()
            mutableDownload.value = ApkDownloadState.Verified
            completed = true
        } catch (cancelled: CancellationException) {
            mutableDownload.value = ApkDownloadState.Cancelled
            throw cancelled
        } catch (rejected: ApkVerificationException) {
            mutableDownload.value = ApkDownloadState.VerificationFailed(rejected.reason)
        } catch (_: DownloadIntegrityException) {
            mutableDownload.value = ApkDownloadState.IntegrityFailure
        } catch (_: Exception) {
            mutableDownload.value = ApkDownloadState.Failed
        } finally {
            if (!completed) {
                verifiedApk = null
                stagedFile = null
                try { downloader.clear() } catch (_: Exception) { /* Retry before next download. */ }
            }
            gate.unlock()
        }
    }

    fun setAutomatic(enabled: Boolean) {
        scope.launch {
            try {
                store.setAutomatic(enabled)
                mutableState.update { it.copy(notice = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(notice = UpdateNotice.STORAGE_UNAVAILABLE) }
            }
        }
    }

    fun checkAutomatically() { scope.launch { check(manual = false) } }
    fun checkManually() { scope.launch { check(manual = true) } }

    private suspend fun check(manual: Boolean) {
        if (!gate.tryLock()) return
        try {
            if (installInProgress(mutableDownload.value)) return
            // Preserve a ready APK through activity recreation; manual checks may replace it.
            if (!manual && mutableDownload.value == ApkDownloadState.Verified) return
            // Cleanup leftovers from a previous process even when automatic checks are disabled.
            try { initializeStaging() } catch (_: Exception) { /* No download until cleanup succeeds. */ }
            val admission = store.claim(System.currentTimeMillis(), manual)
            if (admission != CheckAdmission.ALLOWED) {
                if (manual) mutableState.update { it.copy(notice = when (admission) {
                    CheckAdmission.TOO_SOON -> UpdateNotice.TOO_SOON
                    CheckAdmission.STORAGE_UNAVAILABLE -> UpdateNotice.STORAGE_UNAVAILABLE
                    else -> null
                }) }
                return
            }
            mutableInstallNotice.value = null
            verifiedApk = null
            stagedFile = null
            mutableDownload.value = ApkDownloadState.Idle
            try { downloader.clear() } catch (_: Exception) { stagingInitialized = false }
            mutableState.value = UpdateCheckState(checking = true)
            val installed = PackageInfoCompat.getLongVersionCode(
                app.packageManager.getPackageInfo(app.packageName, 0)
            )
            mutableState.value = UpdateCheckState(result = client.check(installed))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.value = UpdateCheckState(notice = UpdateNotice.STORAGE_UNAVAILABLE)
        } finally {
            mutableState.update { it.copy(checking = false) }
            gate.unlock()
        }
    }
}
