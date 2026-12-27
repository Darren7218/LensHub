package com.lenshub.domain.logic

import com.lenshub.domain.model.AlertSeverity
import com.lenshub.domain.model.AppSettings
import com.lenshub.domain.model.AppSigningAudit
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BackupArtifact
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.SigningHealthStatus
import com.lenshub.domain.model.SuiteAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SuiteHealthScorerTest {

    private fun suiteItem(
        id: String,
        installed: Boolean = true,
        hasUpdate: Boolean = false,
        backupStatus: BackupValidationStatus? = BackupValidationStatus.VALID,
        stale: Boolean = false
    ): AppSuiteItem {
        val desc = BuiltInSuite.byId(id)!!
        val art = backupStatus?.let {
            BackupArtifact("b_$id", id, desc.backupFormat, "$id.zip", "u:$id", "$id.zip", 100L, 1000L, "sha", false, it, "ok")
        }
        return AppSuiteItem(
            descriptor = desc,
            installed = InstalledAppInfo(desc.packageName, installed, "1.0.0", 1),
            latestRelease = null,
            hasUpdate = hasUpdate,
            selectedAsset = null,
            latestBackup = art,
            backupAgeDays = if (stale) 10L else 1L,
            isBackupStale = stale
        )
    }

    @Test
    fun perfectSuiteScores100() {
        val items = listOf(suiteItem("moneylens"), suiteItem("carlens"))
        val settings = AppSettings(vaultTreeUri = "content://vault")
        val score = SuiteHealthScorer.compute(items, emptyList(), emptyList(), settings)
        assertEquals(100, score.score)
        assertTrue(score.deductions.isEmpty())
    }

    @Test
    fun missingVaultDeductsAll35BackupPoints() {
        val score = SuiteHealthScorer.compute(listOf(suiteItem("moneylens")), emptyList(), emptyList(), AppSettings(vaultTreeUri = null))
        assertEquals(0, score.backupScore)
        assertEquals(65, score.score)
    }

    @Test
    fun staleAndMissingBackupsReduceScore() {
        val items = listOf(
            suiteItem("moneylens", backupStatus = null, stale = true),
            suiteItem("carlens", backupStatus = BackupValidationStatus.VALID, stale = true)
        )
        val score = SuiteHealthScorer.compute(items, emptyList(), emptyList(), AppSettings(vaultTreeUri = "content://vault"))
        assertTrue(score.backupScore in 1..15)
        assertEquals(2, score.deductions.size)
    }

    @Test
    fun signingMismatchAndAnomalyAndUnackedKeyDeductIntegrity() {
        val audits = listOf(AppSigningAudit("carlens", "CarLens", "com.carlens.app", SigningHealthStatus.MISMATCH, "deadbeef"))
        val alerts = listOf(SuiteAlert("a1", "carlens", "backup_anomaly", "Shrank 60%", "", 100L, AlertSeverity.WARNING))
        val settings = AppSettings(vaultTreeUri = "content://vault", autoPackAutoBundle = true, recoveryKeyAcknowledged = false)
        val score = SuiteHealthScorer.compute(listOf(suiteItem("moneylens")), audits, alerts, settings)
        assertEquals(10, score.signingScore)
        assertEquals(0, score.integrityScore)
        assertEquals(70, score.score)
    }

    @Test
    fun pendingUpdatesLowerUpdateScore() {
        val items = listOf(suiteItem("moneylens", hasUpdate = true), suiteItem("carlens", hasUpdate = false))
        val score = SuiteHealthScorer.compute(items, emptyList(), emptyList(), AppSettings(vaultTreeUri = "content://vault"))
        assertEquals(13, score.updateScore)
    }
}
