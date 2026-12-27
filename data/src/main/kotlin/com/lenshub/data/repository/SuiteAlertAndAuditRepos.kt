package com.lenshub.data.repository

import com.lenshub.data.db.AuditEventDao
import com.lenshub.data.db.AuditEventEntity
import com.lenshub.data.db.SuiteAlertDao
import com.lenshub.data.db.SuiteAlertEntity
import com.lenshub.domain.model.AlertSeverity
import com.lenshub.domain.model.AuditEvent
import com.lenshub.domain.model.SuiteAlert
import com.lenshub.domain.repository.AuditLogRepository
import com.lenshub.domain.repository.SuiteAlertRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SuiteAlertRepositoryImpl @Inject constructor(
    private val dao: SuiteAlertDao
) : SuiteAlertRepository {

    override fun observeActiveAlerts(): Flow<List<SuiteAlert>> =
        dao.observeActive().map { rows ->
            rows.map { r ->
                SuiteAlert(
                    id = r.id,
                    appId = r.appId,
                    category = r.category,
                    title = r.title,
                    detail = r.detail,
                    dueAtEpochMs = r.dueAtEpochMs,
                    severity = runCatching { AlertSeverity.valueOf(r.severity) }.getOrDefault(AlertSeverity.INFO),
                    dismissed = r.dismissed
                )
            }
        }

    override suspend fun upsertAlert(alert: SuiteAlert) {
        dao.upsert(
            SuiteAlertEntity(
                id = alert.id,
                appId = alert.appId,
                category = alert.category,
                title = alert.title,
                detail = alert.detail,
                dueAtEpochMs = alert.dueAtEpochMs,
                severity = alert.severity.name,
                dismissed = alert.dismissed
            )
        )
    }

    override suspend fun dismissAlert(id: String) = dao.dismiss(id)
    override suspend fun clearDismissed() = dao.clearDismissed()

    override suspend fun syncAlertsForApp(appId: String, incoming: List<SuiteAlert>) {
        dao.replaceSyncedForApp(
            appId = appId,
            incoming = incoming.map { alert ->
                SuiteAlertEntity(
                    id = alert.id,
                    appId = appId,
                    category = alert.category,
                    title = alert.title,
                    detail = alert.detail,
                    dueAtEpochMs = alert.dueAtEpochMs,
                    severity = alert.severity.name,
                    dismissed = alert.dismissed
                )
            }
        )
    }

    override suspend fun pruneExpired(maxPastAgeMs: Long) {
        dao.deleteExpired(System.currentTimeMillis() - maxPastAgeMs)
    }
}

@Singleton
class AuditLogRepositoryImpl @Inject constructor(
    private val dao: AuditEventDao
) : AuditLogRepository {

    private val json = Json { prettyPrint = true; encodeDefaults = true }

    override fun observeRecent(limit: Int): Flow<List<AuditEvent>> =
        dao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }

    override suspend fun record(
        category: String,
        appId: String,
        action: String,
        detail: String,
        success: Boolean
    ) {
        runCatching {
            dao.insert(
                AuditEventEntity(
                    id = UUID.randomUUID().toString(),
                    timestampMs = System.currentTimeMillis(),
                    category = category,
                    appId = appId,
                    action = action,
                    detail = detail.take(400),
                    success = success
                )
            )
        }
    }

    override suspend fun clear() = dao.clearAll()

    override suspend fun exportJson(): String {
        val events = dao.getAllRecent().map { it.toDomain() }
        return json.encodeToString(events)
    }

    private fun AuditEventEntity.toDomain() = AuditEvent(
        id = id,
        timestampMs = timestampMs,
        category = category,
        appId = appId,
        action = action,
        detail = detail,
        success = success
    )
}
