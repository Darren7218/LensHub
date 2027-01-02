package com.lenshub.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lenshub.domain.logic.AssetSelector
import com.lenshub.domain.logic.BackupDiffReport
import com.lenshub.domain.logic.ChecksumParser
import com.lenshub.domain.logic.ExpenseParser
import com.lenshub.domain.logic.RecoveryKey
import com.lenshub.domain.logic.SigningAuditor
import com.lenshub.domain.logic.StoreFilter
import com.lenshub.domain.logic.SuiteHealthScorer
import com.lenshub.domain.logic.TrustPinEvaluator
import com.lenshub.domain.logic.VersionComparator
import com.lenshub.domain.model.AppCategory
import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.AppSettings
import com.lenshub.domain.model.AppSigningAudit
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.AuditEvent
import com.lenshub.domain.model.BackupArtifact
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.BridgedExpense
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.CachedApkInfo
import com.lenshub.domain.model.DashboardSummary
import com.lenshub.domain.model.DiscoveredGitHubApp
import com.lenshub.domain.model.DownloadJobState
import com.lenshub.domain.model.DriverReleaseItem
import com.lenshub.domain.model.ReleaseSourceType
import com.lenshub.domain.model.SavedDriverRecord
import com.lenshub.domain.model.TrustPinResult
import com.lenshub.domain.model.ExpenseSendStatus
import com.lenshub.domain.model.InstallProgressState
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.LanSyncState
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.LensBridgeProtocol
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseChannel
import com.lenshub.domain.model.ReleaseInfo
import com.lenshub.domain.model.RestoreStep
import com.lenshub.domain.model.ShizukuAvailability
import com.lenshub.domain.model.SigningHealthStatus
import com.lenshub.domain.model.SuiteAlert
import com.lenshub.domain.model.SuiteBackupProgress
import com.lenshub.domain.model.SuiteHealthScore
import com.lenshub.domain.model.SuiteSummary
import com.lenshub.domain.model.UpdateQueueItem
import com.lenshub.domain.model.VaultStorageBucket
import com.lenshub.domain.model.WatchInstallProgress
import com.lenshub.domain.repository.ApkInstaller
import com.lenshub.domain.repository.AppRegistryRepository
import com.lenshub.domain.repository.AuditLogRepository
import com.lenshub.domain.repository.BackupVaultRepository
import com.lenshub.domain.repository.ExpenseBridgeRepository
import com.lenshub.domain.repository.LanSyncController
import com.lenshub.domain.repository.LensBridgeDispatcher
import com.lenshub.domain.repository.PackageInspector
import com.lenshub.domain.repository.PackageSnapshot
import com.lenshub.domain.repository.PackageSnapshotProvider
import com.lenshub.domain.repository.ReleaseRepository
import com.lenshub.domain.repository.SettingsRepository
import com.lenshub.domain.repository.ShizukuInstaller
import com.lenshub.domain.repository.SuiteAlertRepository
import com.lenshub.domain.repository.SuiteBridgeRepository
import com.lenshub.domain.repository.UpdateQueueRepository
import com.lenshub.domain.repository.WatchAdbClient
import com.lenshub.domain.repository.WidgetRefresher
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import javax.inject.Inject

data class LensHubUiState(
    val suiteItems: List<AppSuiteItem> = emptyList(),
    val dashboard: DashboardSummary = DashboardSummary(0, 0, 0, 0, 0, 0, 0, 0L, false),
    val healthScore: SuiteHealthScore = SuiteHealthScore(100, 35, 25, 20, 20, emptyList()),
    val artifacts: List<BackupArtifact> = emptyList(),
    val restoreSteps: List<RestoreStep> = emptyList(),
    val expenses: List<BridgedExpense> = emptyList(),
    val alerts: List<SuiteAlert> = emptyList(),
    val auditEvents: List<AuditEvent> = emptyList(),
    val signingAudits: List<AppSigningAudit> = emptyList(),
    val signingMismatchCount: Int = 0,
    val storageBuckets: List<VaultStorageBucket> = emptyList(),
    val lanSyncState: LanSyncState = LanSyncState(),
    val updateQueue: List<UpdateQueueItem> = emptyList(),
    val shizukuStatus: ShizukuAvailability = ShizukuAvailability.NOT_INSTALLED,
    val watchInstallProgress: WatchInstallProgress = WatchInstallProgress(),
    val settings: AppSettings = AppSettings(),
    val installState: InstallProgressState = InstallProgressState.Idle,
    val isRefreshingReleases: Boolean = false,
    val isScanningVault: Boolean = false,
    val isWorkingOnBundle: Boolean = false,
    val canInstallPackages: Boolean = false,
    val suiteBackupProgress: List<SuiteBackupProgress> = emptyList(),
    val bridgeReadyCount: Int = 0,
    val releaseHistoryAppId: String? = null,
    val releaseHistory: List<ReleaseInfo> = emptyList(),
    val isLoadingHistory: Boolean = false,
    val activeRecoveryKey: String? = null,
    val latestBackupDiff: BackupDiffReport? = null,
    val discoveredApps: List<DiscoveredGitHubApp> = emptyList(),
    val isDiscoveringApps: Boolean = false,
    val trustPins: Map<String, TrustPinResult> = emptyMap(),
    val drivers: List<DriverReleaseItem> = emptyList(),
    val savedDrivers: List<SavedDriverRecord> = emptyList(),
    val isRefreshingDrivers: Boolean = false,
    val downloadJobs: List<DownloadJobState> = emptyList()
)

@HiltViewModel
class LensHubViewModel @Inject constructor(
    private val appRegistry: AppRegistryRepository,
    private val releaseRepository: ReleaseRepository,
    private val vaultRepository: BackupVaultRepository,
    private val expenseRepository: ExpenseBridgeRepository,
    private val settingsRepository: SettingsRepository,
    private val suiteBridgeRepository: SuiteBridgeRepository,
    private val suiteAlertRepository: SuiteAlertRepository,
    private val auditLogRepository: AuditLogRepository,
    private val updateQueueRepository: UpdateQueueRepository,
    private val updateQueueController: UpdateQueueController,
    private val storeDelegate: HubStoreDelegate,
    private val lanSyncController: LanSyncController,
    private val bridgeDispatcher: LensBridgeDispatcher,
    private val packageInspector: PackageInspector,
    private val packageSnapshotProvider: PackageSnapshotProvider,
    private val apkInstaller: ApkInstaller,
    private val shizukuInstaller: ShizukuInstaller,
    private val watchAdbClient: WatchAdbClient,
    private val widgetRefresher: WidgetRefresher
) : ViewModel() {

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    private val _cachedApks = MutableStateFlow<Map<String, List<CachedApkInfo>>>(emptyMap())
    private val _storageBuckets = MutableStateFlow<List<VaultStorageBucket>>(emptyList())
    private val _isRefreshingReleases = MutableStateFlow(false)
    private val _isScanningVault = MutableStateFlow(false)
    private val _isWorkingOnBundle = MutableStateFlow(false)
    private val _downloadProgress = MutableStateFlow<InstallProgressState?>(null)
    private val _historyState = MutableStateFlow(Triple<String?, List<ReleaseInfo>, Boolean>(null, emptyList(), false))
    private val _recoveryKey = MutableStateFlow<String?>(null)
    private val _backupDiff = MutableStateFlow<BackupDiffReport?>(null)
    private val _shizukuStatus = MutableStateFlow(ShizukuAvailability.NOT_INSTALLED)
    private val _discoveredApps = MutableStateFlow<List<DiscoveredGitHubApp>>(emptyList())
    private val _isDiscoveringApps = MutableStateFlow(false)

    private var lastDownloadedApk: Triple<LensAppDescriptor, File, String>? = null
    private var pendingCreateBundlePassword: CharArray? = null
    private var pendingOpenBundlePassword: CharArray? = null

    fun stageCreateBundlePassword(password: CharArray) {
        pendingCreateBundlePassword?.fill('\u0000')
        pendingCreateBundlePassword = password
    }
    fun consumeCreateBundlePassword(): CharArray? = pendingCreateBundlePassword.also { pendingCreateBundlePassword = null }
    fun clearCreateBundlePassword() { pendingCreateBundlePassword?.fill('\u0000'); pendingCreateBundlePassword = null }

    fun stageOpenBundlePassword(password: CharArray) {
        pendingOpenBundlePassword?.fill('\u0000')
        pendingOpenBundlePassword = password
    }
    fun consumeOpenBundlePassword(): CharArray? = pendingOpenBundlePassword.also { pendingOpenBundlePassword = null }
    fun clearOpenBundlePassword() { pendingOpenBundlePassword?.fill('\u0000'); pendingOpenBundlePassword = null }

    override fun onCleared() {
        clearCreateBundlePassword()
        clearOpenBundlePassword()
        super.onCleared()
    }

    private val baseDataFlow = combine(
        appRegistry.observeApps(),
        releaseRepository.observeReleases(),
        vaultRepository.observeArtifacts(),
        vaultRepository.observeRestoreSteps(),
        expenseRepository.observeExpenses()
    ) { apps, releases, artifacts, restoreSteps, expenses ->
        BaseData(apps, releases, artifacts, restoreSteps, expenses)
    }

    private val statusFlow = combine(
        settingsRepository.observeSettings(),
        apkInstaller.installState,
        _downloadProgress,
        _isRefreshingReleases,
        _isScanningVault
    ) { settings, installState, downloadState, refreshing, scanning ->
        StatusData(settings, downloadState ?: installState, refreshing, scanning)
    }

    private val bridgeDataFlow = combine(
        suiteBridgeRepository.observeSummaries(),
        suiteBridgeRepository.observeBackupProgress(),
        suiteAlertRepository.observeActiveAlerts(),
        auditLogRepository.observeRecent(150),
        _isWorkingOnBundle
    ) { summaries, progressMap, alerts, audits, bundleBusy ->
        BridgeData(summaries, progressMap, alerts, audits, bundleBusy)
    }

    private val v4Flow = combine(
        packageSnapshotProvider.snapshot,
        updateQueueRepository.observeQueue(),
        _shizukuStatus,
        watchAdbClient.progress,
        combine(_recoveryKey, _backupDiff) { key, diff -> key to diff }
    ) { snap, queue, shizuku, watchProg, keyDiff ->
        V4Data(snap, queue, shizuku, watchProg, keyDiff.first, keyDiff.second)
    }

    private val extrasFlow = combine(
        _cachedApks,
        _storageBuckets,
        lanSyncController.state,
        _historyState,
        combine(_discoveredApps, _isDiscoveringApps) { list, busy -> list to busy }
    ) { cacheMap, buckets, lan, history, disc ->
        ExtrasData(cacheMap, buckets, lan, history, disc.first, disc.second)
    }

    private val v6Flow = combine(
        storeDelegate.drivers,
        storeDelegate.savedDrivers,
        storeDelegate.isRefreshingDrivers,
        storeDelegate.downloadJobs
    ) { drivers, saved, loadingDrv, jobs ->
        V6Data(drivers, saved, loadingDrv, jobs)
    }

    val uiState: StateFlow<LensHubUiState> = combine(
        combine(baseDataFlow, statusFlow, bridgeDataFlow) { b, s, br -> Triple(b, s, br) },
        extrasFlow,
        v4Flow,
        v6Flow
    ) { (base, status, bridge), extras, v4, v6 ->
        val now = System.currentTimeMillis()
        val staleMs = status.settings.staleBackupDays * 86_400_000L
        val pkgSnap = v4.pkgSnapshot

        // ZERO synchronous PackageManager IPCs here — strictly reads cached snapshot!
        val items = base.apps.filter { it.enabled }.map { desc ->
            val installed = pkgSnap.installedByAppId[desc.id]
                ?: InstalledAppInfo(packageName = desc.packageName, isInstalled = false)
            val release = base.releases[desc.id]
            val selectedAsset = release?.let {
                AssetSelector.selectBestApk(
                    assets = it.assets,
                    deviceAbis = status.settings.deviceAbis,
                    platform = desc.platform,
                    assetFilterRegex = desc.assetFilterRegex
                )
            }
            val hasUpdate = installed.isInstalled &&
                release != null &&
                VersionComparator.isNewer(release.tagName, installed.versionName)
            val latestBackup = base.artifacts
                .filter { it.appId == desc.id }
                .maxByOrNull { it.lastModifiedMs }
            val ageDays = latestBackup?.let { ((now - it.lastModifiedMs).coerceAtLeast(0L) / 86_400_000L) }
            val isStale = desc.hasBackupSupport && installed.isInstalled &&
                (latestBackup == null || (now - latestBackup.lastModifiedMs) > staleMs)
            AppSuiteItem(
                descriptor = desc,
                installed = installed,
                latestRelease = release,
                hasUpdate = hasUpdate,
                selectedAsset = selectedAsset,
                latestBackup = latestBackup,
                backupAgeDays = ageDays,
                isBackupStale = isStale,
                cachedApks = extras.cacheMap[desc.id].orEmpty(),
                summary = bridge.summaries[desc.id],
                bridgeReady = installed.packageName in pkgSnap.bridgeReadyPackages
            )
        }

        val signingAudits = SigningAuditor.audit(
            pkgSnap.ownCertSha256,
            items.filter { it.descriptor.id != "lenshub" && it.descriptor.category == AppCategory.LENS_SUITE }
        )
        val trustPinMap = TrustPinEvaluator.evaluateAll(pkgSnap.ownCertSha256, items).associateBy { it.appId }
        val statefulInstalled = items.filter { it.descriptor.hasBackupSupport && it.installed.isInstalled }
        val validCount = statefulInstalled.count { item ->
            val s = item.latestBackup?.validationStatus
            s == BackupValidationStatus.VALID || s == BackupValidationStatus.ENCRYPTED_HEADER_OK
        }
        val dashboard = DashboardSummary(
            installedCount = items.count { it.installed.isInstalled },
            totalSuiteCount = items.size,
            updatesAvailableCount = items.count { it.hasUpdate },
            trackedBackupsCount = statefulInstalled.size,
            validBackupsCount = validCount,
            staleBackupsCount = statefulInstalled.count { it.isBackupStale },
            pendingExpensesCount = base.expenses.count { it.status == ExpenseSendStatus.PENDING },
            lastReleaseCheckMs = status.settings.lastReleaseCheckMs,
            vaultConfigured = !status.settings.vaultTreeUri.isNullOrBlank()
        )
        val health = SuiteHealthScorer.compute(items, signingAudits, bridge.alerts, status.settings)

        LensHubUiState(
            suiteItems = items,
            dashboard = dashboard,
            healthScore = health,
            artifacts = base.artifacts,
            restoreSteps = base.restoreSteps,
            expenses = base.expenses,
            alerts = bridge.alerts,
            auditEvents = bridge.auditEvents,
            signingAudits = signingAudits,
            signingMismatchCount = signingAudits.count { it.status == SigningHealthStatus.MISMATCH },
            storageBuckets = extras.storageBuckets,
            lanSyncState = extras.lanSyncState,
            updateQueue = v4.updateQueue,
            shizukuStatus = v4.shizukuStatus,
            watchInstallProgress = v4.watchProgress,
            settings = status.settings,
            installState = status.installState,
            isRefreshingReleases = status.isRefreshing,
            isScanningVault = status.isScanning,
            isWorkingOnBundle = bridge.bundleBusy,
            canInstallPackages = apkInstaller.canRequestPackageInstalls(),
            suiteBackupProgress = bridge.backupProgress.values.toList(),
            bridgeReadyCount = items.count { it.bridgeReady },
            releaseHistoryAppId = extras.historyState.first,
            releaseHistory = extras.historyState.second,
            isLoadingHistory = extras.historyState.third,
            activeRecoveryKey = v4.recoveryKey,
            latestBackupDiff = v4.backupDiff,
            discoveredApps = extras.discoveredApps,
            isDiscoveringApps = extras.isDiscoveringApps,
            trustPins = trustPinMap,
            drivers = v6.drivers,
            savedDrivers = v6.savedDrivers,
            isRefreshingDrivers = v6.isRefreshingDrivers,
            downloadJobs = v6.downloadJobs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LensHubUiState()
    )

    init {
        refreshInstalledStatus()
        viewModelScope.launch {
            apkInstaller.installState.collect { st ->
                if (st is InstallProgressState.Succeeded ||
                    st is InstallProgressState.Failed ||
                    st is InstallProgressState.SignatureMismatch
                ) {
                    updateQueueController.onInstallOutcome(st, uiState.value.suiteItems) { emit(it) }
                    if (st is InstallProgressState.Succeeded) refreshInstalledStatus()
                }
            }
        }
    }

    fun refreshInstalledStatus() {
        viewModelScope.launch {
            val apps = appRegistry.getApps().filter { it.enabled }
            packageSnapshotProvider.refresh(apps)
            _shizukuStatus.value = shizukuInstaller.availability()
            _cachedApks.value = releaseRepository.listCachedApks().groupBy { it.appId }
            _storageBuckets.value = vaultRepository.computeStorageBreakdown()
        }
    }

    fun refreshAllReleases() {
        if (_isRefreshingReleases.value) return
        viewModelScope.launch {
            _isRefreshingReleases.value = true
            val result = releaseRepository.refreshAll(appRegistry.getApps())
            _isRefreshingReleases.value = false
            result.onSuccess { count ->
                auditLogRepository.record("updater", action = "Checked GitHub Releases", detail = "$count repo(s) refreshed (ETag 304)")
                widgetRefresher.refreshAll()
                emit("Checked GitHub Releases ($count synced).")
            }.onFailure { err ->
                auditLogRepository.record("updater", action = "Release check failed", detail = err.message.orEmpty(), success = false)
                emit(err.message ?: "Release check failed.")
            }
        }
    }

    fun loadReleaseHistory(app: LensAppDescriptor) {
        _historyState.value = Triple(app.id, emptyList(), true)
        viewModelScope.launch {
            releaseRepository.fetchReleaseHistory(app, limit = 5)
                .onSuccess { _historyState.value = Triple(app.id, it, false) }
                .onFailure {
                    _historyState.value = Triple(null, emptyList(), false)
                    emit(it.message ?: "Could not load release history.")
                }
        }
    }

    fun closeReleaseHistory() { _historyState.value = Triple(null, emptyList(), false) }

    fun downloadAndInstall(item: AppSuiteItem, customAsset: ReleaseAsset? = null, customRelease: ReleaseInfo? = null) {
        if (_downloadProgress.value != null) {
            emit("Another download is already in progress.")
            return
        }
        val release = customRelease ?: item.latestRelease ?: return
        val asset = customAsset ?: item.selectedAsset ?: run {
            emit("No compatible APK asset found in ${release.tagName}.")
            return
        }
        viewModelScope.launch {
            val expectedSha = ChecksumParser.lookup(release.checksums, asset.name)
            _downloadProgress.value = InstallProgressState.Downloading(item.descriptor.id, 0L, asset.sizeBytes)
            val downloadResult = releaseRepository.downloadAsset(
                app = item.descriptor,
                asset = asset,
                expectedSha256 = expectedSha,
                onProgress = { read, total ->
                    _downloadProgress.value = InstallProgressState.Downloading(item.descriptor.id, read, total)
                }
            )
            refreshInstalledStatus()
            downloadResult.onFailure { err ->
                _downloadProgress.value = null
                auditLogRepository.record("updater", item.descriptor.id, "Download failed", err.message.orEmpty(), success = false)
                apkInstaller.reportExternalResult(item.descriptor.id, false, err.message ?: "Download failed.")
                return@launch
            }
            val apkFile = downloadResult.getOrThrow()
            _downloadProgress.value = null

            // Auto-learn package ID for GitHub-discovered apps on their first APK download
            val effectiveDescriptor = if (item.descriptor.packageName.isBlank()) {
                val detected = packageInspector.inspectApkArchive(apkFile)?.packageName.orEmpty()
                if (detected.isNotBlank()) {
                    val updated = item.descriptor.copy(packageName = detected)
                    appRegistry.upsertCustomApp(updated)
                    refreshInstalledStatus()
                    updated
                } else {
                    item.descriptor
                }
            } else {
                item.descriptor
            }

            if (effectiveDescriptor.platform == AppPlatform.WEAR_OS) {
                val stagedPath = vaultRepository.stageWearApkToVault(apkFile, effectiveDescriptor.id).getOrDefault(apkFile.absolutePath)
                auditLogRepository.record("updater", effectiveDescriptor.id, "Staged Wear APK", stagedPath)
                apkInstaller.reportExternalResult(effectiveDescriptor.id, true, "Staged Wear APK: $stagedPath")
                emit("Staged ${asset.name} → $stagedPath")
            } else {
                lastDownloadedApk = Triple(effectiveDescriptor, apkFile, asset.name)
                if (uiState.value.settings.useShizukuIfAvailable && shizukuInstaller.availability() == ShizukuAvailability.READY) {
                    val res = shizukuInstaller.installApkSilently(apkFile)
                    if (res.isSuccess) {
                        auditLogRepository.record("updater", effectiveDescriptor.id, "Shizuku silent install", asset.name)
                        apkInstaller.reportExternalResult(effectiveDescriptor.id, true, "${effectiveDescriptor.displayName} updated silently via Shizuku.")
                        refreshInstalledStatus()
                        return@launch
                    }
                }
                auditLogRepository.record("updater", effectiveDescriptor.id, "Verified APK install started", asset.name)
                apkInstaller.installVerifiedApk(effectiveDescriptor, apkFile, asset.name)
            }
        }
    }

    fun installAllUpdates() {
        viewModelScope.launch {
            updateQueueController.startBatch(
                candidates = uiState.value.suiteItems,
                useShizuku = uiState.value.settings.useShizukuIfAvailable
            ) { emit(it) }
            refreshInstalledStatus()
        }
    }

    fun skipQueueItem(appId: String) {
        viewModelScope.launch {
            updateQueueController.skipItem(appId, uiState.value.suiteItems) { emit(it) }
        }
    }

    fun cancelUpdateQueue() {
        viewModelScope.launch {
            updateQueueController.cancelQueue()
            emit("Update queue cleared.")
        }
    }

    fun requestShizukuPermission() {
        shizukuInstaller.requestPermission()
        viewModelScope.launch { _shizukuStatus.value = shizukuInstaller.availability() }
    }

    fun pushWearApkDirectly(item: AppSuiteItem) {
        val cached = item.cachedApks.firstOrNull() ?: run {
            emit("Stage/download a Wear APK first.")
            return
        }
        val addr = uiState.value.settings.watchAdbAddress
        viewModelScope.launch {
            watchAdbClient.pushAndInstall(addr, File(cached.absolutePath), item.descriptor.packageName)
                .onSuccess { msg ->
                    viewModelScope.launch {
                        appRegistry.recordWatchPush(item.descriptor.id, cached.versionLabel ?: cached.fileName, System.currentTimeMillis())
                    }
                    auditLogRepository.record("wear_adb", item.descriptor.id, "Pushed to Watch8", msg)
                    emit(msg)
                }
                .onFailure { err ->
                    auditLogRepository.record("wear_adb", item.descriptor.id, "Watch push failed", err.message.orEmpty(), success = false)
                    emit(err.message ?: "Watch ADB push failed.")
                }
        }
    }

    fun installCachedApk(app: LensAppDescriptor, cached: CachedApkInfo) {
        val file = File(cached.absolutePath)
        if (!file.isFile) { emit("Cached APK is missing."); refreshInstalledStatus(); return }
        viewModelScope.launch {
            if (app.platform == AppPlatform.WEAR_OS) {
                val stagedPath = vaultRepository.stageWearApkToVault(file, app.id).getOrDefault(file.absolutePath)
                emit("Staged ${cached.fileName} → $stagedPath")
            } else {
                lastDownloadedApk = Triple(app, file, cached.fileName)
                apkInstaller.installVerifiedApk(app, file, cached.fileName)
            }
        }
    }

    fun deleteCachedApk(cached: CachedApkInfo) = viewModelScope.launch {
        val removed = releaseRepository.deleteCachedApk(cached.absolutePath)
        refreshInstalledStatus()
        emit(if (removed) "Deleted ${cached.fileName} from cache." else "Could not delete cached APK.")
    }

    fun clearAllApkCache() = viewModelScope.launch {
        val count = releaseRepository.clearAllApkCache()
        refreshInstalledStatus()
        auditLogRepository.record("maintenance", action = "Cleared APK cache", detail = "$count file(s)")
        emit("Cleared $count cached APK${if (count == 1) "" else "s"}.")
    }

    fun proceedDespiteSignatureMismatch() {
        val pending = lastDownloadedApk ?: return
        viewModelScope.launch {
            auditLogRepository.record("security", pending.first.id, "Signature mismatch override", pending.third, success = false)
            apkInstaller.installVerifiedApk(pending.first, pending.second, pending.third, ignoreSignatureMismatch = true)
        }
    }

    fun dismissInstallState() { _downloadProgress.value = null; apkInstaller.resetState() }

    fun setVaultTree(uri: String, displayName: String) = viewModelScope.launch {
        settingsRepository.setVaultTree(uri, displayName)
        emit("Vault linked: $displayName")
        scanVault()
    }

    fun setSecondaryMirror(uri: String, displayName: String) = viewModelScope.launch {
        settingsRepository.setSecondaryMirror(uri, displayName)
        emit("Secondary mirror linked: $displayName")
    }

    fun mirrorLatestBundle() = viewModelScope.launch {
        _isWorkingOnBundle.value = true
        val res = vaultRepository.mirrorLatestBundle()
        _isWorkingOnBundle.value = false
        res.onSuccess { msg ->
            auditLogRepository.record("vault", action = "Mirrored bundle (3-2-1)", detail = msg)
            emit("Mirrored: $msg")
        }.onFailure { err ->
            emit(err.message ?: "Mirror failed.")
        }
    }

    fun scanVault() {
        if (_isScanningVault.value) return
        viewModelScope.launch {
            _isScanningVault.value = true
            val res = vaultRepository.scanVault()
            _isScanningVault.value = false
            res.onSuccess { list ->
                _storageBuckets.value = vaultRepository.computeStorageBreakdown()
                widgetRefresher.refreshAll()
                auditLogRepository.record("vault", action = "Vault scanned", detail = "${list.size} artifacts")
                emit("Vault scanned: ${list.size} backup file${if (list.size == 1) "" else "s"} indexed.")
            }.onFailure { emit(it.message ?: "Vault scan failed.") }
        }
    }

    fun pruneOldBackups() = viewModelScope.launch {
        val keep = uiState.value.settings.autoBackupRetentionCount
        vaultRepository.pruneOldBackups(keep)
            .onSuccess { count ->
                _storageBuckets.value = vaultRepository.computeStorageBreakdown()
                auditLogRepository.record("vault", action = "Pruned old backups", detail = "Removed $count (keep $keep/app)")
                emit(if (count == 0) "Nothing to prune (keeping $keep per app)." else "Pruned $count old backup${if (count == 1) "" else "s"}.")
            }
            .onFailure { emit(it.message ?: "Prune failed.") }
    }

    fun revealRecoveryKey() = viewModelScope.launch {
        _recoveryKey.value = vaultRepository.getOrCreateAutoBundleRecoveryKey()
    }

    fun hideRecoveryKey() { _recoveryKey.value = null }

    fun acknowledgeRecoveryKey() = viewModelScope.launch {
        settingsRepository.setRecoveryKeyAcknowledged(true)
        auditLogRepository.record("security", action = "Recovery key acknowledged")
        emit("Recovery key marked saved.")
    }

    fun rotateRecoveryKey(customKey: String? = null) = viewModelScope.launch {
        runCatching { vaultRepository.rotateAutoBundleRecoveryKey(customKey) }
            .onSuccess {
                _recoveryKey.value = it
                auditLogRepository.record("security", action = "Rotated auto-bundle recovery key")
                emit("Rotated recovery key. Save the new Emergency Recovery Kit!")
            }
            .onFailure { emit(it.message ?: "Could not rotate key.") }
    }

    suspend fun getRecoveryKitText(): String {
        val key = vaultRepository.getOrCreateAutoBundleRecoveryKey()
        return RecoveryKey.formatKitText(
            key = key,
            deviceName = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim(),
            createdIso = java.time.Instant.now().toString()
        )
    }

    fun verifyLatestAutoBundle() = viewModelScope.launch {
        _isWorkingOnBundle.value = true
        val res = vaultRepository.verifyLatestBundleIntegrity()
        _isWorkingOnBundle.value = false
        val now = System.currentTimeMillis()
        res.onSuccess { msg ->
            settingsRepository.setIntegrityStatus(now, msg)
            auditLogRepository.record("integrity", action = "Manual integrity drill passed", detail = msg)
            emit("✓ $msg")
        }.onFailure { err ->
            val msg = err.message ?: "Integrity check failed."
            settingsRepository.setIntegrityStatus(now, msg)
            auditLogRepository.record("security", action = "Integrity drill failed", detail = msg, success = false)
            emit(msg)
        }
    }

    fun compareLatestTwoBackups(appId: String) = viewModelScope.launch {
        val list = uiState.value.artifacts.filter { it.appId == appId }.sortedByDescending { it.lastModifiedMs }
        if (list.size < 2) { emit("Need at least 2 backups for this app to compare."); return@launch }
        vaultRepository.compareBackups(list[0], list[1])
            .onSuccess { _backupDiff.value = it }
            .onFailure { emit(it.message ?: "Diff failed.") }
    }

    fun dismissBackupDiff() { _backupDiff.value = null }

    fun createMigrationBundle(destinationUri: String, password: CharArray) = viewModelScope.launch {
        _isWorkingOnBundle.value = true
        val state = uiState.value
        val latestPerApp = state.artifacts
            .filter {
                it.appId != null && (it.validationStatus == BackupValidationStatus.VALID ||
                    it.validationStatus == BackupValidationStatus.ENCRYPTED_HEADER_OK)
            }
            .groupBy { it.appId!! }.values.mapNotNull { list -> list.maxByOrNull { it.lastModifiedMs } }
        val versions = state.suiteItems.associate { it.descriptor.id to it.installed.versionName }
        val res = vaultRepository.createMigrationBundle(destinationUri, password, latestPerApp, versions)
        _isWorkingOnBundle.value = false
        res.onSuccess { manifest ->
            auditLogRepository.record("vault", action = "Created .lensbundle", detail = "${manifest.entries.size} app backups")
            emit("Encrypted bundle saved (${manifest.entries.size} app backups).")
        }.onFailure { err ->
            auditLogRepository.record("vault", action = "Bundle export failed", detail = err.message.orEmpty(), success = false)
            emit(err.message ?: "Failed to create .lensbundle.")
        }
    }

    fun openMigrationBundle(sourceUri: String, password: CharArray) = viewModelScope.launch {
        _isWorkingOnBundle.value = true
        val res = vaultRepository.openMigrationBundle(sourceUri, password)
        _isWorkingOnBundle.value = false
        res.onSuccess { (manifest, steps) ->
            auditLogRepository.record("vault", action = "Unlocked .lensbundle", detail = "${manifest.entries.size} apps extracted")
            emit("Unlocked bundle (${manifest.entries.size} apps). Extracted ${steps.size} files to LensVault/restore.")
        }.onFailure { err ->
            auditLogRepository.record("vault", action = "Bundle unlock failed", detail = err.message.orEmpty(), success = false)
            emit(err.message ?: "Failed to unlock .lensbundle.")
        }
    }

    fun triggerGuidedRestore(step: RestoreStep) {
        val desc = uiState.value.suiteItems.find { it.descriptor.id == step.appId }?.descriptor
            ?: BuiltInSuite.byId(step.appId) ?: run { emit("App descriptor not found."); return }
        val ok = bridgeDispatcher.launchGuidedRestore(desc, step.extractedUri)
        emit(if (ok) "Launched guided restore for ${desc.displayName}." else "${desc.displayName} is not installed yet.")
    }

    fun toggleRestoreStep(step: RestoreStep) = viewModelScope.launch { vaultRepository.setRestoreStepCompleted(step.id, !step.completed) }
    fun clearRestoreChecklist() = viewModelScope.launch { vaultRepository.clearRestoreChecklist(); emit("Restore checklist cleared.") }

    fun importExpensePayload(raw: String) = viewModelScope.launch {
        expenseRepository.importRawPayload(raw).onSuccess { r ->
            auditLogRepository.record("bridge", action = "Imported expenses", detail = "${r.addedCount} added, ${r.duplicateCount} dupes")
            widgetRefresher.refreshAll()
            if (uiState.value.settings.autoForwardExpenses && r.addedCount > 0) sendAllPendingToMoneyLens()
            else {
                emit(buildString {
                    append("Added ${r.addedCount} expense${if (r.addedCount == 1) "" else "s"}")
                    if (r.duplicateCount > 0) append(" (${r.duplicateCount} duplicate${if (r.duplicateCount == 1) "" else "s"} skipped)")
                })
            }
        }.onFailure { emit(it.message ?: "Could not import expense payload.") }
    }

    fun sendAllPendingToMoneyLens(): Boolean {
        val pending = uiState.value.expenses.filter { it.status == ExpenseSendStatus.PENDING }
        if (pending.isEmpty()) { emit("No pending expenses to send."); return false }
        val json = ExpenseParser.toMoneyLensExportJson(pending)
        val ok = bridgeDispatcher.sendStructuredExpense(BuiltInSuite.MONEYLENS_PACKAGE, json)
        if (ok) {
            markExpensesSent(pending.map { it.id })
            viewModelScope.launch { auditLogRepository.record("bridge", "moneylens", "Batch forwarded expenses", "${pending.size} item(s)") }
            emit("Sent ${pending.size} expense${if (pending.size == 1) "" else "s"} to MoneyLens Inbox.")
        } else emit("Installed MoneyLens lacks direct batch import. Tap individual items or export CSV.")
        return ok
    }

    fun updateExpenseCategory(expenseId: String, category: String) = viewModelScope.launch { expenseRepository.updateCategory(expenseId, category) }
    fun markExpensesSent(ids: List<String>) = viewModelScope.launch { expenseRepository.markSent(ids); widgetRefresher.refreshAll() }
    fun deleteExpense(id: String) = viewModelScope.launch { expenseRepository.deleteExpense(id); widgetRefresher.refreshAll() }
    fun clearSentExpenses() = viewModelScope.launch { expenseRepository.clearSent(); widgetRefresher.refreshAll(); emit("Cleared sent history.") }

    fun exportExpensesCsv(destinationUri: String, onlyPending: Boolean) = viewModelScope.launch {
        val items = if (onlyPending) uiState.value.expenses.filter { it.status == ExpenseSendStatus.PENDING } else uiState.value.expenses
        expenseRepository.exportCsv(items, destinationUri)
            .onSuccess { emit("Exported $it expense${if (it == 1) "" else "s"} to CSV.") }
            .onFailure { emit(it.message ?: "CSV export failed.") }
    }

    fun dismissAlert(id: String) = viewModelScope.launch { suiteAlertRepository.dismissAlert(id); widgetRefresher.refreshAll() }
    fun clearAuditLog() = viewModelScope.launch { auditLogRepository.clear(); emit("Audit log cleared.") }
    suspend fun getAuditLogExportJson(): String = auditLogRepository.exportJson()

    fun toggleLanSync() {
        if (lanSyncController.state.value.running) {
            lanSyncController.stop()
            emit("LAN Sync stopped.")
        } else {
            lanSyncController.start()
                .onSuccess { emit("LAN Sync TLS started at ${it.baseUrl}") }
                .onFailure { emit(it.message ?: "Could not start LAN Sync.") }
        }
    }

    fun setOfflineOnly(enabled: Boolean) = viewModelScope.launch { settingsRepository.setOfflineOnly(enabled) }
    fun setIncludePrereleases(enabled: Boolean) = viewModelScope.launch { settingsRepository.setIncludePrereleases(enabled) }
    fun setStaleBackupDays(days: Int) = viewModelScope.launch { settingsRepository.setStaleBackupDays(days) }
    fun setAutoCheckHours(hours: Int) = viewModelScope.launch {
        settingsRepository.setAutoCheckHours(hours)
        emit(if (hours == 0) "Automatic checks disabled." else "Update checks scheduled every ${hours}h.")
    }
    fun setBiometricLock(enabled: Boolean) = viewModelScope.launch { settingsRepository.setBiometricLockForBundles(enabled) }
    fun setHideWidgetSummaries(enabled: Boolean) = viewModelScope.launch { settingsRepository.setHideWidgetSummaries(enabled); widgetRefresher.refreshAll() }
    fun setFlagSecure(enabled: Boolean) = viewModelScope.launch { settingsRepository.setFlagSecureEnabled(enabled) }
    fun setAppLockTimeout(minutes: Int) = viewModelScope.launch { settingsRepository.setAppLockTimeoutMinutes(minutes) }
    fun setAutoForwardExpenses(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoForwardExpenses(enabled) }
    fun setAutoBackupEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoBackupEnabled(enabled) }
    fun setAutoBackupIntervalDays(days: Int) = viewModelScope.launch { settingsRepository.setAutoBackupIntervalDays(days) }
    fun setAutoBackupRetention(count: Int) = viewModelScope.launch { settingsRepository.setAutoBackupRetentionCount(count) }
    fun setAutoPackAutoBundle(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoPackAutoBundle(enabled) }
    fun setUseShizuku(enabled: Boolean) = viewModelScope.launch {
        settingsRepository.setUseShizukuIfAvailable(enabled)
        _shizukuStatus.value = shizukuInstaller.availability()
    }
    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
    fun setWatchAdbAddress(address: String) = viewModelScope.launch { settingsRepository.setWatchAdbAddress(address) }
    fun setWifiOnlyLargeDownloads(enabled: Boolean) = viewModelScope.launch { settingsRepository.setWifiOnlyLargeDownloads(enabled) }
    fun setAutoBackupBeforeUpdate(enabled: Boolean) = viewModelScope.launch { settingsRepository.setAutoBackupBeforeUpdate(enabled) }
    fun setDriversTree(uri: String, displayName: String) = viewModelScope.launch {
        settingsRepository.setDriversTree(uri, displayName)
        emit("Drivers folder linked: $displayName")
    }
    fun toggleFavorite(appId: String, favorite: Boolean) = viewModelScope.launch { storeDelegate.toggleFavorite(appId, favorite) }
    fun pinAppCert(appId: String, sha256: String) = viewModelScope.launch { storeDelegate.pinCert(appId, sha256) { emit(it) } }
    fun updateAppSource(
        appId: String,
        displayName: String,
        sourceType: ReleaseSourceType,
        sourceHost: String,
        owner: String,
        repo: String,
        fallbackGithubRepo: String,
        assetFilterRegex: String
    ) = viewModelScope.launch {
        storeDelegate.updateSource(appId, displayName, sourceType, sourceHost, owner, repo, fallbackGithubRepo, assetFilterRegex) { emit(it) }
        refreshInstalledStatus()
    }
    fun refreshDrivers() = viewModelScope.launch { storeDelegate.refreshDrivers { emit(it) } }
    fun downloadDriver(item: DriverReleaseItem) = viewModelScope.launch { storeDelegate.downloadDriver(item) { emit(it) } }
    fun pauseDownload(appId: String) { storeDelegate.pauseDownload(appId); emit("Pausing download…") }
    fun cancelDownload(appId: String) { storeDelegate.cancelDownload(appId); emit("Cancelled download.") }
    suspend fun exportCatalogJson(): String = storeDelegate.exportCatalogJson()
    fun importCatalogJson(raw: String) = viewModelScope.launch { storeDelegate.importCatalogJson(raw) { emit(it) } }

    fun discoverGitHubApps(owner: String) {
        val cleanOwner = owner.trim().ifBlank { "Darren7218" }
        if (_isDiscoveringApps.value) return
        viewModelScope.launch {
            _isDiscoveringApps.value = true
            settingsRepository.setGitHubDiscoverOwner(cleanOwner)
            val existing = appRegistry.getApps()
            releaseRepository.discoverGitHubApps(cleanOwner, existing)
                .onSuccess { list ->
                    _discoveredApps.value = list
                    auditLogRepository.record("store", action = "Scanned GitHub repos", detail = "$cleanOwner: ${list.size} APK repo(s)")
                    emit("Found ${list.size} APK repo${if (list.size == 1) "" else "s"} under $cleanOwner.")
                }
                .onFailure { err ->
                    emit(err.message ?: "GitHub discovery failed.")
                }
            _isDiscoveringApps.value = false
        }
    }

    fun clearDiscoveredApps() {
        _discoveredApps.value = emptyList()
    }

    fun addDiscoveredApp(discovered: DiscoveredGitHubApp) = viewModelScope.launch {
        val lowerName = discovered.repo.lowercase(Locale.ROOT)
        val isWear = lowerName.contains("wear") || lowerName.contains("watch")
        val inferredCategory = when {
            lowerName.contains("legado") || lowerName.contains("read") || lowerName.contains("book") -> AppCategory.READING
            lowerName.contains("watchface") || lowerName.contains("watch-face") -> AppCategory.WATCH_FACES
            isWear -> AppCategory.WEAR_OS
            lowerName.endsWith("lens") -> AppCategory.LENS_SUITE
            else -> AppCategory.TOOLS
        }
        val slug = StoreFilter.slugifyRepo(discovered.repo)
        val appId = "gh_${StoreFilter.slugifyRepo(discovered.owner)}_$slug"
        val newApp = LensAppDescriptor(
            id = appId,
            displayName = discovered.repo,
            packageName = "",
            platform = if (isWear) AppPlatform.WEAR_OS else AppPlatform.ANDROID,
            githubOwner = discovered.owner,
            githubRepo = discovered.repo,
            backupFormat = BackupFormatKind.NONE,
            accentHex = when (inferredCategory) {
                AppCategory.READING -> 0xFF8E4A49L
                AppCategory.WEAR_OS -> 0xFF3A7B6CL
                AppCategory.WATCH_FACES -> 0xFF4A90B8L
                AppCategory.LENS_SUITE -> 0xFF4F6F52L
                else -> 0xFF536B61L
            },
            subtitle = discovered.description.ifBlank { "GitHub release from ${discovered.owner}/${discovered.repo}" },
            category = inferredCategory,
            isBuiltIn = false,
            enabled = true
        )
        appRegistry.upsertCustomApp(newApp)
        _discoveredApps.value = _discoveredApps.value.map {
            if (it.owner.equals(discovered.owner, true) && it.repo.equals(discovered.repo, true)) {
                it.copy(alreadyTracked = true)
            } else {
                it
            }
        }
        releaseRepository.refreshOne(newApp)
        refreshInstalledStatus()
        auditLogRepository.record("store", appId, "Added discovered GitHub app", "${discovered.owner}/${discovered.repo}")
        emit("Added ${discovered.repo} to DarrenHub.")
    }

    fun importLocalApkFile(tempFile: File, fileName: String, preferredAppId: String? = null) = viewModelScope.launch {
        try {
            val archive = packageInspector.inspectApkArchive(tempFile)
            if (archive == null) {
                emit("Selected file is not a valid Android APK.")
                return@launch
            }
            val allApps = appRegistry.getApps()
            val matchedApp = allApps.firstOrNull { it.matchesPackage(archive.packageName) }
                ?: preferredAppId?.let { id -> allApps.firstOrNull { it.id == id } }
                ?: run {
                    val slug = StoreFilter.slugifyRepo(archive.packageName.substringAfterLast('.'))
                    val newId = "local_$slug"
                    val isWear = fileName.contains("watch", true) || archive.packageName.contains("watch", true)
                    val custom = LensAppDescriptor(
                        id = newId,
                        displayName = fileName.removeSuffix(".apk").take(28),
                        packageName = archive.packageName,
                        platform = if (isWear) AppPlatform.WEAR_OS else AppPlatform.ANDROID,
                        githubOwner = "",
                        githubRepo = "",
                        backupFormat = BackupFormatKind.NONE,
                        accentHex = if (isWear) 0xFF4A90B8L else 0xFF536B61L,
                        subtitle = "Imported local APK (${archive.packageName})",
                        category = if (isWear) AppCategory.WATCH_FACES else AppCategory.CUSTOM,
                        isBuiltIn = false,
                        enabled = true
                    )
                    appRegistry.upsertCustomApp(custom)
                    custom
                }
            val stored = releaseRepository.importLocalApk(matchedApp.id, tempFile, fileName).getOrThrow()
            refreshInstalledStatus()
            auditLogRepository.record("store", matchedApp.id, "Imported local APK", "$fileName (${archive.packageName})")
            if (matchedApp.platform == AppPlatform.WEAR_OS) {
                val stagedPath = vaultRepository.stageWearApkToVault(stored, matchedApp.id).getOrDefault(stored.absolutePath)
                emit("Cached ${matchedApp.displayName} APK (${archive.versionName ?: "?"}) → ready to push to Watch8 ($stagedPath)")
            } else {
                lastDownloadedApk = Triple(matchedApp, stored, stored.name)
                apkInstaller.installVerifiedApk(matchedApp, stored, stored.name)
            }
        } catch (e: Exception) {
            emit(e.message ?: "Failed to import APK.")
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    fun saveGitHubPat(token: String) = viewModelScope.launch { settingsRepository.saveGitHubPat(token); emit("GitHub PAT encrypted in Android Keystore.") }
    fun clearGitHubPat() = viewModelScope.launch { settingsRepository.clearGitHubPat(); emit("GitHub PAT removed.") }

    fun updateAppRepo(appId: String, owner: String, repo: String) = viewModelScope.launch {
        appRegistry.updateAppRepo(appId, owner, repo)
        emit("Updated repository link.")
    }

    fun updateAppChannelAndFilter(appId: String, channel: ReleaseChannel, regex: String) = viewModelScope.launch {
        appRegistry.updateAppChannelAndFilter(appId, channel, regex)
        emit("Saved channel & asset filter.")
    }

    fun addCustomApp(displayName: String, packageName: String, owner: String, repo: String, platform: AppPlatform) =
        viewModelScope.launch {
            val cleanName = displayName.trim()
            val cleanPkg = packageName.trim()
            if (cleanName.isEmpty() || cleanPkg.isEmpty()) { emit("App name and package ID are required."); return@launch }
            val slug = cleanName.lowercase(Locale.ROOT).replace(Regex("""[^a-z0-9]+"""), "_").trim('_').ifBlank { "custom_app" }
            appRegistry.upsertCustomApp(
                LensAppDescriptor(
                    id = "custom_${slug}_${System.currentTimeMillis() % 10000}",
                    displayName = cleanName,
                    packageName = cleanPkg,
                    platform = platform,
                    githubOwner = owner.trim(),
                    githubRepo = repo.trim(),
                    backupFormat = BackupFormatKind.NONE,
                    accentHex = 0xFF536B61L,
                    subtitle = if (platform == AppPlatform.WEAR_OS) "Custom Wear OS app" else "Custom Android app",
                    isBuiltIn = false,
                    enabled = true
                )
            )
            refreshInstalledStatus()
            emit("Added $cleanName to suite.")
        }

    fun deleteCustomApp(appId: String) = viewModelScope.launch {
        appRegistry.deleteCustomApp(appId)
        refreshInstalledStatus()
        emit("Removed custom app.")
    }

    fun emit(message: String) { viewModelScope.launch { _events.emit(message) } }

    fun refreshSummaryPulses() {
        val apps = uiState.value.suiteItems.filter { it.installed.isInstalled && it.descriptor.id != "lenshub" }.map { it.descriptor }
        var sent = 0
        for (app in apps) if (bridgeDispatcher.requestSummaryPulse(app)) sent++
        emit(if (sent == 0) "No LensBridge-enabled apps installed yet." else "Requested live summary pulses from $sent app${if (sent == 1) "" else "s"}.")
    }

    fun backupEntireSuite() = viewModelScope.launch {
        val state = uiState.value
        if (state.settings.vaultTreeUri.isNullOrBlank()) { emit("Select a LensVault folder first."); return@launch }
        val targets = state.suiteItems.filter { it.descriptor.hasBackupSupport && it.installed.isInstalled }.map { it.descriptor }
        if (targets.isEmpty()) { emit("No installed stateful *Lens apps found."); return@launch }
        suiteBridgeRepository.clearBackupProgress()
        var triggered = 0
        for (app in targets) {
            if (app.candidatePackageNames.none { bridgeDispatcher.isBridgeCapable(it, LensBridgeProtocol.ACTION_EXPORT_BACKUP) }) continue
            vaultRepository.createBackupTargetUri(app).onSuccess { targetUri ->
                val reqId = "${app.id}_${System.currentTimeMillis()}"
                suiteBridgeRepository.recordBackupTriggered(app)
                if (bridgeDispatcher.triggerBackupExport(app, targetUri, reqId)) triggered++
                else suiteBridgeRepository.recordBackupResult(app.id, false, "Bridge dispatch failed", 0L)
            }.onFailure { err ->
                suiteBridgeRepository.recordBackupResult(app.id, false, err.message ?: "Could not create backup file", 0L)
            }
        }
        if (triggered == 0) emit("No installed apps support LensBridge 1-tap backup yet.")
        else {
            auditLogRepository.record("vault", action = "Triggered 1-tap suite backup", detail = "$triggered app(s)")
            emit("Triggered backup export on $triggered app${if (triggered == 1) "" else "s"}.")
        }
    }

    fun clearSuiteBackupProgress() = suiteBridgeRepository.clearBackupProgress()

    fun trySendStructuredExpenseToMoneyLens(expense: BridgedExpense): Boolean {
        val jsonPayload = ExpenseParser.toMoneyLensExportJson(listOf(expense))
        val sent = bridgeDispatcher.sendStructuredExpense(BuiltInSuite.MONEYLENS_PACKAGE, jsonPayload)
        if (sent) {
            markExpensesSent(listOf(expense.id))
            viewModelScope.launch { auditLogRepository.record("bridge", "moneylens", "Direct expense import", expense.title) }
            emit("Imported directly into MoneyLens Inbox via LensBridge.")
        }
        return sent
    }

    private data class BaseData(
        val apps: List<LensAppDescriptor>,
        val releases: Map<String, ReleaseInfo>,
        val artifacts: List<BackupArtifact>,
        val restoreSteps: List<RestoreStep>,
        val expenses: List<BridgedExpense>
    )
    private data class StatusData(
        val settings: AppSettings,
        val installState: InstallProgressState,
        val isRefreshing: Boolean,
        val isScanning: Boolean
    )
    private data class BridgeData(
        val summaries: Map<String, SuiteSummary>,
        val backupProgress: Map<String, SuiteBackupProgress>,
        val alerts: List<SuiteAlert>,
        val auditEvents: List<AuditEvent>,
        val bundleBusy: Boolean
    )
    private data class ExtrasData(
        val cacheMap: Map<String, List<CachedApkInfo>>,
        val storageBuckets: List<VaultStorageBucket>,
        val lanSyncState: LanSyncState,
        val historyState: Triple<String?, List<ReleaseInfo>, Boolean>,
        val discoveredApps: List<DiscoveredGitHubApp>,
        val isDiscoveringApps: Boolean
    )
    private data class V4Data(
        val pkgSnapshot: PackageSnapshot,
        val updateQueue: List<UpdateQueueItem>,
        val shizukuStatus: ShizukuAvailability,
        val watchProgress: WatchInstallProgress,
        val recoveryKey: String?,
        val backupDiff: BackupDiffReport?
    )
    private data class V6Data(
        val drivers: List<DriverReleaseItem>,
        val savedDrivers: List<SavedDriverRecord>,
        val isRefreshingDrivers: Boolean,
        val downloadJobs: List<DownloadJobState>
    )
}
