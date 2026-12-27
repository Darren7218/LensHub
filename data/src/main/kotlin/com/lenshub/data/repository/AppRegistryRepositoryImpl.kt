package com.lenshub.data.repository

import com.lenshub.data.db.AppOverrideDao
import com.lenshub.data.db.AppOverrideEntity
import com.lenshub.domain.model.AppCategory
import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.ReleaseChannel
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

    private fun mergeSuite(overrides: List<AppOverrideEntity>): List<LensAppDescriptor> {
        val overrideMap = overrides.associateBy { it.id }
        val builtIns = BuiltInSuite.apps.map { base ->
            val ov = overrideMap[base.id]
            if (ov != null) {
                base.copy(
                    githubOwner = ov.githubOwner,
                    githubRepo = ov.githubRepo,
                    enabled = ov.enabled,
                    channel = runCatching { ReleaseChannel.valueOf(ov.channel) }.getOrDefault(ReleaseChannel.STABLE),
                    assetFilterRegex = ov.assetFilterRegex,
                    category = base.category,
                    altPackageNames = base.altPackageNames,
                    localApkHint = base.localApkHint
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
        localApkHint = localApkHint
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
        localApkHint = localApkHint
    )
}
