package com.lenshub.domain.logic

import com.lenshub.domain.model.BackupArtifact
import com.lenshub.domain.model.BackupValidationStatus

data class RetentionDecision(
    val keep: List<BackupArtifact>,
    val delete: List<BackupArtifact>
)

data class BackupAnomalyReport(
    val appId: String,
    val isAnomalous: Boolean,
    val previousBytes: Long,
    val newBytes: Long,
    val shrinkPercent: Int,
    val message: String
)

/**
 * Pure JVM rolling retention & backup-size anomaly guard.
 * Guarantee: NEVER deletes the last valid/encrypted-header-ok backup for an app.
 */
object RetentionPolicy {

    private const val ANOMALY_SHRINK_THRESHOLD_PCT = 40

    fun evaluate(
        artifacts: List<BackupArtifact>,
        keepPerApp: Int,
        excludeAppIds: Set<String> = emptySet()
    ): RetentionDecision {
        val keepLimit = keepPerApp.coerceAtLeast(1)
        val keep = mutableListOf<BackupArtifact>()
        val delete = mutableListOf<BackupArtifact>()

        val grouped = artifacts.filter { it.appId != null }.groupBy { it.appId!! }
        for ((appId, list) in grouped) {
            if (appId in excludeAppIds) {
                // Hold all backups when latest export failed, timed out, or shrank anomalously.
                keep.addAll(list)
                continue
            }
            val sorted = list.sortedByDescending { it.lastModifiedMs }
            val validList = sorted.filter { isHealthy(it.validationStatus) }
            val lastHealthyId = validList.firstOrNull()?.id

            val keptIds = mutableSetOf<String>()
            // Always keep the newest valid backup first
            if (lastHealthyId != null) keptIds.add(lastHealthyId)

            // Then fill remaining slots with newest healthy backups
            for (item in validList) {
                if (keptIds.size >= keepLimit) break
                keptIds.add(item.id)
            }
            // If there are fewer healthy backups than keepLimit, fill with newest remaining
            for (item in sorted) {
                if (keptIds.size >= keepLimit) break
                keptIds.add(item.id)
            }

            for (item in sorted) {
                if (item.id in keptIds) keep.add(item) else delete.add(item)
            }
        }
        // Never touch unclassified artifacts
        keep.addAll(artifacts.filter { it.appId == null })
        return RetentionDecision(keep, delete)
    }

    fun checkSizeAnomaly(
        appId: String,
        previousHealthyBytes: Long,
        newBytes: Long
    ): BackupAnomalyReport {
        if (previousHealthyBytes <= 1024L || newBytes <= 0L || newBytes >= previousHealthyBytes) {
            return BackupAnomalyReport(appId, false, previousHealthyBytes, newBytes, 0, "")
        }
        val shrinkPct = (((previousHealthyBytes - newBytes) * 100L) / previousHealthyBytes).toInt()
        val anomalous = shrinkPct >= ANOMALY_SHRINK_THRESHOLD_PCT
        val message = if (anomalous) {
            "Backup shrank by $shrinkPct% vs prior verified snapshot. Verify data before pruning older backups."
        } else {
            ""
        }
        return BackupAnomalyReport(appId, anomalous, previousHealthyBytes, newBytes, shrinkPct, message)
    }

    private fun isHealthy(status: BackupValidationStatus): Boolean =
        status == BackupValidationStatus.VALID || status == BackupValidationStatus.ENCRYPTED_HEADER_OK
}
