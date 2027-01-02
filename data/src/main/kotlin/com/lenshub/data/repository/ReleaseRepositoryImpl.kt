package com.lenshub.data.repository

import android.content.Context
import com.lenshub.data.db.CachedReleaseDao
import com.lenshub.data.db.CachedReleaseEntity
import com.lenshub.data.network.DownloadCancelledException
import com.lenshub.data.network.DownloadPausedException
import com.lenshub.data.network.FetchReleaseOutcome
import com.lenshub.data.network.GitHubReleaseClient
import com.lenshub.data.network.MultiSourceReleaseClient
import com.lenshub.data.network.ResumableDownloader
import com.lenshub.domain.model.CachedApkInfo
import com.lenshub.domain.model.DiscoveredGitHubApp
import com.lenshub.domain.model.DownloadJobState
import com.lenshub.domain.model.DownloadJobStatus
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseChannel
import com.lenshub.domain.model.ReleaseInfo
import com.lenshub.domain.repository.ReleaseRepository
import com.lenshub.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReleaseRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: CachedReleaseDao,
    private val client: GitHubReleaseClient,
    private val multiSourceClient: MultiSourceReleaseClient,
    private val downloadCoordinator: DownloadStateCoordinator,
    private val settingsRepository: SettingsRepository
) : ReleaseRepository {

    private val json = Json { ignoreUnknownKeys = true }
    private val apkCacheRoot = File(context.filesDir, "apk_cache").apply { mkdirs() }
    private val concurrencyLimit = Semaphore(4)
    private val resumableDownloader = ResumableDownloader()

    override fun observeReleases(): Flow<Map<String, ReleaseInfo>> =
        dao.observeAll().map { rows ->
            rows.mapNotNull { row ->
                runCatching {
                    row.appId to json.decodeFromString<ReleaseInfo>(row.payloadJson).copy(etag = row.etag)
                }.getOrNull()
            }.toMap()
        }

    override suspend fun refreshAll(apps: List<LensAppDescriptor>): Result<Int> {
        val settings = settingsRepository.currentSettings()
        if (settings.offlineOnlyMode) {
            return Result.failure(IllegalStateException("Offline-only mode is enabled in Settings."))
        }
        val pat = settingsRepository.getGitHubPat()
        val updatedCount = AtomicInteger(0)
        val lastError = AtomicReference<Throwable?>(null)

        val targets = apps.filter { it.enabled && it.hasRemoteSource }
        coroutineScope {
            targets.map { app ->
                async(Dispatchers.IO) {
                    concurrencyLimit.withPermit {
                        val res = runCatching {
                            val existing = dao.getByAppId(app.id)
                            val allowPre = settings.includePrereleases || app.channel == ReleaseChannel.PRERELEASE
                            when (
                                val outcome = multiSourceClient.fetchLatest(
                                    app = app,
                                    includePrereleases = allowPre,
                                    pat = pat,
                                    previousEtag = existing?.etag
                                )
                            ) {
                                is FetchReleaseOutcome.Updated -> {
                                    dao.upsert(
                                        CachedReleaseEntity(
                                            appId = app.id,
                                            payloadJson = json.encodeToString(outcome.info),
                                            fetchedAtMs = outcome.info.fetchedAtMs,
                                            etag = outcome.etag,
                                            historyJson = existing?.historyJson ?: "[]"
                                        )
                                    )
                                    updatedCount.incrementAndGet()
                                }
                                FetchReleaseOutcome.NotModified -> {
                                    if (existing != null) {
                                        dao.upsert(existing.copy(fetchedAtMs = System.currentTimeMillis()))
                                    }
                                    updatedCount.incrementAndGet()
                                }
                                FetchReleaseOutcome.NotFound -> Unit
                            }
                        }
                        res.exceptionOrNull()?.let { lastError.set(it) }
                    }
                }
            }.awaitAll()
        }

        settingsRepository.setLastReleaseCheckMs(System.currentTimeMillis())
        val count = updatedCount.get()
        val err = lastError.get()
        return if (count > 0 || err == null) {
            Result.success(count)
        } else {
            Result.failure(err)
        }
    }

    override suspend fun refreshOne(app: LensAppDescriptor): Result<ReleaseInfo?> {
        val settings = settingsRepository.currentSettings()
        if (settings.offlineOnlyMode) {
            return Result.failure(IllegalStateException("Offline-only mode is enabled in Settings."))
        }
        if (!app.hasRemoteSource) return Result.success(null)
        val pat = settingsRepository.getGitHubPat()
        return runCatching {
            val existing = dao.getByAppId(app.id)
            val allowPre = settings.includePrereleases || app.channel == ReleaseChannel.PRERELEASE
            val result = when (
                val outcome = multiSourceClient.fetchLatest(
                    app = app,
                    includePrereleases = allowPre,
                    pat = pat,
                    previousEtag = existing?.etag
                )
            ) {
                is FetchReleaseOutcome.Updated -> {
                    dao.upsert(
                        CachedReleaseEntity(
                            appId = app.id,
                            payloadJson = json.encodeToString(outcome.info),
                            fetchedAtMs = outcome.info.fetchedAtMs,
                            etag = outcome.etag,
                            historyJson = existing?.historyJson ?: "[]"
                        )
                    )
                    outcome.info
                }
                FetchReleaseOutcome.NotModified -> {
                    existing?.let {
                        json.decodeFromString<ReleaseInfo>(it.payloadJson).copy(etag = it.etag)
                    }
                }
                FetchReleaseOutcome.NotFound -> null
            }
            settingsRepository.setLastReleaseCheckMs(System.currentTimeMillis())
            result
        }
    }

    override suspend fun fetchReleaseHistory(app: LensAppDescriptor, limit: Int): Result<List<ReleaseInfo>> {
        val settings = settingsRepository.currentSettings()
        if (settings.offlineOnlyMode) {
            val cached = dao.getByAppId(app.id)?.historyJson
            val list = cached?.let {
                runCatching { json.decodeFromString<List<ReleaseInfo>>(it) }.getOrNull()
            }.orEmpty()
            return if (list.isNotEmpty()) {
                Result.success(list)
            } else {
                Result.failure(IllegalStateException("Offline-only mode is enabled in Settings."))
            }
        }
        val pat = settingsRepository.getGitHubPat()
        return runCatching {
            val history = multiSourceClient.fetchHistory(app, limit, pat)
            dao.getByAppId(app.id)?.let { existing ->
                dao.upsert(existing.copy(historyJson = json.encodeToString(history)))
            }
            history
        }
    }

    override suspend fun downloadAsset(
        app: LensAppDescriptor,
        asset: ReleaseAsset,
        expectedSha256: String?,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Result<File> {
        val settings = settingsRepository.currentSettings()
        if (settings.offlineOnlyMode) {
            return Result.failure(IllegalStateException("Offline-only mode is enabled in Settings."))
        }
        val pat = settingsRepository.getGitHubPat()
        val useApiUrl = !pat.isNullOrBlank() && asset.apiAssetUrl.isNotBlank()
        val startUrl = if (useApiUrl) asset.apiAssetUrl else asset.downloadUrl
        val accept = if (useApiUrl) "application/octet-stream" else "*/*"
        val jobId = "dl_${app.id}"
        downloadCoordinator.clearSignals(app.id)
        return withContext(Dispatchers.IO) {
            runCatching {
                resumableDownloader.pruneOrphanedParts(apkCacheRoot)
                val appDir = File(apkCacheRoot, sanitizeSegment(app.id)).apply { mkdirs() }
                val destFile = File(appDir, sanitizeSegment(asset.name))
                downloadCoordinator.upsertJob(
                    DownloadJobState(
                        id = jobId,
                        appId = app.id,
                        fileName = asset.name,
                        url = startUrl,
                        totalBytes = asset.sizeBytes,
                        status = DownloadJobStatus.DOWNLOADING,
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
                try {
                    resumableDownloader.download(
                        urlStr = startUrl,
                        destFile = destFile,
                        accept = accept,
                        pat = pat,
                        expectedSha256 = expectedSha256,
                        isPaused = { downloadCoordinator.isPaused(app.id) },
                        isCancelled = { downloadCoordinator.isCancelled(app.id) },
                        onProgress = { read, total, speed ->
                            onProgress(read, total)
                            kotlinx.coroutines.runBlocking {
                                downloadCoordinator.upsertJob(
                                    DownloadJobState(
                                        id = jobId,
                                        appId = app.id,
                                        fileName = asset.name,
                                        url = startUrl,
                                        bytesRead = read,
                                        totalBytes = total,
                                        speedBytesPerSec = speed,
                                        status = DownloadJobStatus.DOWNLOADING,
                                        updatedAtMs = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    )
                    downloadCoordinator.upsertJob(
                        DownloadJobState(
                            id = jobId,
                            appId = app.id,
                            fileName = asset.name,
                            url = startUrl,
                            bytesRead = destFile.length(),
                            totalBytes = destFile.length(),
                            status = DownloadJobStatus.COMPLETED,
                            updatedAtMs = System.currentTimeMillis()
                        )
                    )
                    pruneApkCache(app.id, keepCount = 2)
                    destFile
                } catch (p: DownloadPausedException) {
                    val partial = File(destFile.parentFile, "${destFile.name}.part").length()
                    downloadCoordinator.upsertJob(
                        DownloadJobState(jobId, app.id, asset.name, startUrl, partial, asset.sizeBytes, 0L, DownloadJobStatus.PAUSED, "Paused — tap Resume", System.currentTimeMillis())
                    )
                    throw p
                } catch (c: DownloadCancelledException) {
                    downloadCoordinator.deleteJob(jobId)
                    throw c
                } catch (e: Exception) {
                    downloadCoordinator.upsertJob(
                        DownloadJobState(jobId, app.id, asset.name, startUrl, 0L, asset.sizeBytes, 0L, DownloadJobStatus.FAILED, e.message.orEmpty(), System.currentTimeMillis())
                    )
                    throw e
                }
            }
        }
    }

    override suspend fun listCachedApks(appId: String?): List<CachedApkInfo> =
        withContext(Dispatchers.IO) {
            val targetDirs = if (appId != null) {
                listOf(File(apkCacheRoot, sanitizeSegment(appId)))
            } else {
                apkCacheRoot.listFiles()?.filter { it.isDirectory } ?: emptyList()
            }
            targetDirs.flatMap { dir ->
                val id = dir.name
                dir.listFiles()
                    ?.filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }
                    ?.sortedByDescending { it.lastModified() }
                    ?.map { f ->
                        CachedApkInfo(
                            appId = id,
                            fileName = f.name,
                            absolutePath = f.absolutePath,
                            sizeBytes = f.length(),
                            savedAtMs = f.lastModified(),
                            versionLabel = f.nameWithoutExtension
                        )
                    } ?: emptyList()
            }.sortedByDescending { it.savedAtMs }
        }

    override suspend fun pruneApkCache(appId: String, keepCount: Int) {
        withContext(Dispatchers.IO) {
            val dir = File(apkCacheRoot, sanitizeSegment(appId))
            if (!dir.isDirectory) return@withContext
            val apks = dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }
                ?.sortedByDescending { it.lastModified() }
                ?: return@withContext
            apks.drop(keepCount).forEach { it.delete() }
        }
    }

    override suspend fun deleteCachedApk(absolutePath: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val rootPath = apkCacheRoot.canonicalPath + File.separator
                val target = File(absolutePath).canonicalFile
                if (!target.path.startsWith(rootPath) || !target.isFile) {
                    false
                } else {
                    target.delete()
                }
            }.getOrDefault(false)
        }

    override suspend fun clearAllApkCache(): Int = withContext(Dispatchers.IO) {
        var removed = 0
        apkCacheRoot.walkBottomUp().forEach { f ->
            if (f.isFile && f.name.endsWith(".apk", ignoreCase = true)) {
                if (f.delete()) removed++
            }
        }
        removed
    }

    override suspend fun importLocalApk(appId: String, sourceFile: File, fileName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val appDir = File(apkCacheRoot, sanitizeSegment(appId)).apply { mkdirs() }
                val dest = File(appDir, sanitizeSegment(fileName))
                sourceFile.copyTo(dest, overwrite = true)
                pruneApkCache(appId, keepCount = 2)
                dest
            }
        }

    override suspend fun discoverGitHubApps(
        owner: String,
        existingApps: List<LensAppDescriptor>
    ): Result<List<DiscoveredGitHubApp>> {
        val settings = settingsRepository.currentSettings()
        if (settings.offlineOnlyMode) {
            return Result.failure(IllegalStateException("Offline-only mode is enabled in Settings."))
        }
        val pat = settingsRepository.getGitHubPat()
        return runCatching {
            client.discoverReposWithApks(owner, existingApps, pat)
        }
    }

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("""[^A-Za-z0-9._\-]"""), "_").take(120).ifBlank { "asset.apk" }
}
