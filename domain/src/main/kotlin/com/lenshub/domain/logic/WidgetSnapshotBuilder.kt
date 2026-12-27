package com.lenshub.domain.logic

import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.DashboardSummary
import com.lenshub.domain.model.WidgetConfig

data class WidgetTileSnapshot(
    val appId: String,
    val label: String,
    val metric: String,
    val detail: String,
    val hasAlert: Boolean = false
)

data class LensHubWidgetSnapshot(
    val headerStatus: String,
    val updatesText: String,
    val backupsText: String,
    val pendingText: String,
    val hasUpdates: Boolean,
    val hasStaleBackups: Boolean,
    val moneyTile: WidgetTileSnapshot,
    val carTile: WidgetTileSnapshot,
    val careerTile: WidgetTileSnapshot,
    val batteryTile: WidgetTileSnapshot,
    val footerText: String
)

/**
 * Pure JVM view-model builder for LensHub's Compact (2x2) and Medium (4x2) home-screen widgets.
 */
object WidgetSnapshotBuilder {

    fun build(
        items: List<AppSuiteItem>,
        summary: DashboardSummary,
        hideSensitiveSummaries: Boolean,
        footerTimeLabel: String,
        widgetConfig: WidgetConfig? = null
    ): LensHubWidgetSnapshot {
        val byId = items.associateBy { it.descriptor.id }
        val hide = widgetConfig?.hideSensitive ?: hideSensitiveSummaries
        val s1 = widgetConfig?.slot1AppId?.takeIf { it.isNotBlank() } ?: "moneylens"
        val s2 = widgetConfig?.slot2AppId?.takeIf { it.isNotBlank() } ?: "carlens"
        val s3 = widgetConfig?.slot3AppId?.takeIf { it.isNotBlank() } ?: "careerlens"
        val s4 = widgetConfig?.slot4AppId?.takeIf { it.isNotBlank() } ?: "batterylens"

        val updatesText = if (summary.updatesAvailableCount > 0) {
            "${summary.updatesAvailableCount} upd"
        } else {
            "Up to date"
        }
        val backupsText = when {
            !summary.vaultConfigured -> "No vault"
            summary.trackedBackupsCount == 0 -> "No apps"
            else -> "${summary.validBackupsCount}/${summary.trackedBackupsCount} OK"
        }
        val pendingText = "${summary.pendingExpensesCount}"

        val headerParts = buildList {
            if (summary.updatesAvailableCount > 0) add("${summary.updatesAvailableCount} update${if (summary.updatesAvailableCount == 1) "" else "s"}")
            if (summary.staleBackupsCount > 0) add("${summary.staleBackupsCount} stale")
            if (summary.pendingExpensesCount > 0) add("${summary.pendingExpensesCount} pending")
        }
        val headerStatus = if (headerParts.isEmpty()) {
            "${summary.installedCount}/${summary.totalSuiteCount} healthy"
        } else {
            headerParts.joinToString(" · ")
        }

        val moneyTile = tileFor(
            item = byId[s1],
            appId = s1,
            label = shortLabelFor(s1, byId),
            sensitive = hide && isSensitiveApp(s1),
            fallbackMetric = "—",
            fallbackDetail = "Open to pulse"
        )
        val carTile = tileFor(
            item = byId[s2],
            appId = s2,
            label = shortLabelFor(s2, byId),
            sensitive = hide && isSensitiveApp(s2),
            fallbackMetric = "—",
            fallbackDetail = "Open to pulse"
        )
        val careerTile = tileFor(
            item = byId[s3],
            appId = s3,
            label = shortLabelFor(s3, byId),
            sensitive = hide && isSensitiveApp(s3),
            fallbackMetric = "—",
            fallbackDetail = "Open to pulse"
        )
        val batteryTile = tileFor(
            item = byId[s4],
            appId = s4,
            label = shortLabelFor(s4, byId),
            sensitive = hide && isSensitiveApp(s4),
            fallbackMetric = "—",
            fallbackDetail = "Open to pulse"
        )

        return LensHubWidgetSnapshot(
            headerStatus = headerStatus,
            updatesText = updatesText,
            backupsText = backupsText,
            pendingText = pendingText,
            hasUpdates = summary.updatesAvailableCount > 0,
            hasStaleBackups = summary.staleBackupsCount > 0 || !summary.vaultConfigured,
            moneyTile = moneyTile,
            carTile = carTile,
            careerTile = careerTile,
            batteryTile = batteryTile,
            footerText = footerTimeLabel
        )
    }

    private fun isSensitiveApp(appId: String): Boolean =
        appId == "moneylens" || appId == "careerlens"

    private fun shortLabelFor(appId: String, byId: Map<String, AppSuiteItem>): String = when (appId) {
        "moneylens" -> "Money"
        "carlens" -> "Car"
        "deallens" -> "Deals"
        "careerlens" -> "Career"
        "batterylens" -> "Battery"
        "storagelens" -> "Storage"
        "batterycompanion" -> "Watch Bat"
        "lunarcomplication" -> "Lunar"
        "lenshub" -> "Hub"
        else -> byId[appId]?.descriptor?.displayName?.take(10) ?: appId.take(10)
    }

    private fun tileFor(
        item: AppSuiteItem?,
        appId: String,
        label: String,
        sensitive: Boolean,
        fallbackMetric: String,
        fallbackDetail: String
    ): WidgetTileSnapshot {
        if (item == null || !item.installed.isInstalled) {
            return WidgetTileSnapshot(appId, label, "—", "Not installed", hasAlert = false)
        }
        val pulse = item.summary
        val alert = item.hasUpdate || item.isBackupStale
        if (sensitive) {
            return WidgetTileSnapshot(
                appId = appId,
                label = label,
                metric = "Private",
                detail = if (item.hasUpdate) "Update ready" else if (item.isBackupStale) "Backup stale" else "Hidden",
                hasAlert = alert
            )
        }
        if (pulse != null && (pulse.metric.isNotBlank() || pulse.headline.isNotBlank())) {
            return WidgetTileSnapshot(
                appId = appId,
                label = label,
                metric = pulse.metric.ifBlank { "OK" }.take(18),
                detail = pulse.headline.ifBlank { pulse.detail }.take(28),
                hasAlert = alert
            )
        }
        val ver = item.installed.versionName?.let { "v$it" } ?: fallbackMetric
        val detail = when {
            item.hasUpdate && item.latestRelease != null -> "→ ${item.latestRelease.tagName}"
            item.isBackupStale -> if (item.latestBackup == null) "No backup" else "Stale ${item.backupAgeDays}d"
            item.backupAgeDays != null -> "Backup ${item.backupAgeDays}d"
            else -> fallbackDetail
        }
        return WidgetTileSnapshot(appId, label, ver, detail, hasAlert = alert)
    }
}
