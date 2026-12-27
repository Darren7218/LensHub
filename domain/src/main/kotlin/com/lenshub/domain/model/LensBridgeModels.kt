package com.lenshub.domain.model

import kotlinx.serialization.Serializable

/**
 * Shared constants for the zero-dependency `lens-bridge-v1` / `v2` IPC protocol.
 * Every receiver/sender is gated by the signature-level permission [PERMISSION].
 */
object LensBridgeProtocol {
    const val PROTOCOL_VERSION = 3
    const val PERMISSION = "com.lenshub.permission.BRIDGE"
    const val HUB_PACKAGE = "com.lenshub.app"

    const val ACTION_EXPORT_BACKUP = "com.lenshub.action.EXPORT_BACKUP"
    const val ACTION_BACKUP_RESULT = "com.lenshub.action.BACKUP_RESULT"
    const val ACTION_RESTORE_BACKUP = "com.lenshub.action.RESTORE_BACKUP"
    const val ACTION_RESTORE_RESULT = "com.lenshub.action.RESTORE_RESULT"
    const val ACTION_IMPORT_EXPENSE = "com.lenshub.action.IMPORT_EXPENSE"
    const val ACTION_REQUEST_SUMMARY = "com.lenshub.action.REQUEST_SUMMARY"
    const val ACTION_PUBLISH_SUMMARY = "com.lenshub.action.PUBLISH_SUMMARY"
    const val ACTION_PUBLISH_ALERT = "com.lenshub.action.PUBLISH_ALERT"
    const val ACTION_SYNC_ALERTS = "com.lenshub.action.SYNC_ALERTS"

    const val EXTRA_REQUEST_ID = "extra_request_id"
    const val EXTRA_APP_ID = "extra_app_id"
    const val EXTRA_TARGET_URI = "extra_target_uri"
    const val EXTRA_REPLY_PACKAGE = "extra_reply_package"
    const val EXTRA_SUCCESS = "extra_success"
    const val EXTRA_MESSAGE = "extra_message"
    const val EXTRA_BYTES = "extra_bytes"
    const val EXTRA_PAYLOAD_JSON = "extra_payload_json"
    const val EXTRA_SUMMARY_JSON = "extra_summary_json"
    const val EXTRA_ALERT_JSON = "extra_alert_json"
    const val EXTRA_ALERTS_JSON = "extra_alerts_json"
}

@Serializable
data class SuiteSummary(
    val appId: String,
    val headline: String,
    val metric: String = "",
    val detail: String = "",
    val updatedAtMs: Long = 0L
)

@Serializable
enum class AlertSeverity {
    INFO,
    WARNING,
    URGENT
}

@Serializable
data class SuiteAlert(
    val id: String,
    val appId: String,
    val category: String,
    val title: String,
    val detail: String = "",
    val dueAtEpochMs: Long,
    val severity: AlertSeverity = AlertSeverity.INFO,
    val dismissed: Boolean = false
)

@Serializable
data class AuditEvent(
    val id: String,
    val timestampMs: Long,
    val category: String,
    val appId: String = "",
    val action: String,
    val detail: String = "",
    val success: Boolean = true
)

enum class SuiteBackupStepStatus {
    TRIGGERED,
    SUCCEEDED,
    FAILED
}

data class SuiteBackupProgress(
    val appId: String,
    val displayName: String,
    val status: SuiteBackupStepStatus,
    val message: String,
    val bytesWritten: Long = 0L
)

enum class SigningHealthStatus {
    MATCHES_HUB,
    MISMATCH,
    NOT_INSTALLED,
    UNKNOWN
}

data class AppSigningAudit(
    val appId: String,
    val displayName: String,
    val packageName: String,
    val status: SigningHealthStatus,
    val installedSha256: String?
)

data class VaultStorageBucket(
    val key: String,
    val label: String,
    val bytes: Long,
    val fileCount: Int,
    val accentHex: Long
)

data class LanSyncState(
    val running: Boolean = false,
    val hostIp: String = "",
    val port: Int = 0,
    val pin: String = "",
    val token: String = "",
    val certFingerprintSha256: String = "",
    val useTls: Boolean = true,
    val lastActivityMs: Long = 0L,
    val statusMessage: String = "Stopped"
) {
    val baseUrl: String
        get() = if (running && hostIp.isNotBlank() && port > 0) {
            "${if (useTls) "https" else "http"}://$hostIp:$port"
        } else {
            ""
        }
}

data class BackupExportAck(
    val requestId: String,
    val appId: String,
    val success: Boolean,
    val bytesWritten: Long,
    val message: String,
    val isAnomalous: Boolean = false
)

enum class UpdateQueueStatus {
    DOWNLOADING,
    READY,
    INSTALLING,
    SUCCEEDED,
    FAILED,
    SKIPPED,
    CERT_BLOCKED
}

data class UpdateQueueItem(
    val appId: String,
    val displayName: String,
    val assetName: String,
    val apkPath: String = "",
    val sha256: String = "",
    val versionLabel: String = "",
    val position: Int = 0,
    val status: UpdateQueueStatus = UpdateQueueStatus.DOWNLOADING,
    val errorMessage: String = ""
)

enum class WidgetThemePreset(val label: String) {
    SYSTEM("System Adaptive"),
    OLIVE_LIGHT("Olive Light"),
    SLATE_DARK("Slate Dark"),
    GLASS("Translucent Glass")
}

data class WidgetConfig(
    val appWidgetId: Int,
    val slot1AppId: String = "moneylens",
    val slot2AppId: String = "carlens",
    val slot3AppId: String = "careerlens",
    val slot4AppId: String = "batterylens",
    val themePreset: WidgetThemePreset = WidgetThemePreset.SYSTEM,
    val hideSensitive: Boolean? = null
)

enum class ShizukuAvailability {
    NOT_INSTALLED,
    NOT_RUNNING,
    PERMISSION_REQUIRED,
    READY
}

data class HealthDeduction(
    val title: String,
    val detail: String,
    val pointsLost: Int,
    val targetTab: String
)

data class SuiteHealthScore(
    val score: Int,
    val backupScore: Int,
    val updateScore: Int,
    val signingScore: Int,
    val integrityScore: Int,
    val deductions: List<HealthDeduction>
)

data class WatchInstallProgress(
    val active: Boolean = false,
    val stage: String = "",
    val bytesSent: Long = 0L,
    val totalBytes: Long = 0L,
    val installedVersion: String? = null,
    val error: String? = null
)

@Serializable
data class MoneyLensExpenseTransactionPayload(
    val category: String,
    val title: String,
    val amount: Double,
    val currency: String,
    val notes: String,
    val timestamp: String
)

@Serializable
data class MoneyLensExpenseExportPayload(
    val version: Int = 1,
    val source: String = "LensHub",
    val exportedAt: String,
    val transactions: List<MoneyLensExpenseTransactionPayload>
)
