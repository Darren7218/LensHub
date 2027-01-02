package com.lenshub.domain.repository

import com.lenshub.domain.logic.BackupDiffReport
import com.lenshub.domain.model.ApkArchiveInfo
import com.lenshub.domain.model.AppSettings
import com.lenshub.domain.model.AuditEvent
import com.lenshub.domain.model.BackupArtifact
import com.lenshub.domain.model.BackupExportAck
import com.lenshub.domain.model.BridgedExpense
import com.lenshub.domain.model.CachedApkInfo
import com.lenshub.domain.model.DiscoveredGitHubApp
import com.lenshub.domain.model.DownloadJobState
import com.lenshub.domain.model.DriverReleaseItem
import com.lenshub.domain.model.DriverSourceDescriptor
import com.lenshub.domain.model.SavedDriverRecord
import com.lenshub.domain.model.ReleaseSourceType
import com.lenshub.domain.model.InstallProgressState
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.LanSyncState
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.LensBundleManifest
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseChannel
import com.lenshub.domain.model.ReleaseInfo
import com.lenshub.domain.model.RestoreStep
import com.lenshub.domain.model.ShizukuAvailability
import com.lenshub.domain.model.SuiteAlert
import com.lenshub.domain.model.SuiteBackupProgress
import com.lenshub.domain.model.SuiteSummary
import com.lenshub.domain.model.UpdateQueueItem
import com.lenshub.domain.model.VaultStorageBucket
import com.lenshub.domain.model.WatchInstallProgress
import com.lenshub.domain.model.WidgetConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

interface AppRegistryRepository {
    fun observeApps(): Flow<List<LensAppDescriptor>>
    suspend fun getApps(): List<LensAppDescriptor>
    suspend fun upsertCustomApp(app: LensAppDescriptor)
    suspend fun deleteCustomApp(appId: String)
    suspend fun updateAppRepo(appId: String, owner: String, repo: String)
    suspend fun updateAppChannelAndFilter(appId: String, channel: ReleaseChannel, assetFilterRegex: String)
    suspend fun updateAppSource(
        appId: String,
        displayName: String,
        sourceType: ReleaseSourceType,
        sourceHost: String,
        owner: String,
        repo: String,
        fallbackGithubRepo: String,
        assetFilterRegex: String
    )
    suspend fun setFavorite(appId: String, favorite: Boolean)
    suspend fun setPinnedCertSha256(appId: String, sha256: String)
    suspend fun setArchiveBeforeUpdate(appId: String, archive: Boolean)
    suspend fun recordWatchPush(appId: String, versionName: String, pushedAtMs: Long)
}

interface SavedDriverRepository {
    fun observeSavedDrivers(): Flow<List<SavedDriverRecord>>
    suspend fun recordSavedDriver(record: SavedDriverRecord)
    suspend fun deleteSavedDriver(id: String)
}

interface DriverSourceClient {
    suspend fun fetchLatestDrivers(sources: List<DriverSourceDescriptor>): Result<List<DriverReleaseItem>>
    suspend fun downloadDriverToUri(item: DriverReleaseItem, treeUri: String): Result<SavedDriverRecord>
}

interface DownloadStateRepository {
    fun observeJobs(): Flow<List<DownloadJobState>>
    suspend fun upsertJob(job: DownloadJobState)
    suspend fun deleteJob(id: String)
    fun pauseDownload(appId: String)
    fun cancelDownload(appId: String)
}

interface ReleaseRepository {
    fun observeReleases(): Flow<Map<String, ReleaseInfo>>
    suspend fun refreshAll(apps: List<LensAppDescriptor>): Result<Int>
    suspend fun refreshOne(app: LensAppDescriptor): Result<ReleaseInfo?>
    suspend fun fetchReleaseHistory(app: LensAppDescriptor, limit: Int = 5): Result<List<ReleaseInfo>>
    suspend fun downloadAsset(
        app: LensAppDescriptor,
        asset: ReleaseAsset,
        expectedSha256: String?,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Result<File>
    suspend fun listCachedApks(appId: String? = null): List<CachedApkInfo>
    suspend fun pruneApkCache(appId: String, keepCount: Int = 2)
    suspend fun deleteCachedApk(absolutePath: String): Boolean
    suspend fun clearAllApkCache(): Int
    suspend fun importLocalApk(appId: String, sourceFile: File, fileName: String): Result<File>
    suspend fun discoverGitHubApps(owner: String, existingApps: List<LensAppDescriptor>): Result<List<DiscoveredGitHubApp>>
}

interface BackupVaultRepository {
    fun observeArtifacts(): Flow<List<BackupArtifact>>
    fun observeRestoreSteps(): Flow<List<RestoreStep>>
    suspend fun scanVault(): Result<List<BackupArtifact>>
    suspend fun createMigrationBundle(
        destinationUri: String,
        password: CharArray,
        selectedArtifacts: List<BackupArtifact>,
        installedVersions: Map<String, String?>
    ): Result<LensBundleManifest>
    suspend fun openMigrationBundle(
        sourceUri: String,
        password: CharArray
    ): Result<Pair<LensBundleManifest, List<RestoreStep>>>
    suspend fun setRestoreStepCompleted(stepId: String, completed: Boolean)
    suspend fun clearRestoreChecklist()
    suspend fun stageWearApkToVault(file: File, appId: String): Result<String>
    suspend fun createBackupTargetUri(app: LensAppDescriptor): Result<String>
    suspend fun pruneOldBackups(keepPerApp: Int, excludeAppIds: Set<String> = emptySet()): Result<Int>
    suspend fun computeStorageBreakdown(): List<VaultStorageBucket>
    suspend fun createAutoMigrationBundle(installedVersions: Map<String, String?>): Result<LensBundleManifest>
    suspend fun getOrCreateAutoBundleRecoveryKey(): String
    suspend fun rotateAutoBundleRecoveryKey(customKey: String? = null): String
    suspend fun verifyLatestAutoBundle(): Result<LensBundleManifest>
    suspend fun verifyLatestBundleIntegrity(): Result<String>
    suspend fun compareBackups(newer: BackupArtifact, older: BackupArtifact): Result<BackupDiffReport>
    suspend fun mirrorLatestBundle(): Result<String>
    suspend fun findLatestLensBundle(): Pair<String, Long>?
    suspend fun markRestoreCompletedForApp(appId: String, success: Boolean)
}

interface BackupExportTracker {
    fun register(requestId: String, appId: String)
    fun complete(ack: BackupExportAck)
    suspend fun awaitResult(requestId: String, timeoutMs: Long = 45_000L): BackupExportAck?
    fun cancel(requestId: String)
}

interface SuiteAlertRepository {
    fun observeActiveAlerts(): Flow<List<SuiteAlert>>
    suspend fun upsertAlert(alert: SuiteAlert)
    suspend fun syncAlertsForApp(appId: String, incoming: List<SuiteAlert>)
    suspend fun pruneExpired(maxPastAgeMs: Long = 7L * 86_400_000L)
    suspend fun dismissAlert(id: String)
    suspend fun clearDismissed()
}

interface WidgetConfigRepository {
    fun observeAll(): Flow<List<WidgetConfig>>
    suspend fun get(appWidgetId: Int): WidgetConfig?
    suspend fun save(config: WidgetConfig)
    suspend fun delete(appWidgetId: Int)
}

interface UpdateQueueRepository {
    fun observeQueue(): Flow<List<UpdateQueueItem>>
    suspend fun getQueue(): List<UpdateQueueItem>
    suspend fun replaceQueue(items: List<UpdateQueueItem>)
    suspend fun updateItem(item: UpdateQueueItem)
    suspend fun clearQueue()
}

data class PackageSnapshot(
    val ownCertSha256: String? = null,
    val installedByAppId: Map<String, InstalledAppInfo> = emptyMap(),
    val bridgeReadyPackages: Set<String> = emptySet(),
    val refreshedAtMs: Long = 0L
)

interface PackageSnapshotProvider {
    val snapshot: StateFlow<PackageSnapshot>
    suspend fun refresh(apps: List<LensAppDescriptor>)
}

interface ShizukuInstaller {
    fun availability(): ShizukuAvailability
    fun requestPermission()
    suspend fun installApkSilently(apkFile: File): Result<String>
}

interface WatchAdbClient {
    val progress: StateFlow<WatchInstallProgress>
    suspend fun pushAndInstall(hostPort: String, apkFile: File, packageName: String): Result<String>
    suspend fun queryInstalledVersion(hostPort: String, packageName: String): Result<String?>
}

interface AuditLogRepository {
    fun observeRecent(limit: Int = 100): Flow<List<AuditEvent>>
    suspend fun record(category: String, appId: String = "", action: String, detail: String = "", success: Boolean = true)
    suspend fun clear()
    suspend fun exportJson(): String
}

interface LanSyncController {
    val state: StateFlow<LanSyncState>
    fun start(): Result<LanSyncState>
    fun stop()
}

interface SuiteBridgeRepository {
    fun observeSummaries(): Flow<Map<String, SuiteSummary>>
    fun observeBackupProgress(): StateFlow<Map<String, SuiteBackupProgress>>
    suspend fun saveSummary(summary: SuiteSummary)
    fun recordBackupTriggered(app: LensAppDescriptor)
    fun recordBackupResult(appId: String, success: Boolean, message: String, bytesWritten: Long)
    fun clearBackupProgress()
}

interface LensBridgeDispatcher {
    fun isBridgeCapable(packageName: String, action: String): Boolean
    fun requestSummaryPulse(app: LensAppDescriptor): Boolean
    fun triggerBackupExport(app: LensAppDescriptor, targetUri: String, requestId: String): Boolean
    fun sendStructuredExpense(targetPackage: String, exportJson: String): Boolean
    fun launchGuidedRestore(app: LensAppDescriptor, backupUri: String): Boolean
}

interface WidgetRefresher {
    fun refreshAll()
    suspend fun refreshAllNow()
}

interface ExpenseBridgeRepository {
    fun observeExpenses(): Flow<List<BridgedExpense>>
    suspend fun importRawPayload(raw: String): Result<ImportExpenseResult>
    suspend fun updateCategory(expenseId: String, category: String)
    suspend fun markSent(expenseIds: List<String>)
    suspend fun deleteExpense(expenseId: String)
    suspend fun clearSent()
    suspend fun exportCsv(expenses: List<BridgedExpense>, destinationUri: String): Result<Int>
}

data class ImportExpenseResult(
    val addedCount: Int,
    val duplicateCount: Int
)

interface SettingsRepository {
    fun observeSettings(): Flow<AppSettings>
    suspend fun currentSettings(): AppSettings
    suspend fun setVaultTree(uri: String?, displayName: String?)
    suspend fun setOfflineOnly(enabled: Boolean)
    suspend fun setIncludePrereleases(enabled: Boolean)
    suspend fun setStaleBackupDays(days: Int)
    suspend fun setAutoCheckHours(hours: Int)
    suspend fun setBiometricLockForBundles(enabled: Boolean)
    suspend fun setHideWidgetSummaries(enabled: Boolean)
    suspend fun setFlagSecureEnabled(enabled: Boolean)
    suspend fun setAppLockTimeoutMinutes(minutes: Int)
    suspend fun setAutoForwardExpenses(enabled: Boolean)
    suspend fun setAutoBackupEnabled(enabled: Boolean)
    suspend fun setAutoBackupIntervalDays(days: Int)
    suspend fun setAutoBackupRetentionCount(count: Int)
    suspend fun setAutoPackAutoBundle(enabled: Boolean)
    suspend fun setRecoveryKeyAcknowledged(acknowledged: Boolean)
    suspend fun setSecondaryMirror(uri: String?, displayName: String?)
    suspend fun setUseShizukuIfAvailable(enabled: Boolean)
    suspend fun setIntegrityStatus(timestampMs: Long, summary: String)
    suspend fun setDynamicColor(enabled: Boolean)
    suspend fun setWatchAdbAddress(address: String)
    suspend fun setGitHubDiscoverOwner(owner: String)
    suspend fun setWifiOnlyLargeDownloads(enabled: Boolean)
    suspend fun setAutoBackupBeforeUpdate(enabled: Boolean)
    suspend fun setDriversTree(uri: String?, displayName: String?)
    suspend fun setLastReleaseCheckMs(epochMs: Long)
    suspend fun saveGitHubPat(token: String)
    suspend fun clearGitHubPat()
    suspend fun getGitHubPat(): String?
}

interface PackageInspector {
    fun getDeviceAbis(): List<String>
    fun getOwnSigningCertSha256(): String?
    fun inspectInstalled(descriptor: LensAppDescriptor): InstalledAppInfo
    fun inspectApkArchive(apkFile: File): ApkArchiveInfo?
    fun isPackageInstalled(packageName: String): Boolean
}

interface ApkInstaller {
    val installState: StateFlow<InstallProgressState>
    fun canRequestPackageInstalls(): Boolean
    fun resetState()
    suspend fun installVerifiedApk(
        app: LensAppDescriptor,
        apkFile: File,
        assetName: String,
        ignoreSignatureMismatch: Boolean = false
    )
    fun reportExternalResult(appId: String, success: Boolean, message: String)
}

interface SecretStore {
    fun putSecret(key: String, value: String)
    fun getSecret(key: String): String?
    fun deleteSecret(key: String)
    fun hasSecret(key: String): Boolean
}
