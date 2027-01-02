package com.lenshub.data.repository

import com.lenshub.data.db.AppOverrideDao
import com.lenshub.data.db.AppOverrideEntity
import com.lenshub.domain.model.AppCategory
import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.ReleaseChannel
import com.lenshub.domain.model.ReleaseSourceType
import com.lenshub.domain.repository.AppRegistryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppRegistryRepositoryImpl @Inject constructor(
    private val dao: AppOverrideDao
) : AppRegistryRepository {

    override fun observeApps(): Flow<List<LensAppDescriptor>> =
        dao.observeAll().map { overrides -> mergeSuite(overrides) }

    override suspend fun getApps(): List<LensAppDescriptor> =
        mergeSuite(dao.getAll())

    override suspend fun upsertCustomApp(app: LensAppDescriptor) {
        dao.upsert(app.toEntity(isBuiltIn = BuiltInSuite.byId(app.id) != null))
    }

    override suspend fun deleteCustomApp(appId: String) {
        dao.deleteCustom(appId)
    }

    override suspend fun updateAppRepo(appId: String, owner: String, repo: String) {
        val current = dao.getById(appId)?.toDomain()
            ?: BuiltInSuite.byId(appId)
            ?: return
        val updated = current.copy(githubOwner = owner.trim(), githubRepo = repo.trim())
        dao.upsert(updated.toEntity(isBuiltIn = BuiltInSuite.byId(appId) != null))
    }

    override suspend fun updateAppChannelAndFilter(appId: String, channel: ReleaseChannel, assetFilterRegex: String) {
        val current = dao.getById(appId)?.toDomain()
            ?: BuiltInSuite.byId(appId)
            ?: return
        val updated = current.copy(channel = channel, assetFilterRegex = assetFilterRegex.trim())
        dao.upsert(updated.toEntity(isBuiltIn = BuiltInSuite.byId(appId) != null))
    }

    override suspend fun updateAppSource(
        appId: String,
        displayName: String,
        sourceType: ReleaseSourceType,
        sourceHost: String,
        owner: String,
        repo: String,
        fallbackGithubRepo: String,
        assetFilterRegex: String
    ) {
        val current = dao.getById(appId)?.toDomain()
            ?: BuiltInSuite.byId(appId)
            ?: return
        val updated = current.copy(
            displayName = displayName.trim().ifBlank { current.displayName },
            sourceType = sourceType,
            sourceHost = sourceHost.trim().ifBlank { "gitlab.com" },
            githubOwner = owner.trim(),
            githubRepo = repo.trim(),
            fallbackGithubRepo = fallbackGithubRepo.trim(),
            assetFilterRegex = assetFilterRegex.trim()
        )
        dao.upsert(updated.toEntity(isBuiltIn = BuiltInSuite.byId(appId) != null))
    }

    override suspend fun setFavorite(appId: String, favorite: Boolean) {
        val current = resolveCurrent(appId) ?: return
        dao.upsert(current.copy(isFavorite = favorite).toEntity(isBuiltIn = BuiltInSuite.byId(appId) != null))
    }

    override suspend fun setPinnedCertSha256(appId: String, sha256: String) {
        val current = resolveCurrent(appId) ?: return
        dao.upsert(current.copy(pinnedCertSha256 = sha256.trim().lowercase()).toEntity(isBuiltIn = BuiltInSuite.byId(appId) != null))
    }

    override suspend fun setArchiveBeforeUpdate(appId: String, archive: Boolean) {
        val current = resolveCurrent(appId) ?: return
        dao.upsert(current.copy(archiveBeforeUpdate = archive).toEntity(isBuiltIn = BuiltInSuite.byId(appId) != null))
    }

    override suspend fun recordWatchPush(appId: String, versionName: String, pushedAtMs: Long) {
        val current = resolveCurrent(appId) ?: return
        dao.upsert(
            current.copy(lastPushedVersion = versionName, lastPushedAtMs = pushedAtMs)
                .toEntity(isBuiltIn = BuiltInSuite.byId(appId) != null)
        )
    }

    private suspend fun resolveCurrent(appId: String): LensAppDescriptor? =
        dao.getById(appId)?.toDomain() ?: BuiltInSuite.byId(appId)

    private fun mergeSuite(overrides: List<AppOverrideEntity>): List<LensAppDescriptor> {
        val overrideMap = overrides.associateBy { it.id }
        val builtIns = BuiltInSuite.apps.map { base ->
            val ov = overrideMap[base.id]
            if (ov != null) {
                base.copy(
                    displayName = ov.displayName.ifBlank { base.displayName },
                    githubOwner = ov.githubOwner,
                    githubRepo = ov.githubRepo,
                    enabled = ov.enabled,
                    channel = runCatching { ReleaseChannel.valueOf(ov.channel) }.getOrDefault(ReleaseChannel.STABLE),
                    assetFilterRegex = ov.assetFilterRegex,
                    category = base.category,
                    altPackageNames = base.altPackageNames,
                    localApkHint = base.localApkHint,
                    sourceType = runCatching { ReleaseSourceType.valueOf(ov.sourceType) }.getOrDefault(base.sourceType),
                    sourceHost = ov.sourceHost.ifBlank { base.sourceHost },
                    fallbackGithubRepo = ov.fallbackGithubRepo.ifBlank { base.fallbackGithubRepo },
                    pinnedCertSha256 = ov.pinnedCertSha256,
                    isFavorite = ov.isFavorite,
                    archiveBeforeUpdate = ov.archiveBeforeUpdate,
                    lastPushedVersion = ov.lastPushedVersion,
                    lastPushedAtMs = ov.lastPushedAtMs
                )
            } else {
                base
            }
        }
        val customs = overrides
            .filter { !it.isBuiltIn && BuiltInSuite.byId(it.id) == null }
            .map { it.toDomain() }
        return builtIns + customs
    }

    private fun AppOverrideEntity.toDomain(): LensAppDescriptor = LensAppDescriptor(
        id = id,
        displayName = displayName,
        packageName = packageName,
        platform = runCatching { AppPlatform.valueOf(platform) }.getOrDefault(AppPlatform.ANDROID),
        githubOwner = githubOwner,
        githubRepo = githubRepo,
        backupFormat = runCatching { BackupFormatKind.valueOf(backupFormat) }.getOrDefault(BackupFormatKind.NONE),
        accentHex = accentHex,
        subtitle = subtitle,
        supportsExpenseExport = supportsExpenseExport,
        supportsExpenseImport = supportsExpenseImport,
        isBuiltIn = isBuiltIn,
        enabled = enabled,
        channel = runCatching { ReleaseChannel.valueOf(channel) }.getOrDefault(ReleaseChannel.STABLE),
        assetFilterRegex = assetFilterRegex,
        category = runCatching { AppCategory.valueOf(category) }.getOrDefault(AppCategory.CUSTOM),
        altPackageNames = altPackageNamesCsv.split(',').map { it.trim() }.filter { it.isNotBlank() },
        localApkHint = localApkHint,
        sourceType = runCatching { ReleaseSourceType.valueOf(sourceType) }.getOrDefault(ReleaseSourceType.GITHUB_RELEASE),
        sourceHost = sourceHost.ifBlank { "gitlab.com" },
        fallbackGithubRepo = fallbackGithubRepo,
        pinnedCertSha256 = pinnedCertSha256,
        isFavorite = isFavorite,
        archiveBeforeUpdate = archiveBeforeUpdate,
        lastPushedVersion = lastPushedVersion,
        lastPushedAtMs = lastPushedAtMs
    )

    private fun LensAppDescriptor.toEntity(isBuiltIn: Boolean): AppOverrideEntity = AppOverrideEntity(
        id = id,
        displayName = displayName,
        packageName = packageName,
        platform = platform.name,
        githubOwner = githubOwner,
        githubRepo = githubRepo,
        backupFormat = backupFormat.name,
        accentHex = accentHex,
        subtitle = subtitle,
        supportsExpenseExport = supportsExpenseExport,
        supportsExpenseImport = supportsExpenseImport,
        isBuiltIn = isBuiltIn,
        enabled = enabled,
        channel = channel.name,
        assetFilterRegex = assetFilterRegex,
        category = category.name,
        altPackageNamesCsv = altPackageNames.joinToString(","),
        localApkHint = localApkHint,
        sourceType = sourceType.name,
        sourceHost = sourceHost,
        fallbackGithubRepo = fallbackGithubRepo,
        pinnedCertSha256 = pinnedCertSha256,
        isFavorite = isFavorite,
        archiveBeforeUpdate = archiveBeforeUpdate,
        lastPushedVersion = lastPushedVersion,
        lastPushedAtMs = lastPushedAtMs
    )
}
