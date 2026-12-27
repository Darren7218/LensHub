package com.lenshub.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lenshub.domain.logic.RetentionPolicy
import com.lenshub.domain.model.AlertSeverity
import com.lenshub.domain.model.BackupExportAck
import com.lenshub.domain.model.LensBridgeProtocol
import com.lenshub.domain.model.SuiteAlert
import com.lenshub.domain.model.SuiteSummary
import com.lenshub.domain.repository.AuditLogRepository
import com.lenshub.domain.repository.BackupExportTracker
import com.lenshub.domain.repository.BackupVaultRepository
import com.lenshub.domain.repository.SuiteAlertRepository
import com.lenshub.domain.repository.SuiteBridgeRepository
import com.lenshub.domain.repository.WidgetRefresher
import com.lenshub.platform.NotificationHelper
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

/**
 * Receives signature-protected `lens-bridge-v1`/`v2`/`v3` responses from participating *Lens apps:
 * - `PUBLISH_SUMMARY`: stores lightweight non-sensitive status pulse in Room
 * - `PUBLISH_ALERT`: upserts a single alert for the 30-day timeline
 * - `SYNC_ALERTS`: atomically replaces synced alerts for `appId` (clears paid bills/used vouchers!)
 * - `BACKUP_RESULT`: checks >40% anomaly guard, notifies [BackupExportTracker], re-scans vault & refreshes widgets
 * - `RESTORE_RESULT`: ticks the matching Restore Checklist step completed automatically
 */
@AndroidEntryPoint
class LensBridgeReceiver : BroadcastReceiver() {

    @Inject lateinit var suiteBridgeRepository: SuiteBridgeRepository
    @Inject lateinit var suiteAlertRepository: SuiteAlertRepository
    @Inject lateinit var auditLogRepository: AuditLogRepository
    @Inject lateinit var backupVaultRepository: BackupVaultRepository
    @Inject lateinit var backupExportTracker: BackupExportTracker
    @Inject lateinit var widgetRefresher: WidgetRefresher

    private val json = Json { ignoreUnknownKeys = true }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val appId = intent.getStringExtra(LensBridgeProtocol.EXTRA_APP_ID)?.trim().orEmpty()
        if (appId.isEmpty()) return
        val appContext = context.applicationContext

        when (action) {
            LensBridgeProtocol.ACTION_PUBLISH_SUMMARY -> {
                val raw = intent.getStringExtra(LensBridgeProtocol.EXTRA_SUMMARY_JSON) ?: return
                val parsed = runCatching { json.decodeFromString<SuiteSummary>(raw) }.getOrNull() ?: return
                val pendingResult = goAsync()
                sharedScope.launch {
                    try {
                        suiteBridgeRepository.saveSummary(
                            parsed.copy(
                                appId = appId,
                                updatedAtMs = parsed.updatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                            )
                        )
                        widgetRefresher.refreshAllNow()
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            LensBridgeProtocol.ACTION_PUBLISH_ALERT -> {
                val raw = intent.getStringExtra(LensBridgeProtocol.EXTRA_ALERT_JSON) ?: return
                val parsed = runCatching { json.decodeFromString<SuiteAlert>(raw) }.getOrNull() ?: return
                val pendingResult = goAsync()
                sharedScope.launch {
                    try {
                        suiteAlertRepository.upsertAlert(parsed.copy(appId = appId))
                        widgetRefresher.refreshAllNow()
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            LensBridgeProtocol.ACTION_SYNC_ALERTS -> {
                val raw = intent.getStringExtra(LensBridgeProtocol.EXTRA_ALERTS_JSON) ?: return
                val parsed = runCatching { json.decodeFromString<List<SuiteAlert>>(raw) }.getOrNull() ?: return
                val pendingResult = goAsync()
                sharedScope.launch {
                    try {
                        suiteAlertRepository.syncAlertsForApp(appId, parsed)
                        suiteAlertRepository.pruneExpired()
                        widgetRefresher.refreshAllNow()
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            LensBridgeProtocol.ACTION_RESTORE_RESULT -> {
                val success = intent.getBooleanExtra(LensBridgeProtocol.EXTRA_SUCCESS, false)
                val message = intent.getStringExtra(LensBridgeProtocol.EXTRA_MESSAGE)
                    ?: if (success) "Restore completed." else "Restore failed."
                val pendingResult = goAsync()
                sharedScope.launch {
                    try {
                        backupVaultRepository.markRestoreCompletedForApp(appId, success)
                        auditLogRepository.record("restore", appId, if (success) "Guided restore completed" else "Restore failed", message, success)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            LensBridgeProtocol.ACTION_BACKUP_RESULT -> {
                val requestId = intent.getStringExtra(LensBridgeProtocol.EXTRA_REQUEST_ID).orEmpty()
                val success = intent.getBooleanExtra(LensBridgeProtocol.EXTRA_SUCCESS, false)
                val message = intent.getStringExtra(LensBridgeProtocol.EXTRA_MESSAGE)
                    ?: if (success) "Backup saved to LensVault." else "Backup failed."
                val bytesWritten = intent.getLongExtra(LensBridgeProtocol.EXTRA_BYTES, 0L)
                suiteBridgeRepository.recordBackupResult(appId, success, message, bytesWritten)

                val pendingResult = goAsync()
                sharedScope.launch {
                    var isAnomalous = false
                    try {
                        if (success) {
                            val previous = backupVaultRepository.observeArtifacts().first()
                                .filter { it.appId == appId }
                                .maxByOrNull { it.lastModifiedMs }
                            if (previous != null && bytesWritten > 0L) {
                                val anomaly = RetentionPolicy.checkSizeAnomaly(appId, previous.sizeBytes, bytesWritten)
                                if (anomaly.isAnomalous) {
                                    isAnomalous = true
                                    auditLogRepository.record("security", appId, "Backup size anomaly", anomaly.message, success = false)
                                    NotificationHelper.postNotification(
                                        appContext,
                                        NotificationHelper.CHANNEL_BACKUPS,
                                        4190 + (appId.hashCode() and 0xFF),
                                        "Backup size drop: $appId",
                                        anomaly.message
                                    )
                                    suiteAlertRepository.upsertAlert(
                                        SuiteAlert(
                                            id = "anomaly_$appId",
                                            appId = appId,
                                            category = "backup_anomaly",
                                            title = "$appId backup shrank ${anomaly.shrinkPercent}%",
                                            detail = "Check app data before pruning older snapshots",
                                            dueAtEpochMs = System.currentTimeMillis(),
                                            severity = AlertSeverity.WARNING
                                        )
                                    )
                                }
                            }
                            backupVaultRepository.scanVault()
                            widgetRefresher.refreshAllNow()
                        }
                        auditLogRepository.record("backup", appId, if (success) "Exported backup" else "Backup failed", message, success)
                    } finally {
                        if (requestId.isNotBlank()) {
                            backupExportTracker.complete(
                                BackupExportAck(
                                    requestId = requestId,
                                    appId = appId,
                                    success = success,
                                    bytesWritten = bytesWritten,
                                    message = message,
                                    isAnomalous = isAnomalous
                                )
                            )
                        }
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    private companion object {
        val sharedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
