package com.lenshub.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.lenshub.app.MainActivity
import com.lenshub.app.R
import com.lenshub.domain.logic.AssetSelector
import com.lenshub.domain.logic.LensHubWidgetSnapshot
import com.lenshub.domain.logic.VersionComparator
import com.lenshub.domain.logic.WidgetSnapshotBuilder
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.DashboardSummary
import com.lenshub.domain.model.ExpenseSendStatus
import com.lenshub.domain.model.SuiteAlert
import com.lenshub.domain.model.WidgetConfig
import com.lenshub.domain.repository.AppRegistryRepository
import com.lenshub.domain.repository.BackupVaultRepository
import com.lenshub.domain.repository.ExpenseBridgeRepository
import com.lenshub.domain.repository.PackageInspector
import com.lenshub.domain.repository.ReleaseRepository
import com.lenshub.domain.repository.SettingsRepository
import com.lenshub.domain.repository.SuiteAlertRepository
import com.lenshub.domain.repository.SuiteBridgeRepository
import com.lenshub.domain.repository.WidgetConfigRepository
import com.lenshub.domain.repository.WidgetRefresher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LensHubWidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appRegistry: AppRegistryRepository,
    private val releaseRepository: ReleaseRepository,
    private val vaultRepository: BackupVaultRepository,
    private val expenseRepository: ExpenseBridgeRepository,
    private val suiteBridgeRepository: SuiteBridgeRepository,
    private val suiteAlertRepository: SuiteAlertRepository,
    private val settingsRepository: SettingsRepository,
    private val widgetConfigRepository: WidgetConfigRepository,
    private val packageInspector: PackageInspector
) : WidgetRefresher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun refreshAll() {
        scope.launch { refreshAllNow() }
    }

    override suspend fun refreshAllNow() {
        val manager = AppWidgetManager.getInstance(context)
        val compactIds = manager.getAppWidgetIds(ComponentName(context, LensHubCompactWidgetProvider::class.java))
        val mediumIds = manager.getAppWidgetIds(ComponentName(context, LensHubMediumWidgetProvider::class.java))
        val stripIds = manager.getAppWidgetIds(ComponentName(context, LensHubStripWidgetProvider::class.java))
        val commandIds = manager.getAppWidgetIds(ComponentName(context, LensHubCommandWidgetProvider::class.java))
        if (compactIds.isEmpty() && mediumIds.isEmpty() && stripIds.isEmpty() && commandIds.isEmpty()) return

        runCatching {
            val (baseSnapshot, alerts, ctx) = loadSnapshotContext()
            if (compactIds.isNotEmpty()) manager.updateAppWidget(compactIds, buildCompactViews(baseSnapshot))
            if (stripIds.isNotEmpty()) manager.updateAppWidget(stripIds, buildStripViews())
            for (id in mediumIds) {
                val cfg = widgetConfigRepository.get(id)
                val snap = if (cfg != null) WidgetSnapshotBuilder.build(ctx.items, ctx.summary, ctx.hide, ctx.footer, cfg) else baseSnapshot
                manager.updateAppWidget(id, buildMediumViews(snap, cfg))
            }
            for (id in commandIds) {
                val cfg = widgetConfigRepository.get(id)
                val snap = if (cfg != null) WidgetSnapshotBuilder.build(ctx.items, ctx.summary, ctx.hide, ctx.footer, cfg) else baseSnapshot
                manager.updateAppWidget(id, buildCommandViews(snap, alerts, cfg))
            }
        }
    }

    private data class SnapshotContext(
        val items: List<AppSuiteItem>,
        val summary: DashboardSummary,
        val hide: Boolean,
        val footer: String
    )

    private suspend fun loadSnapshotContext(): Triple<LensHubWidgetSnapshot, List<SuiteAlert>, SnapshotContext> {
        val settings = settingsRepository.currentSettings()
        val apps = appRegistry.getApps().filter { it.enabled }
        val releases = releaseRepository.observeReleases().first()
        val artifacts = vaultRepository.observeArtifacts().first()
        val expenses = expenseRepository.observeExpenses().first()
        val summaries = suiteBridgeRepository.observeSummaries().first()
        val alerts = suiteAlertRepository.observeActiveAlerts().first()
        val now = System.currentTimeMillis()
        val staleMs = settings.staleBackupDays * 86_400_000L

        val items = apps.map { desc ->
            val installed = packageInspector.inspectInstalled(desc)
            val rel = releases[desc.id]
            val asset = rel?.let { AssetSelector.selectBestApk(it.assets, settings.deviceAbis, desc.platform) }
            val hasUpdate = installed.isInstalled && rel != null && VersionComparator.isNewer(rel.tagName, installed.versionName)
            val latestBackup = artifacts.filter { it.appId == desc.id }.maxByOrNull { it.lastModifiedMs }
            val ageDays = latestBackup?.let { (now - it.lastModifiedMs).coerceAtLeast(0L) / 86_400_000L }
            val isStale = desc.hasBackupSupport && installed.isInstalled &&
                (latestBackup == null || (now - latestBackup.lastModifiedMs) > staleMs)
            AppSuiteItem(
                descriptor = desc,
                installed = installed,
                latestRelease = rel,
                hasUpdate = hasUpdate,
                selectedAsset = asset,
                latestBackup = latestBackup,
                backupAgeDays = ageDays,
                isBackupStale = isStale,
                summary = summaries[desc.id]
            )
        }
        val stateful = items.filter { it.descriptor.hasBackupSupport && it.installed.isInstalled }
        val validCount = stateful.count {
            val s = it.latestBackup?.validationStatus
            s == BackupValidationStatus.VALID || s == BackupValidationStatus.ENCRYPTED_HEADER_OK
        }
        val summary = DashboardSummary(
            installedCount = items.count { it.installed.isInstalled },
            totalSuiteCount = items.size,
            updatesAvailableCount = items.count { it.hasUpdate },
            trackedBackupsCount = stateful.size,
            validBackupsCount = validCount,
            staleBackupsCount = stateful.count { it.isBackupStale },
            pendingExpensesCount = expenses.count { it.status == ExpenseSendStatus.PENDING },
            lastReleaseCheckMs = settings.lastReleaseCheckMs,
            vaultConfigured = !settings.vaultTreeUri.isNullOrBlank()
        )
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now))
        val footer = buildString {
            append("Updated ").append(timeFmt)
            if (summary.pendingExpensesCount > 0) append(" · ").append(summary.pendingExpensesCount).append(" pending in Bridge")
            if (settings.hideWidgetSummaries) append(" · Private mode")
        }
        val ctx = SnapshotContext(items, summary, settings.hideWidgetSummaries, footer)
        val snap = WidgetSnapshotBuilder.build(items, summary, settings.hideWidgetSummaries, footer)
        return Triple(snap, alerts, ctx)
    }

    private fun buildCompactViews(s: LensHubWidgetSnapshot): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_lenshub_compact)
        rv.setTextViewText(R.id.widget_header_status, s.headerStatus)
        rv.setTextViewText(R.id.widget_money_metric, s.moneyTile.metric)
        rv.setTextViewText(R.id.widget_battery_metric, s.batteryTile.metric)
        rv.setTextViewText(R.id.widget_updates_pill, s.updatesText)
        rv.setTextViewText(R.id.widget_backups_pill, s.backupsText)
        applyPillStyle(rv, R.id.widget_updates_pill, s.hasUpdates)
        applyPillStyle(rv, R.id.widget_backups_pill, s.hasStaleBackups)
        rv.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(ACTION_OPEN_SUITE, 5101))
        rv.setOnClickPendingIntent(R.id.widget_refresh, refreshPendingIntent())
        return rv
    }

    private fun buildMediumViews(s: LensHubWidgetSnapshot, cfg: WidgetConfig? = null): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_lenshub_medium)
        applyThemePreset(rv, cfg)
        rv.setTextViewText(R.id.widget_header_status, s.headerStatus)
        rv.setTextViewText(R.id.widget_updates_pill, s.updatesText)
        rv.setTextViewText(R.id.widget_backups_pill, s.backupsText)
        applyPillStyle(rv, R.id.widget_updates_pill, s.hasUpdates)
        applyPillStyle(rv, R.id.widget_backups_pill, s.hasStaleBackups)

        rv.setTextViewText(R.id.widget_money_label, s.moneyTile.label)
        rv.setTextViewText(R.id.widget_money_metric, s.moneyTile.metric)
        rv.setTextViewText(R.id.widget_money_detail, s.moneyTile.detail)
        rv.setTextViewText(R.id.widget_car_label, s.carTile.label)
        rv.setTextViewText(R.id.widget_car_metric, s.carTile.metric)
        rv.setTextViewText(R.id.widget_car_detail, s.carTile.detail)
        rv.setTextViewText(R.id.widget_career_label, s.careerTile.label)
        rv.setTextViewText(R.id.widget_career_metric, s.careerTile.metric)
        rv.setTextViewText(R.id.widget_career_detail, s.careerTile.detail)
        rv.setTextViewText(R.id.widget_battery_label, s.batteryTile.label)
        rv.setTextViewText(R.id.widget_battery_metric, s.batteryTile.metric)
        rv.setTextViewText(R.id.widget_battery_detail, s.batteryTile.detail)
        rv.setTextViewText(R.id.widget_footer, s.footerText)

        rv.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(ACTION_OPEN_SUITE, 5101))
        rv.setOnClickPendingIntent(R.id.widget_refresh, refreshPendingIntent())
        return rv
    }

    private fun buildStripViews(): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_lenshub_strip)
        rv.setOnClickPendingIntent(R.id.strip_updates, openAppPendingIntent(ACTION_OPEN_UPDATES, 5111))
        rv.setOnClickPendingIntent(R.id.strip_vault, openAppPendingIntent(ACTION_OPEN_VAULT, 5112))
        rv.setOnClickPendingIntent(R.id.strip_bridge, openAppPendingIntent(ACTION_OPEN_BRIDGE, 5113))
        rv.setOnClickPendingIntent(R.id.strip_refresh, refreshPendingIntent())
        return rv
    }

    private fun buildCommandViews(s: LensHubWidgetSnapshot, alerts: List<SuiteAlert>, cfg: WidgetConfig? = null): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_lenshub_command)
        applyThemePreset(rv, cfg)
        rv.setTextViewText(R.id.widget_updates_pill, s.updatesText)
        applyPillStyle(rv, R.id.widget_updates_pill, s.hasUpdates)
        rv.setTextViewText(R.id.widget_money_label, s.moneyTile.label)
        rv.setTextViewText(R.id.widget_money_metric, s.moneyTile.metric)
        rv.setTextViewText(R.id.widget_car_label, s.carTile.label)
        rv.setTextViewText(R.id.widget_car_metric, s.carTile.metric)
        rv.setTextViewText(R.id.widget_career_label, s.careerTile.label)
        rv.setTextViewText(R.id.widget_career_metric, s.careerTile.metric)
        rv.setTextViewText(R.id.widget_battery_label, s.batteryTile.label)
        rv.setTextViewText(R.id.widget_battery_metric, s.batteryTile.metric)

        val dateFmt = SimpleDateFormat("dd MMM", Locale.US)
        val lines = alerts.take(3).map { a ->
            "• ${dateFmt.format(Date(a.dueAtEpochMs))} · ${a.title}"
        }
        rv.setTextViewText(R.id.widget_alert_1, lines.getOrElse(0) { "No upcoming deadlines" })
        rv.setTextViewText(R.id.widget_alert_2, lines.getOrElse(1) { "" })
        rv.setTextViewText(R.id.widget_alert_3, lines.getOrElse(2) { "" })

        rv.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(ACTION_OPEN_SUITE, 5101))
        rv.setOnClickPendingIntent(R.id.widget_refresh, refreshPendingIntent())
        return rv
    }

    private fun applyThemePreset(rv: RemoteViews, cfg: WidgetConfig?) {
        val bg = when (cfg?.themePreset) {
            com.lenshub.domain.model.WidgetThemePreset.OLIVE_LIGHT -> 0xFFF2F5ED.toInt()
            com.lenshub.domain.model.WidgetThemePreset.SLATE_DARK -> 0xFF151C18.toInt()
            com.lenshub.domain.model.WidgetThemePreset.GLASS -> 0xB818201B.toInt()
            else -> return
        }
        rv.setInt(R.id.widget_root, "setBackgroundColor", bg)
    }

    private fun applyPillStyle(rv: RemoteViews, id: Int, alert: Boolean) {
        val bg = if (alert) R.drawable.widget_bg_pill_alert else R.drawable.widget_bg_pill
        val textColor = ContextCompat.getColor(
            context,
            if (alert) R.color.lh_widget_pill_alert_text else R.color.lh_widget_pill_text
        )
        rv.setInt(id, "setBackgroundResource", bg)
        rv.setTextColor(id, textColor)
    }

    private fun openAppPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            this.action = action
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun refreshPendingIntent(): PendingIntent {
        val intent = Intent(context, LensHubMediumWidgetProvider::class.java).apply {
            action = ACTION_REFRESH_WIDGETS
        }
        return PendingIntent.getBroadcast(
            context,
            5102,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val ACTION_REFRESH_WIDGETS = "com.lenshub.app.action.REFRESH_WIDGETS"
        const val ACTION_OPEN_SUITE = "com.lenshub.app.action.OPEN_SUITE"
        const val ACTION_OPEN_UPDATES = "com.lenshub.app.action.OPEN_UPDATES"
        const val ACTION_OPEN_VAULT = "com.lenshub.app.action.OPEN_VAULT"
        const val ACTION_OPEN_BRIDGE = "com.lenshub.app.action.OPEN_BRIDGE"
    }
}
