package com.lenshub.ui.state

import com.lenshub.domain.logic.CatalogCodec
import com.lenshub.domain.logic.DriverAssetSelector
import com.lenshub.domain.model.DriverReleaseItem
import com.lenshub.domain.model.ReleaseSourceType
import com.lenshub.domain.repository.AppRegistryRepository
import com.lenshub.domain.repository.AuditLogRepository
import com.lenshub.domain.repository.DownloadStateRepository
import com.lenshub.domain.repository.DriverSourceClient
import com.lenshub.domain.repository.SavedDriverRepository
import com.lenshub.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cohesive v6 delegate encapsulating multi-source editing, TOFU cert pinning,
 * Adreno/Turnip driver tracking, resumable download controls, and catalog export/import.
 */
@Singleton
class HubStoreDelegate @Inject constructor(
    private val appRegistry: AppRegistryRepository,
    private val driverSourceClient: DriverSourceClient,
    private val savedDriverRepository: SavedDriverRepository,
    private val downloadStateRepository: DownloadStateRepository,
    private val settingsRepository: SettingsRepository,
    private val auditLogRepository: AuditLogRepository
) {
    private val _drivers = MutableStateFlow<List<DriverReleaseItem>>(emptyList())
    val drivers = _drivers.asStateFlow()

    private val _isRefreshingDrivers = MutableStateFlow(false)
    val isRefreshingDrivers = _isRefreshingDrivers.asStateFlow()

    val savedDrivers = savedDriverRepository.observeSavedDrivers()
    val downloadJobs = downloadStateRepository.observeJobs()

    suspend fun toggleFavorite(appId: String, favorite: Boolean) {
        appRegistry.setFavorite(appId, favorite)
    }

    suspend fun pinCert(appId: String, sha256: String, onEvent: (String) -> Unit) {
        appRegistry.setPinnedCertSha256(appId, sha256)
        auditLogRepository.record(
            "security",
            appId,
            if (sha256.isBlank()) "Unpinned cert" else "Pinned cert (TOFU)",
            sha256.take(16)
        )
        onEvent(if (sha256.isBlank()) "Certificate pin removed." else "Pinned signing certificate (TOFU).")
    }

    suspend fun updateSource(
        appId: String,
        displayName: String,
        sourceType: ReleaseSourceType,
        sourceHost: String,
        owner: String,
        repo: String,
        fallbackGithubRepo: String,
        assetFilterRegex: String,
        onEvent: (String) -> Unit
    ) {
        appRegistry.updateAppSource(
            appId = appId,
            displayName = displayName,
            sourceType = sourceType,
            sourceHost = sourceHost,
            owner = owner,
            repo = repo,
            fallbackGithubRepo = fallbackGithubRepo,
            assetFilterRegex = assetFilterRegex
        )
        auditLogRepository.record("store", appId, "Updated release source", "${sourceType.label} $owner/$repo")
        onEvent("Saved source for $displayName.")
    }

    suspend fun refreshDrivers(onEvent: (String) -> Unit) {
        val settings = settingsRepository.currentSettings()
        if (settings.offlineOnlyMode) {
            onEvent("Offline-only mode is enabled in Settings.")
            return
        }
        _isRefreshingDrivers.value = true
        val res = driverSourceClient.fetchLatestDrivers(DriverAssetSelector.defaultSources)
        _isRefreshingDrivers.value = false
        res.onSuccess { list ->
            _drivers.value = list
            onEvent("Loaded ${list.size} driver package${if (list.size == 1) "" else "s"}.")
        }.onFailure { err ->
            onEvent(err.message ?: "Driver check failed.")
        }
    }

    suspend fun downloadDriver(item: DriverReleaseItem, onEvent: (String) -> Unit) {
        val treeUri = settingsRepository.currentSettings().driversTreeUri
        if (treeUri.isNullOrBlank()) {
            onEvent("Link a Drivers folder first.")
            return
        }
        onEvent("Downloading ${item.assetName}…")
        driverSourceClient.downloadDriverToUri(item, treeUri)
            .onSuccess { rec ->
                savedDriverRepository.recordSavedDriver(rec)
                auditLogRepository.record("drivers", item.sourceId, "Saved GPU driver", "${rec.fileName} (${rec.sha256.take(12)})")
                onEvent("Saved ${rec.fileName} (SHA-256 verified).")
            }
            .onFailure { err ->
                onEvent(err.message ?: "Driver download failed.")
            }
    }

    fun pauseDownload(appId: String) = downloadStateRepository.pauseDownload(appId)
    fun cancelDownload(appId: String) = downloadStateRepository.cancelDownload(appId)

    suspend fun exportCatalogJson(): String = CatalogCodec.export(appRegistry.getApps())

    suspend fun importCatalogJson(raw: String, onEvent: (String) -> Unit) {
        runCatching {
            val apps = CatalogCodec.import(raw)
            apps.forEach { appRegistry.upsertCustomApp(it) }
            auditLogRepository.record("store", action = "Imported catalog JSON", detail = "${apps.size} app(s)")
            onEvent("Imported ${apps.size} app${if (apps.size == 1) "" else "s"} from catalog.")
        }.onFailure { err ->
            onEvent(err.message ?: "Invalid catalog JSON.")
        }
    }
}
