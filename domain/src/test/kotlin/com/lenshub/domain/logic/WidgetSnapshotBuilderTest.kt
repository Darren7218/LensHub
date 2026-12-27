package com.lenshub.domain.logic

import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.DashboardSummary
import com.lenshub.domain.model.InstalledAppInfo
import com.lenshub.domain.model.SuiteSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetSnapshotBuilderTest {

    private fun suiteItem(
        id: String,
        installed: Boolean = true,
        version: String = "1.0.0",
        hasUpdate: Boolean = false,
        stale: Boolean = false,
        summary: SuiteSummary? = null
    ): AppSuiteItem {
        val desc = BuiltInSuite.byId(id)!!
        return AppSuiteItem(
            descriptor = desc,
            installed = InstalledAppInfo(desc.packageName, installed, version),
            latestRelease = null,
            hasUpdate = hasUpdate,
            selectedAsset = null,
            latestBackup = null,
            backupAgeDays = if (stale) 10L else 1L,
            isBackupStale = stale,
            summary = summary
        )
    }

    @Test
    fun rendersLivePulsesAndMasksSensitiveTilesWhenPrivacyEnabled() {
        val items = listOf(
            suiteItem(
                "moneylens",
                summary = SuiteSummary("moneylens", "Avail RM 850.00", "RM 42.00", "On pace")
            ),
            suiteItem(
                "carlens",
                summary = SuiteSummary("carlens", "12 fuel · 3 services", "1 car", "")
            ),
            suiteItem(
                "careerlens",
                hasUpdate = true,
                summary = SuiteSummary("careerlens", "Next interview: 30 Dec", "4 active", "")
            ),
            suiteItem(
                "batterylens",
                summary = SuiteSummary("batterylens", "4450/4700 mAh", "95% health", "")
            )
        )
        val summary = DashboardSummary(
            installedCount = 4,
            totalSuiteCount = 8,
            updatesAvailableCount = 1,
            trackedBackupsCount = 4,
            validBackupsCount = 4,
            staleBackupsCount = 0,
            pendingExpensesCount = 2,
            lastReleaseCheckMs = 0L,
            vaultConfigured = true
        )

        val visible = WidgetSnapshotBuilder.build(items, summary, hideSensitiveSummaries = false, "Updated 23:30")
        assertEquals("RM 42.00", visible.moneyTile.metric)
        assertEquals("1 car", visible.carTile.metric)
        assertEquals("4 active", visible.careerTile.metric)
        assertEquals("95% health", visible.batteryTile.metric)
        assertEquals("1 upd", visible.updatesText)
        assertEquals("4/4 OK", visible.backupsText)
        assertTrue(visible.hasUpdates)
        assertFalse(visible.hasStaleBackups)

        val masked = WidgetSnapshotBuilder.build(items, summary, hideSensitiveSummaries = true, "Updated 23:30")
        assertEquals("Private", masked.moneyTile.metric)
        assertEquals("Private", masked.careerTile.metric)
        assertEquals("Update ready", masked.careerTile.detail)
        assertEquals("1 car", masked.carTile.metric)
        assertEquals("95% health", masked.batteryTile.metric)
    }

    @Test
    fun fallsBackGracefullyWhenNoPulsesOrVault() {
        val items = listOf(suiteItem("moneylens", installed = false))
        val summary = DashboardSummary(0, 8, 0, 0, 0, 0, 0, 0L, vaultConfigured = false)
        val snap = WidgetSnapshotBuilder.build(items, summary, hideSensitiveSummaries = false, "Updated 09:00")
        assertEquals("No vault", snap.backupsText)
        assertEquals("Up to date", snap.updatesText)
        assertTrue(snap.hasStaleBackups)
        assertEquals("Not installed", snap.moneyTile.detail)
    }
}
