package com.lenshub.domain.logic

import com.lenshub.domain.model.AppSettings
import com.lenshub.domain.model.AppSigningAudit
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.HealthDeduction
import com.lenshub.domain.model.SigningHealthStatus
import com.lenshub.domain.model.SuiteAlert
import com.lenshub.domain.model.SuiteHealthScore

/**
 * Pure-JVM Suite Health Score calculator (0–100):
 * - Backup Freshness & Coverage: 35 pts
 * - Update Currency:             25 pts
 * - Signing Consistency:         20 pts
 * - Vault Integrity / No Anomalies: 20 pts
 */
object SuiteHealthScorer {

    fun compute(
        items: List<AppSuiteItem>,
        signingAudits: List<AppSigningAudit>,
        activeAlerts: List<SuiteAlert>,
        settings: AppSettings
    ): SuiteHealthScore {
        val deductions = mutableListOf<HealthDeduction>()

        // 1. Backup freshness (35)
        val stateful = items.filter { it.descriptor.hasBackupSupport && it.installed.isInstalled }
        val backupScore = when {
            settings.vaultTreeUri.isNullOrBlank() -> {
                deductions.add(
                    HealthDeduction("Link LensVault folder", "Vault not configured yet", 35, "VAULT")
                )
                0
            }
            stateful.isEmpty() -> 35
            else -> {
                val perApp = 35.0 / stateful.size
                var lost = 0.0
                for (item in stateful) {
                    val b = item.latestBackup
                    val healthy = b != null && (b.validationStatus == BackupValidationStatus.VALID ||
                        b.validationStatus == BackupValidationStatus.ENCRYPTED_HEADER_OK)
                    when {
                        b == null -> {
                            lost += perApp
                            deductions.add(HealthDeduction("${item.descriptor.displayName} missing backup", "No verified export in Vault", perApp.toInt().coerceAtLeast(1), "VAULT"))
                        }
                        !healthy -> {
                            lost += perApp
                            deductions.add(HealthDeduction("${item.descriptor.displayName} invalid backup", "Latest file failed validation", perApp.toInt().coerceAtLeast(1), "VAULT"))
                        }
                        item.isBackupStale -> {
                            val half = perApp * 0.6
                            lost += half
                            deductions.add(HealthDeduction("${item.descriptor.displayName} backup stale", "Older than ${settings.staleBackupDays}d", half.toInt().coerceAtLeast(1), "VAULT"))
                        }
                    }
                }
                (35.0 - lost).toInt().coerceIn(0, 35)
            }
        }

        // 2. Update currency (25)
        val installedWithRepo = items.filter { it.installed.isInstalled && it.descriptor.hasGitHubRepo }
        val updatesPending = installedWithRepo.filter { it.hasUpdate }
        val updateScore = if (installedWithRepo.isEmpty()) {
            25
        } else {
            val penalty = (updatesPending.size * 25) / installedWithRepo.size
            if (updatesPending.isNotEmpty()) {
                deductions.add(
                    HealthDeduction(
                        "${updatesPending.size} pending update${if (updatesPending.size == 1) "" else "s"}",
                        updatesPending.joinToString(", ") { it.descriptor.displayName },
                        penalty,
                        "UPDATES"
                    )
                )
            }
            (25 - penalty).coerceIn(0, 25)
        }

        // 3. Signing consistency (20)
        val mismatches = signingAudits.filter { it.status == SigningHealthStatus.MISMATCH }
        val signingScore = if (mismatches.isEmpty()) {
            20
        } else {
            val penalty = (mismatches.size * 10).coerceAtMost(20)
            deductions.add(
                HealthDeduction(
                    "${mismatches.size} signing mismatch${if (mismatches.size == 1) "" else "es"}",
                    "Blocks LensBridge IPC & in-place updates",
                    penalty,
                    "SETTINGS"
                )
            )
            (20 - penalty).coerceIn(0, 20)
        }

        // 4. Vault integrity & anomalies (20)
        var integrityScore = 20
        val anomalies = activeAlerts.filter { it.category == "backup_anomaly" }
        if (anomalies.isNotEmpty()) {
            integrityScore -= 10
            deductions.add(
                HealthDeduction(
                    "${anomalies.size} backup size anomaly",
                    anomalies.first().title,
                    10,
                    "VAULT"
                )
            )
        }
        if (settings.autoPackAutoBundle && !settings.recoveryKeyAcknowledged) {
            integrityScore -= 10
            deductions.add(
                HealthDeduction(
                    "Save auto-bundle Recovery Key",
                    "Confirm your Emergency Recovery Kit in Vault",
                    10,
                    "VAULT"
                )
            )
        }
        integrityScore = integrityScore.coerceIn(0, 20)

        return SuiteHealthScore(
            score = (backupScore + updateScore + signingScore + integrityScore).coerceIn(0, 100),
            backupScore = backupScore,
            updateScore = updateScore,
            signingScore = signingScore,
            integrityScore = integrityScore,
            deductions = deductions.sortedByDescending { it.pointsLost }
        )
    }
}
