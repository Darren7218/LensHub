package com.lenshub.data.repository

import com.lenshub.data.db.UpdateQueueDao
import com.lenshub.data.db.UpdateQueueEntity
import com.lenshub.data.db.WidgetConfigDao
import com.lenshub.data.db.WidgetConfigEntity
import com.lenshub.domain.model.BackupExportAck
import com.lenshub.domain.model.UpdateQueueItem
import com.lenshub.domain.model.UpdateQueueStatus
import com.lenshub.domain.model.WidgetConfig
import com.lenshub.domain.model.WidgetThemePreset
import com.lenshub.domain.repository.BackupExportTracker
import com.lenshub.domain.repository.UpdateQueueRepository
import com.lenshub.domain.repository.WidgetConfigRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Correlates async `EXPORT_BACKUP` broadcast requests with their `BACKUP_RESULT` replies
 * by `requestId`, replacing blind fixed delays in `SuiteAutoBackupWorker`.
 */
@Singleton
class BackupExportCoordinator @Inject constructor() : BackupExportTracker {

    private val waiters = ConcurrentHashMap<String, CompletableDeferred<BackupExportAck>>()

    override fun register(requestId: String, appId: String) {
        waiters[requestId] = CompletableDeferred()
    }

    override fun complete(ack: BackupExportAck) {
        // Keep the entry until awaitResult consumes and removes it so fast replies
        // arriving before awaitResult() starts are never lost as false timeouts.
        waiters[ack.requestId]?.complete(ack)
    }

    override suspend fun awaitResult(requestId: String, timeoutMs: Long): BackupExportAck? {
        val deferred = waiters[requestId] ?: return null
        return try {
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            waiters.remove(requestId)
        }
    }

    override fun cancel(requestId: String) {
        waiters.remove(requestId)?.cancel()
    }
}

@Singleton
class WidgetConfigRepositoryImpl @Inject constructor(
    private val dao: WidgetConfigDao
) : WidgetConfigRepository {

    override fun observeAll(): Flow<List<WidgetConfig>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(appWidgetId: Int): WidgetConfig? =
        dao.get(appWidgetId)?.toDomain()

    override suspend fun save(config: WidgetConfig) {
        dao.upsert(
            WidgetConfigEntity(
                appWidgetId = config.appWidgetId,
                slot1AppId = config.slot1AppId,
                slot2AppId = config.slot2AppId,
                slot3AppId = config.slot3AppId,
                slot4AppId = config.slot4AppId,
                themePreset = config.themePreset.name,
                hideSensitive = config.hideSensitive
            )
        )
    }

    override suspend fun delete(appWidgetId: Int) = dao.delete(appWidgetId)

    private fun WidgetConfigEntity.toDomain() = WidgetConfig(
        appWidgetId = appWidgetId,
        slot1AppId = slot1AppId,
        slot2AppId = slot2AppId,
        slot3AppId = slot3AppId,
        slot4AppId = slot4AppId,
        themePreset = runCatching { WidgetThemePreset.valueOf(themePreset) }.getOrDefault(WidgetThemePreset.SYSTEM),
        hideSensitive = hideSensitive
    )
}

@Singleton
class UpdateQueueRepositoryImpl @Inject constructor(
    private val dao: UpdateQueueDao
) : UpdateQueueRepository {

    override fun observeQueue(): Flow<List<UpdateQueueItem>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun getQueue(): List<UpdateQueueItem> =
        dao.getAll().map { it.toDomain() }

    override suspend fun replaceQueue(items: List<UpdateQueueItem>) {
        dao.replaceAll(items.map { it.toEntity() })
    }

    override suspend fun updateItem(item: UpdateQueueItem) {
        dao.upsert(item.toEntity())
    }

    override suspend fun clearQueue() = dao.deleteAll()

    private fun UpdateQueueEntity.toDomain() = UpdateQueueItem(
        appId = appId,
        displayName = displayName,
        assetName = assetName,
        apkPath = apkPath,
        sha256 = sha256,
        versionLabel = versionLabel,
        position = position,
        status = runCatching { UpdateQueueStatus.valueOf(status) }.getOrDefault(UpdateQueueStatus.DOWNLOADING),
        errorMessage = errorMessage
    )

    private fun UpdateQueueItem.toEntity() = UpdateQueueEntity(
        appId = appId,
        displayName = displayName,
        assetName = assetName,
        apkPath = apkPath,
        sha256 = sha256,
        versionLabel = versionLabel,
        position = position,
        status = status.name,
        errorMessage = errorMessage
    )
}
