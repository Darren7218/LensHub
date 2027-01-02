package com.lenshub.data.repository

import com.lenshub.data.db.DownloadJobDao
import com.lenshub.data.db.DownloadJobEntity
import com.lenshub.data.db.SavedDriverDao
import com.lenshub.data.db.SavedDriverEntity
import com.lenshub.domain.model.DownloadJobState
import com.lenshub.domain.model.DownloadJobStatus
import com.lenshub.domain.model.SavedDriverRecord
import com.lenshub.domain.repository.DownloadStateRepository
import com.lenshub.domain.repository.SavedDriverRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SavedDriverRepositoryImpl @Inject constructor(
    private val dao: SavedDriverDao
) : SavedDriverRepository {

    override fun observeSavedDrivers(): Flow<List<SavedDriverRecord>> =
        dao.observeAll().map { rows ->
            rows.map {
                SavedDriverRecord(it.id, it.sourceId, it.tagName, it.fileName, it.sha256, it.savedUri, it.sizeBytes, it.savedAtMs)
            }
        }

    override suspend fun recordSavedDriver(record: SavedDriverRecord) {
        dao.upsert(
            SavedDriverEntity(
                id = record.id,
                sourceId = record.sourceId,
                tagName = record.tagName,
                fileName = record.fileName,
                sha256 = record.sha256,
                savedUri = record.savedUri,
                sizeBytes = record.sizeBytes,
                savedAtMs = record.savedAtMs
            )
        )
    }

    override suspend fun deleteSavedDriver(id: String) = dao.delete(id)
}

@Singleton
class DownloadStateCoordinator @Inject constructor(
    private val dao: DownloadJobDao
) : DownloadStateRepository {

    private val pausedFlags = ConcurrentHashMap<String, Boolean>()
    private val cancelledFlags = ConcurrentHashMap<String, Boolean>()

    fun clearSignals(appId: String) {
        pausedFlags.remove(appId)
        cancelledFlags.remove(appId)
    }

    fun isPaused(appId: String): Boolean = pausedFlags[appId] == true
    fun isCancelled(appId: String): Boolean = cancelledFlags[appId] == true

    override fun observeJobs(): Flow<List<DownloadJobState>> =
        dao.observeAll().map { rows ->
            rows.map {
                DownloadJobState(
                    id = it.id,
                    appId = it.appId,
                    fileName = it.fileName,
                    url = it.url,
                    bytesRead = it.bytesRead,
                    totalBytes = it.totalBytes,
                    speedBytesPerSec = it.speedBytesPerSec,
                    status = runCatching { DownloadJobStatus.valueOf(it.status) }.getOrDefault(DownloadJobStatus.QUEUED),
                    errorMessage = it.errorMessage,
                    updatedAtMs = it.updatedAtMs
                )
            }
        }

    override suspend fun upsertJob(job: DownloadJobState) {
        dao.upsert(
            DownloadJobEntity(
                id = job.id,
                appId = job.appId,
                fileName = job.fileName,
                url = job.url,
                bytesRead = job.bytesRead,
                totalBytes = job.totalBytes,
                speedBytesPerSec = job.speedBytesPerSec,
                status = job.status.name,
                errorMessage = job.errorMessage,
                updatedAtMs = job.updatedAtMs
            )
        )
    }

    override suspend fun deleteJob(id: String) = dao.delete(id)

    override fun pauseDownload(appId: String) {
        pausedFlags[appId] = true
    }

    override fun cancelDownload(appId: String) {
        cancelledFlags[appId] = true
    }
}
