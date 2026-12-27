package com.lenshub.data.repository

import com.lenshub.data.db.SuiteSummaryDao
import com.lenshub.data.db.SuiteSummaryEntity
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.SuiteBackupProgress
import com.lenshub.domain.model.SuiteBackupStepStatus
import com.lenshub.domain.model.SuiteSummary
import com.lenshub.domain.repository.SuiteBridgeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SuiteBridgeRepositoryImpl @Inject constructor(
    private val dao: SuiteSummaryDao
) : SuiteBridgeRepository {

    private val _backupProgress = MutableStateFlow<Map<String, SuiteBackupProgress>>(emptyMap())

    override fun observeSummaries(): Flow<Map<String, SuiteSummary>> =
        dao.observeAll().map { rows ->
            rows.associate { row ->
                row.appId to SuiteSummary(
                    appId = row.appId,
                    headline = row.headline,
                    metric = row.metric,
                    detail = row.detail,
                    updatedAtMs = row.updatedAtMs
                )
            }
        }

    override fun observeBackupProgress(): StateFlow<Map<String, SuiteBackupProgress>> =
        _backupProgress.asStateFlow()

    override suspend fun saveSummary(summary: SuiteSummary) {
        dao.upsert(
            SuiteSummaryEntity(
                appId = summary.appId,
                headline = summary.headline,
                metric = summary.metric,
                detail = summary.detail,
                updatedAtMs = summary.updatedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
        )
    }

    override fun recordBackupTriggered(app: LensAppDescriptor) {
        _backupProgress.update { current ->
            current + (app.id to SuiteBackupProgress(
                appId = app.id,
                displayName = app.displayName,
                status = SuiteBackupStepStatus.TRIGGERED,
                message = "Waiting for ${app.displayName}…"
            ))
        }
    }

    override fun recordBackupResult(
        appId: String,
        success: Boolean,
        message: String,
        bytesWritten: Long
    ) {
        _backupProgress.update { current ->
            val existingName = current[appId]?.displayName ?: appId
            current + (appId to SuiteBackupProgress(
                appId = appId,
                displayName = existingName,
                status = if (success) SuiteBackupStepStatus.SUCCEEDED else SuiteBackupStepStatus.FAILED,
                message = message,
                bytesWritten = bytesWritten
            ))
        }
    }

    override fun clearBackupProgress() {
        _backupProgress.value = emptyMap()
    }
}
