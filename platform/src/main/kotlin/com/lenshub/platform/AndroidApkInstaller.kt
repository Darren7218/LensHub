package com.lenshub.platform

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.lenshub.domain.model.InstallProgressState
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.repository.ApkInstaller
import com.lenshub.domain.repository.PackageInspector
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidApkInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val packageInspector: PackageInspector
) : ApkInstaller {

    private val _installState = MutableStateFlow<InstallProgressState>(InstallProgressState.Idle)
    override val installState: StateFlow<InstallProgressState> = _installState.asStateFlow()

    override fun canRequestPackageInstalls(): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    override fun resetState() {
        _installState.value = InstallProgressState.Idle
    }

    override suspend fun installVerifiedApk(
        app: LensAppDescriptor,
        apkFile: File,
        assetName: String,
        ignoreSignatureMismatch: Boolean
    ) {
        if (!canRequestPackageInstalls()) {
            _installState.value = InstallProgressState.Failed(
                app.id,
                "Grant 'Install unknown apps' permission to DarrenHub first."
            )
            return
        }

        _installState.value = InstallProgressState.Verifying(app.id)

        val archiveInfo = withContext(Dispatchers.IO) { packageInspector.inspectApkArchive(apkFile) }
        if (archiveInfo == null) {
            _installState.value = InstallProgressState.Failed(
                app.id,
                "Downloaded file is not a valid Android APK."
            )
            return
        }
        if (app.candidatePackageNames.isNotEmpty() && !app.matchesPackage(archiveInfo.packageName)) {
            _installState.value = InstallProgressState.Failed(
                app.id,
                "Package mismatch: expected ${app.candidatePackageNames.joinToString(" or ")}, got ${archiveInfo.packageName}."
            )
            return
        }

        val installed = packageInspector.inspectInstalled(app)
        if (!ignoreSignatureMismatch) {
            val expectedSig = app.pinnedCertSha256.ifBlank { if (installed.isInstalled) installed.signingCertSha256.orEmpty() else "" }
            val archSig = archiveInfo.signingCertSha256.orEmpty()
            if (expectedSig.isNotBlank() && archSig.isNotBlank() && !expectedSig.equals(archSig, ignoreCase = true)) {
                _installState.value = InstallProgressState.SignatureMismatch(
                    appId = app.id,
                    assetName = assetName,
                    installedSha256 = expectedSig,
                    archiveSha256 = archSig
                )
                return
            }
        }

        _installState.value = InstallProgressState.Installing(app.id, assetName)

        val commitResult = withContext(Dispatchers.IO) {
            runCatching {
                val installer = context.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(archiveInfo.packageName)
                    setSize(apkFile.length())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    }
                }
                val sessionId = installer.createSession(params)
                try {
                    installer.openSession(sessionId).use { session ->
                        session.openWrite(assetName, 0, apkFile.length()).use { out ->
                            FileInputStream(apkFile).use { input ->
                                input.copyTo(out)
                            }
                            session.fsync(out)
                        }
                        val callbackIntent = Intent(ACTION_INSTALL_RESULT).apply {
                            setPackage(context.packageName)
                            putExtra(EXTRA_APP_ID, app.id)
                            putExtra(EXTRA_APP_NAME, app.displayName)
                        }
                        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                        val pendingIntent = PendingIntent.getBroadcast(
                            context,
                            sessionId,
                            callbackIntent,
                            flags
                        )
                        session.commit(pendingIntent.intentSender)
                    }
                } catch (e: Exception) {
                    runCatching { installer.abandonSession(sessionId) }
                    throw e
                }
            }
        }

        commitResult.exceptionOrNull()?.let { err ->
            _installState.value = InstallProgressState.Failed(
                app.id,
                err.message ?: "Failed to start PackageInstaller session."
            )
        }
    }

    override fun reportExternalResult(appId: String, success: Boolean, message: String) {
        _installState.value = if (success) {
            InstallProgressState.Succeeded(appId, message)
        } else {
            InstallProgressState.Failed(appId, message)
        }
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "com.lenshub.app.action.INSTALL_RESULT"
        const val EXTRA_APP_ID = "extra_app_id"
        const val EXTRA_APP_NAME = "extra_app_name"
    }
}
