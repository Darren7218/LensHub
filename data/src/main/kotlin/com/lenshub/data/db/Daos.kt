package com.lenshub.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AppOverrideDao {
    @Query("SELECT * FROM app_overrides")
    fun observeAll(): Flow<List<AppOverrideEntity>>

    @Query("SELECT * FROM app_overrides")
    suspend fun getAll(): List<AppOverrideEntity>

    @Query("SELECT * FROM app_overrides WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AppOverrideEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppOverrideEntity)

    @Query("DELETE FROM app_overrides WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteCustom(id: String)
}

@Dao
interface CachedReleaseDao {
    @Query("SELECT * FROM cached_releases")
    fun observeAll(): Flow<List<CachedReleaseEntity>>

    @Query("SELECT * FROM cached_releases WHERE appId = :appId LIMIT 1")
    suspend fun getByAppId(appId: String): CachedReleaseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CachedReleaseEntity)

    @Query("DELETE FROM cached_releases WHERE appId = :appId")
    suspend fun deleteForApp(appId: String)
}

@Dao
interface VaultArtifactDao {
    @Query("SELECT * FROM vault_artifacts ORDER BY lastModifiedMs DESC")
    fun observeAll(): Flow<List<VaultArtifactEntity>>

    @Query("SELECT * FROM vault_artifacts")
    suspend fun getAll(): List<VaultArtifactEntity>

    @Query("DELETE FROM vault_artifacts")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<VaultArtifactEntity>)

    @Transaction
    suspend fun replaceAll(entities: List<VaultArtifactEntity>) {
        deleteAll()
        if (entities.isNotEmpty()) insertAll(entities)
    }
}

@Dao
interface RestoreStepDao {
    @Query("SELECT * FROM restore_steps ORDER BY displayName ASC")
    fun observeAll(): Flow<List<RestoreStepEntity>>

    @Query("UPDATE restore_steps SET completed = :completed WHERE appId = :appId")
    suspend fun updateCompletedByAppId(appId: String, completed: Boolean)

    @Query("DELETE FROM restore_steps")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<RestoreStepEntity>)

    @Query("UPDATE restore_steps SET completed = :completed WHERE id = :id")
    suspend fun updateCompleted(id: String, completed: Boolean)

    @Transaction
    suspend fun replaceAll(entities: List<RestoreStepEntity>) {
        deleteAll()
        if (entities.isNotEmpty()) insertAll(entities)
    }
}

@Dao
interface BridgedExpenseDao {
    @Query("SELECT * FROM bridged_expenses ORDER BY CASE WHEN status = 'PENDING' THEN 0 ELSE 1 END, importedAtMs DESC")
    fun observeAll(): Flow<List<BridgedExpenseEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: BridgedExpenseEntity): Long

    @Query("UPDATE bridged_expenses SET category = :category WHERE id = :id")
    suspend fun updateCategory(id: String, category: String)

    @Query("UPDATE bridged_expenses SET status = 'SENT', sentAtMs = :sentAtMs WHERE id IN (:ids)")
    suspend fun markSent(ids: List<String>, sentAtMs: Long)

    @Query("DELETE FROM bridged_expenses WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM bridged_expenses WHERE status = 'SENT'")
    suspend fun deleteSent()
}

@Dao
interface SuiteSummaryDao {
    @Query("SELECT * FROM suite_summaries")
    fun observeAll(): Flow<List<SuiteSummaryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SuiteSummaryEntity)
}

@Dao
interface SuiteAlertDao {
    @Query("SELECT * FROM suite_alerts WHERE dismissed = 0 ORDER BY dueAtEpochMs ASC")
    fun observeActive(): Flow<List<SuiteAlertEntity>>

    @Query("SELECT id FROM suite_alerts WHERE appId = :appId AND dismissed = 1")
    suspend fun getDismissedIdsForApp(appId: String): List<String>

    @Query("DELETE FROM suite_alerts WHERE appId = :appId AND category != 'backup_anomaly'")
    suspend fun deleteSyncedForApp(appId: String)

    @Query("DELETE FROM suite_alerts WHERE dueAtEpochMs < :cutoffMs")
    suspend fun deleteExpired(cutoffMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SuiteAlertEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<SuiteAlertEntity>)

    @Transaction
    suspend fun replaceSyncedForApp(appId: String, incoming: List<SuiteAlertEntity>) {
        val dismissedIds = getDismissedIdsForApp(appId).toSet()
        deleteSyncedForApp(appId)
        if (incoming.isNotEmpty()) {
            upsertAll(incoming.map { it.copy(appId = appId, dismissed = it.id in dismissedIds || it.dismissed) })
        }
    }

    @Query("UPDATE suite_alerts SET dismissed = 1 WHERE id = :id")
    suspend fun dismiss(id: String)

    @Query("DELETE FROM suite_alerts WHERE dismissed = 1")
    suspend fun clearDismissed()
}

@Dao
interface AuditEventDao {
    @Query("SELECT * FROM audit_events ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<AuditEventEntity>>

    @Query("SELECT * FROM audit_events ORDER BY timestampMs DESC LIMIT 500")
    suspend fun getAllRecent(): List<AuditEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: AuditEventEntity)

    @Query("DELETE FROM audit_events")
    suspend fun clearAll()
}

@Dao
interface WidgetConfigDao {
    @Query("SELECT * FROM widget_configs")
    fun observeAll(): Flow<List<WidgetConfigEntity>>

    @Query("SELECT * FROM widget_configs WHERE appWidgetId = :id LIMIT 1")
    suspend fun get(id: Int): WidgetConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WidgetConfigEntity)

    @Query("DELETE FROM widget_configs WHERE appWidgetId = :id")
    suspend fun delete(id: Int)
}

@Dao
interface UpdateQueueDao {
    @Query("SELECT * FROM update_queue ORDER BY position ASC")
    fun observeAll(): Flow<List<UpdateQueueEntity>>

    @Query("SELECT * FROM update_queue ORDER BY position ASC")
    suspend fun getAll(): List<UpdateQueueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<UpdateQueueEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: UpdateQueueEntity)

    @Query("DELETE FROM update_queue")
    suspend fun deleteAll()

    @Transaction
    suspend fun replaceAll(items: List<UpdateQueueEntity>) {
        deleteAll()
        if (items.isNotEmpty()) insertAll(items)
    }
}

@Dao
interface SavedDriverDao {
    @Query("SELECT * FROM saved_drivers ORDER BY savedAtMs DESC")
    fun observeAll(): Flow<List<SavedDriverEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SavedDriverEntity)

    @Query("DELETE FROM saved_drivers WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface DownloadJobDao {
    @Query("SELECT * FROM download_jobs ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<DownloadJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadJobEntity)

    @Query("DELETE FROM download_jobs WHERE id = :id")
    suspend fun delete(id: String)
}
