package com.lenshub.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "app_overrides")
data class AppOverrideEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val packageName: String,
    val platform: String,
    val githubOwner: String,
    val githubRepo: String,
    val backupFormat: String,
    val accentHex: Long,
    val subtitle: String,
    val supportsExpenseExport: Boolean,
    val supportsExpenseImport: Boolean,
    val isBuiltIn: Boolean,
    val enabled: Boolean,
    val channel: String = "STABLE",
    val assetFilterRegex: String = "",
    val category: String = "CUSTOM",
    val altPackageNamesCsv: String = "",
    val localApkHint: String = "",
    val sourceType: String = "GITHUB_RELEASE",
    val sourceHost: String = "gitlab.com",
    val fallbackGithubRepo: String = "",
    val pinnedCertSha256: String = "",
    val isFavorite: Boolean = false,
    val archiveBeforeUpdate: Boolean = false,
    val lastPushedVersion: String = "",
    val lastPushedAtMs: Long = 0L
)

@Entity(tableName = "cached_releases")
data class CachedReleaseEntity(
    @PrimaryKey val appId: String,
    val payloadJson: String,
    val fetchedAtMs: Long,
    val etag: String = "",
    val historyJson: String = "[]"
)

@Entity(tableName = "vault_artifacts")
data class VaultArtifactEntity(
    @PrimaryKey val id: String,
    val appId: String?,
    val format: String,
    val fileName: String,
    val documentUri: String,
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String,
    val isEncrypted: Boolean,
    val validationStatus: String,
    val summary: String,
    val schemaVersion: String?
)

@Entity(tableName = "restore_steps")
data class RestoreStepEntity(
    @PrimaryKey val id: String,
    val bundleCreatedAtMs: Long,
    val appId: String,
    val displayName: String,
    val packageName: String,
    val extractedFileName: String,
    val extractedUri: String,
    val summary: String,
    val completed: Boolean
)

@Entity(
    tableName = "bridged_expenses",
    indices = [Index(value = ["dedupHash"], unique = true)]
)
data class BridgedExpenseEntity(
    @PrimaryKey val id: String,
    val dedupHash: String,
    val sourceApp: String,
    val category: String,
    val title: String,
    val amountMinorUnits: Long,
    val currency: String,
    val notes: String,
    val timestampIso: String,
    val importedAtMs: Long,
    val status: String,
    val sentAtMs: Long?
)

@Entity(tableName = "suite_summaries")
data class SuiteSummaryEntity(
    @PrimaryKey val appId: String,
    val headline: String,
    val metric: String,
    val detail: String,
    val updatedAtMs: Long
)

@Entity(tableName = "suite_alerts")
data class SuiteAlertEntity(
    @PrimaryKey val id: String,
    val appId: String,
    val category: String,
    val title: String,
    val detail: String,
    val dueAtEpochMs: Long,
    val severity: String,
    val dismissed: Boolean
)

@Entity(tableName = "audit_events")
data class AuditEventEntity(
    @PrimaryKey val id: String,
    val timestampMs: Long,
    val category: String,
    val appId: String,
    val action: String,
    val detail: String,
    val success: Boolean
)

@Entity(tableName = "widget_configs")
data class WidgetConfigEntity(
    @PrimaryKey val appWidgetId: Int,
    val slot1AppId: String,
    val slot2AppId: String,
    val slot3AppId: String,
    val slot4AppId: String,
    val themePreset: String,
    val hideSensitive: Boolean?
)

@Entity(tableName = "update_queue")
data class UpdateQueueEntity(
    @PrimaryKey val appId: String,
    val displayName: String,
    val assetName: String,
    val apkPath: String,
    val sha256: String,
    val versionLabel: String,
    val position: Int,
    val status: String,
    val errorMessage: String
)

@Entity(tableName = "saved_drivers")
data class SavedDriverEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val tagName: String,
    val fileName: String,
    val sha256: String,
    val savedUri: String,
    val sizeBytes: Long,
    val savedAtMs: Long
)

@Entity(tableName = "download_jobs")
data class DownloadJobEntity(
    @PrimaryKey val id: String,
    val appId: String,
    val fileName: String,
    val url: String,
    val bytesRead: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val status: String,
    val errorMessage: String,
    val updatedAtMs: Long
)
