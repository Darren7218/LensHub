package com.lenshub.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lenshub.domain.logic.VersionComparator
import com.lenshub.domain.model.LensBridgeProtocol
import com.lenshub.domain.repository.AppRegistryRepository
import com.lenshub.domain.repository.AuditLogRepository
import com.lenshub.domain.repository.BackupExportTracker
import com.lenshub.domain.repository.BackupVaultRepository
import com.lenshub.domain.repository.LensBridgeDispatcher
import com.lenshub.domain.repository.PackageInspector
import com.lenshub.domain.repository.ReleaseRepository
import com.lenshub.domain.repository.SettingsRepository
import com.lenshub.domain.repository.SuiteAlertRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

object NotificationHelper {
    const val CHANNEL_UPDATES = "lenshub_updates"
    const val CHANNEL_BACKUPS = "lenshub_backups"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val updates = NotificationChannel(
            CHANNEL_UPDATES,
            "Suite Updates",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifications when newer *Lens GitHub Releases are available"
        }
        val backups = NotificationChannel(
            CHANNEL_BACKUPS,
            "Backup Reminders",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Gentle reminders when an app's backup in LensVault is stale"
        }
        nm.createNotificationChannel(updates)
        nm.createNotificationChannel(backups)
    }

    fun postNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ensureChannels(context)
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP }
        val pending = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                notificationId,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}

@HiltWorker
class UpdateCheckWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val appRegistry: AppRegistryRepository,
    private val releaseRepository: ReleaseRepository,
    private val settingsRepository: SettingsRepository,
    private val packageInspector: PackageInspector
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = settingsRepository.currentSettings()
        if (settings.offlineOnlyMode) return Result.success()

        val apps = appRegistry.getApps().filter { it.enabled && it.hasGitHubRepo }
        val refresh = releaseRepository.refreshAll(apps)
        if (refresh.isFailure) return Result.retry()

        val releases = releaseRepository.observeReleases().first()
        val updatableNames = apps.mapNotNull { app ->
            val installed = packageInspector.inspectInstalled(app)
            val remote = releases[app.id] ?: return@mapNotNull null
            if (installed.isInstalled && VersionComparator.isNewer(remote.tagName, installed.versionName)) {
                "${app.displayName} ${remote.tagName}"
            } else {
                null
            }
        }
        if (updatableNames.isNotEmpty()) {
            NotificationHelper.postNotification(
                context = applicationContext,
                channelId = NotificationHelper.CHANNEL_UPDATES,
                notificationId = 4101,
                title = "${updatableNames.size} *Lens update${if (updatableNames.size == 1) "" else "s"} available",
                body = updatableNames.joinToString(" · ")
            )
        }
        return Result.success()
    }
}

@HiltWorker
class BackupFreshnessWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val appRegistry: AppRegistryRepository,
    private val vaultRepository: BackupVaultRepository,
    private val settingsRepository: SettingsRepository,
    private val packageInspector: PackageInspector
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = settingsRepository.currentSettings()
        if (settings.vaultTreeUri.isNullOrBlank()) return Result.success()

        val artifacts = vaultRepository.scanVault().getOrElse { return Result.success() }
        val now = System.currentTimeMillis()
        val thresholdMs = settings.staleBackupDays * 86_400_000L

        val staleApps = appRegistry.getApps()
            .filter { it.enabled && it.hasBackupSupport && packageInspector.inspectInstalled(it).isInstalled }
            .filter { app ->
                val latest = artifacts
                    .filter { it.appId == app.id }
                    .maxByOrNull { it.lastModifiedMs }
                latest == null || (now - latest.lastModifiedMs) > thresholdMs
            }
            .map { it.displayName }

        if (staleApps.isNotEmpty()) {
            NotificationHelper.postNotification(
                context = applicationContext,
                channelId = NotificationHelper.CHANNEL_BACKUPS,
                notificationId = 4102,
                title = "Backups overdue (${settings.staleBackupDays}+ days)",
                body = "Export fresh backups to LensVault for: ${staleApps.joinToString(", ")}"
            )
        }
        return Result.success()
    }
}

object LensHubWorkScheduler {
    private const val WORK_UPDATE_CHECK = "lenshub_periodic_update_check"
    private const val WORK_BACKUP_FRESHNESS = "lenshub_periodic_backup_freshness"
    private const val WORK_SUITE_AUTO_BACKUP = "lenshub_periodic_suite_auto_backup"
    private const val WORK_VAULT_INTEGRITY = "lenshub_periodic_vault_integrity"

    fun scheduleUpdateCheck(context: Context, intervalHours: Int) {
        val wm = WorkManager.getInstance(context)
        if (intervalHours <= 0) {
            wm.cancelUniqueWork(WORK_UPDATE_CHECK)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<UpdateCheckWorker>(
            intervalHours.toLong().coerceAtLeast(1L),
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_UPDATE_CHECK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun scheduleBackupFreshnessCheck(context: Context) {
        val wm = WorkManager.getInstance(context)
        val req = PeriodicWorkRequestBuilder<BackupFreshnessWorker>(1, TimeUnit.DAYS).build()
        wm.enqueueUniquePeriodicWork(WORK_BACKUP_FRESHNESS, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun scheduleSuiteAutoBackup(context: Context, enabled: Boolean, intervalDays: Int) {
        val wm = WorkManager.getInstance(context)
        if (!enabled) {
            wm.cancelUniqueWork(WORK_SUITE_AUTO_BACKUP)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiresCharging(true)
            .setRequiresBatteryNotLow(true)
            .build()
        val req = PeriodicWorkRequestBuilder<SuiteAutoBackupWorker>(
            intervalDays.toLong().coerceAtLeast(1L),
            TimeUnit.DAYS
        )
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_SUITE_AUTO_BACKUP, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun scheduleVaultIntegrityCheck(context: Context) {
        val wm = WorkManager.getInstance(context)
        val constraints = Constraints.Builder()
            .setRequiresCharging(true)
            .setRequiresBatteryNotLow(true)
            .build()
        val req = PeriodicWorkRequestBuilder<VaultIntegrityWorker>(7, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_VAULT_INTEGRITY, ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

@HiltWorker
class SuiteAutoBackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val appRegistry: AppRegistryRepository,
    private val vaultRepository: BackupVaultRepository,
    private val settingsRepository: SettingsRepository,
    private val packageInspector: PackageInspector,
    private val bridgeDispatcher: LensBridgeDispatcher,
    private val exportTracker: BackupExportTracker,
    private val alertRepository: SuiteAlertRepository,
    private val auditLogRepository: AuditLogRepository
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = settingsRepository.currentSettings()
        if (!settings.autoBackupEnabled || settings.vaultTreeUri.isNullOrBlank()) {
            return Result.success()
        }
        alertRepository.pruneExpired()

        val apps = appRegistry.getApps().filter {
            if (!it.enabled || !it.hasBackupSupport) return@filter false
            val installed = packageInspector.inspectInstalled(it)
            installed.isInstalled &&
                bridgeDispatcher.isBridgeCapable(installed.packageName, LensBridgeProtocol.ACTION_EXPORT_BACKUP)
        }
        if (apps.isEmpty()) return Result.success()

        var succeeded = 0
        var timedOut = 0
        var failed = 0
        val holdPruningAppIds = mutableSetOf<String>()

        for (app in apps) {
            val uri = vaultRepository.createBackupTargetUri(app).getOrNull() ?: run {
                holdPruningAppIds.add(app.id)
                failed++
                continue
            }
            val reqId = "auto_${app.id}_${System.currentTimeMillis()}"
            exportTracker.register(reqId, app.id)
            if (!bridgeDispatcher.triggerBackupExport(app, uri, reqId)) {
                exportTracker.cancel(reqId)
                holdPruningAppIds.add(app.id)
                failed++
                continue
            }
            val ack = exportTracker.awaitResult(reqId, timeoutMs = 45_000L)
            when {
                ack == null -> {
                    timedOut++
                    holdPruningAppIds.add(app.id)
                    auditLogRepository.record("auto_backup", app.id, "Export timed out (45s)", "Skipped pruning for safety", success = false)
                }
                !ack.success -> {
                    failed++
                    holdPruningAppIds.add(app.id)
                    auditLogRepository.record("auto_backup", app.id, "Export failed", ack.message, success = false)
                }
                ack.isAnomalous -> {
                    succeeded++
                    holdPruningAppIds.add(app.id)
                    auditLogRepository.record("security", app.id, "Pruning held (size anomaly)", ack.message, success = false)
                }
                else -> succeeded++
            }
        }

        if (succeeded > 0) {
            vaultRepository.scanVault()
        }
        val pruned = vaultRepository.pruneOldBackups(
            keepPerApp = settings.autoBackupRetentionCount,
            excludeAppIds = holdPruningAppIds
        ).getOrDefault(0)

        var bundleNote = ""
        if (succeeded > 0 && settings.autoPackAutoBundle) {
            val versions = apps.associate { it.id to packageInspector.inspectInstalled(it).versionName }
            val res = vaultRepository.createAutoMigrationBundle(versions)
            bundleNote = if (res.isSuccess) " · auto-bundle saved" else " · auto-bundle failed"
        }
        val summary = buildString {
            append("$succeeded OK")
            if (failed > 0) append(", $failed failed")
            if (timedOut > 0) append(", $timedOut timed out")
            if (pruned > 0) append(", pruned $pruned")
            if (holdPruningAppIds.isNotEmpty()) append(" (held pruning: ${holdPruningAppIds.joinToString()})")
            append(bundleNote)
        }
        auditLogRepository.record("auto_backup", action = "Scheduled backup ran", detail = summary, success = failed == 0 && timedOut == 0)
        NotificationHelper.postNotification(
            context = applicationContext,
            channelId = NotificationHelper.CHANNEL_BACKUPS,
            notificationId = 4103,
            title = "Suite auto-backup complete",
            body = summary
        )
        return Result.success()
    }
}

@HiltWorker
class VaultIntegrityWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val vaultRepository: BackupVaultRepository,
    private val settingsRepository: SettingsRepository,
    private val auditLogRepository: AuditLogRepository
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = settingsRepository.currentSettings()
        if (settings.vaultTreeUri.isNullOrBlank()) return Result.success()

        val res = vaultRepository.verifyLatestBundleIntegrity()
        val now = System.currentTimeMillis()
        res.onSuccess { msg ->
            settingsRepository.setIntegrityStatus(now, msg)
            auditLogRepository.record("integrity", action = "Weekly bit-rot drill passed", detail = msg, success = true)
        }.onFailure { err ->
            val msg = err.message ?: "Integrity verification failed"
            settingsRepository.setIntegrityStatus(now, msg)
            auditLogRepository.record("security", action = "Bit-rot drill alert", detail = msg, success = false)
            NotificationHelper.postNotification(
                context = applicationContext,
                channelId = NotificationHelper.CHANNEL_BACKUPS,
                notificationId = 4104,
                title = "Vault Integrity Alert",
                body = msg
            )
        }
        return Result.success()
    }
}
