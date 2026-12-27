package com.lenshub.platform

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.LensBridgeProtocol
import com.lenshub.domain.repository.LensBridgeDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dispatches signature-protected `lens-bridge-v1` IPC broadcasts to participating *Lens apps.
 * Only sends explicit broadcasts to resolved components so background delivery works on Android 8+.
 */
@Singleton
class AndroidLensBridgeDispatcher @Inject constructor(
    @ApplicationContext private val context: Context
) : LensBridgeDispatcher {

    override fun isBridgeCapable(packageName: String, action: String): Boolean {
        return resolveReceivers(packageName, action).isNotEmpty()
    }

    override fun requestSummaryPulse(app: LensAppDescriptor): Boolean {
        val receivers = app.candidatePackageNames
            .asSequence()
            .map { resolveReceivers(it, LensBridgeProtocol.ACTION_REQUEST_SUMMARY) }
            .firstOrNull { it.isNotEmpty() }
            ?: return false
        for (ri in receivers) {
            val intent = Intent(LensBridgeProtocol.ACTION_REQUEST_SUMMARY).apply {
                setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                putExtra(LensBridgeProtocol.EXTRA_APP_ID, app.id)
                putExtra(LensBridgeProtocol.EXTRA_REPLY_PACKAGE, context.packageName)
            }
            context.sendBroadcast(intent, LensBridgeProtocol.PERMISSION)
        }
        return true
    }

    override fun triggerBackupExport(
        app: LensAppDescriptor,
        targetUri: String,
        requestId: String
    ): Boolean {
        val receivers = app.candidatePackageNames
            .asSequence()
            .map { resolveReceivers(it, LensBridgeProtocol.ACTION_EXPORT_BACKUP) }
            .firstOrNull { it.isNotEmpty() }
            ?: return false
        val uri = Uri.parse(targetUri)
        val grantFlags = Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION
        val targetPkg = receivers.first().activityInfo.packageName
        runCatching { context.grantUriPermission(targetPkg, uri, grantFlags) }
        for (ri in receivers) {
            val intent = Intent(LensBridgeProtocol.ACTION_EXPORT_BACKUP).apply {
                setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                data = uri
                clipData = ClipData.newRawUri("backup", uri)
                addFlags(grantFlags)
                putExtra(LensBridgeProtocol.EXTRA_REQUEST_ID, requestId)
                putExtra(LensBridgeProtocol.EXTRA_APP_ID, app.id)
                putExtra(LensBridgeProtocol.EXTRA_TARGET_URI, uri)
                putExtra(LensBridgeProtocol.EXTRA_REPLY_PACKAGE, context.packageName)
            }
            context.sendBroadcast(intent, LensBridgeProtocol.PERMISSION)
        }
        return true
    }

    override fun sendStructuredExpense(targetPackage: String, exportJson: String): Boolean {
        val receivers = resolveReceivers(targetPackage, LensBridgeProtocol.ACTION_IMPORT_EXPENSE)
        if (receivers.isEmpty()) return false
        for (ri in receivers) {
            val intent = Intent(LensBridgeProtocol.ACTION_IMPORT_EXPENSE).apply {
                setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                putExtra(LensBridgeProtocol.EXTRA_PAYLOAD_JSON, exportJson)
                putExtra(LensBridgeProtocol.EXTRA_REPLY_PACKAGE, context.packageName)
            }
            context.sendBroadcast(intent, LensBridgeProtocol.PERMISSION)
        }
        return true
    }

    override fun launchGuidedRestore(app: LensAppDescriptor, backupUri: String): Boolean {
        val uri = Uri.parse(backupUri)
        val grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION

        for (pkg in app.candidatePackageNames) {
            val actIntent = Intent(LensBridgeProtocol.ACTION_RESTORE_BACKUP).apply {
                setPackage(pkg)
                setDataAndType(uri, "*/*")
                clipData = ClipData.newRawUri("restore", uri)
                addFlags(grantFlags or Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(LensBridgeProtocol.EXTRA_APP_ID, app.id)
                putExtra(LensBridgeProtocol.EXTRA_TARGET_URI, uri)
                putExtra(LensBridgeProtocol.EXTRA_REPLY_PACKAGE, context.packageName)
            }
            val actResolved = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.queryIntentActivities(actIntent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.queryIntentActivities(actIntent, 0)
                }
            }.getOrDefault(emptyList())
            if (actResolved.isNotEmpty()) {
                val ri = actResolved.first()
                runCatching { context.grantUriPermission(ri.activityInfo.packageName, uri, grantFlags) }
                actIntent.setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                return runCatching { context.startActivity(actIntent) }.isSuccess
            }
        }

        val receivers = app.candidatePackageNames
            .asSequence()
            .map { resolveReceivers(it, LensBridgeProtocol.ACTION_RESTORE_BACKUP) }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
        if (receivers.isNotEmpty()) {
            runCatching { context.grantUriPermission(receivers.first().activityInfo.packageName, uri, grantFlags) }
            for (ri in receivers) {
                val intent = Intent(LensBridgeProtocol.ACTION_RESTORE_BACKUP).apply {
                    setClassName(ri.activityInfo.packageName, ri.activityInfo.name)
                    data = uri
                    clipData = ClipData.newRawUri("restore", uri)
                    addFlags(grantFlags)
                    putExtra(LensBridgeProtocol.EXTRA_APP_ID, app.id)
                    putExtra(LensBridgeProtocol.EXTRA_TARGET_URI, uri)
                    putExtra(LensBridgeProtocol.EXTRA_REPLY_PACKAGE, context.packageName)
                }
                context.sendBroadcast(intent, LensBridgeProtocol.PERMISSION)
            }
            return true
        }
        val launch = app.candidatePackageNames
            .asSequence()
            .mapNotNull { context.packageManager.getLaunchIntentForPackage(it) }
            .firstOrNull() ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launch) }.isSuccess
    }

    private fun resolveReceivers(packageName: String, action: String) = runCatching {
        val query = Intent(action).setPackage(packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.queryBroadcastReceivers(
                query,
                PackageManager.ResolveInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.queryBroadcastReceivers(query, 0)
        }
    }.getOrDefault(emptyList())
}
