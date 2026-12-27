package com.lenshub.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.lenshub.domain.repository.ApkInstaller
import com.lenshub.platform.AndroidApkInstaller
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class InstallResultReceiver : BroadcastReceiver() {

    @Inject
    lateinit var apkInstaller: ApkInstaller

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AndroidApkInstaller.ACTION_INSTALL_RESULT) return
        val appId = intent.getStringExtra(AndroidApkInstaller.EXTRA_APP_ID) ?: return
        val appName = intent.getStringExtra(AndroidApkInstaller.EXTRA_APP_NAME) ?: appId
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                        .onFailure {
                            apkInstaller.reportExternalResult(appId, false, "Could not launch system installer prompt.")
                        }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                apkInstaller.reportExternalResult(appId, true, "$appName installed successfully.")
            }
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                apkInstaller.reportExternalResult(
                    appId,
                    false,
                    "Signature conflict with installed $appName. Back up data first before reinstalling."
                )
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                apkInstaller.reportExternalResult(appId, false, "Install cancelled.")
            }
            else -> {
                apkInstaller.reportExternalResult(
                    appId,
                    false,
                    message ?: "Install failed (status $status)."
                )
            }
        }
    }
}
