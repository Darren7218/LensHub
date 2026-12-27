package com.lenshub.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lenshub.domain.model.AlertSeverity
import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.SuiteAlert
import com.lenshub.ui.components.AppMonogramBadge
import com.lenshub.ui.components.SectionHeader
import com.lenshub.ui.components.StatusPill
import com.lenshub.ui.components.formatRelativeAge
import com.lenshub.ui.state.LensHubUiState

@Composable
fun DashboardScreen(
    state: LensHubUiState,
    onCheckUpdates: () -> Unit,
    onScanVault: () -> Unit,
    onRefreshPulses: () -> Unit,
    onDismissAlert: (String) -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenBridge: () -> Unit,
    onOpenSettings: () -> Unit,
    onLaunchApp: (String) -> Unit
) {
    val androidApps = state.suiteItems.filter { it.descriptor.platform == AppPlatform.ANDROID }
    val wearApps = state.suiteItems.filter { it.descriptor.platform == AppPlatform.WEAR_OS }
    val summary = state.dashboard

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Suite Control Plane",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = if (state.settings.offlineOnlyMode) {
                                    "Offline-only mode active"
                                } else {
                                    "Last checked: ${formatRelativeAge(summary.lastReleaseCheckMs)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                            )
                        }
                        if (summary.updatesAvailableCount > 0) {
                            StatusPill(
                                text = "${summary.updatesAvailableCount} update${if (summary.updatesAvailableCount == 1) "" else "s"}",
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "Installed",
                            value = "${summary.installedCount}/${summary.totalSuiteCount}",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenUpdates
                        )
                        MetricTile(
                            label = "Backups OK",
                            value = "${summary.validBackupsCount}/${summary.trackedBackupsCount}",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenVault
                        )
                        MetricTile(
                            label = "Pending",
                            value = "${summary.pendingExpensesCount}",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenBridge
                        )
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onCheckUpdates,
                    enabled = !state.isRefreshingReleases && !state.settings.offlineOnlyMode,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.isRefreshingReleases) "Checking…" else "Updates", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = if (summary.vaultConfigured) onScanVault else onOpenVault,
                    enabled = !state.isScanningVault,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (summary.vaultConfigured) "Scan Vault" else "Link Vault", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onOpenBridge,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Bridge", maxLines = 1)
                }
            }
        }

        if (state.bridgeReadyCount > 0) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LensBridge linked: ${state.bridgeReadyCount} app${if (state.bridgeReadyCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FilledTonalButton(
                        onClick = onRefreshPulses,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Refresh Pulses")
                    }
                }
            }
        }

        item {
            val h = state.healthScore
            val scoreColor = when {
                h.score >= 85 -> MaterialTheme.colorScheme.primary
                h.score >= 60 -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.error
            }
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Suite Health Score", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                            Text(
                                "Backups ${h.backupScore}/35 · Updates ${h.updateScore}/25 · Signing ${h.signingScore}/20 · Integrity ${h.integrityScore}/20",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "${h.score}",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = scoreColor
                        )
                    }
                    h.deductions.take(2).forEach { ded ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    when (ded.targetTab) {
                                        "VAULT" -> onOpenVault()
                                        "UPDATES" -> onOpenUpdates()
                                        "SETTINGS" -> onOpenSettings()
                                        else -> onOpenBridge()
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ded.title, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium))
                                    Text(ded.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text("-${ded.pointsLost}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        if (summary.staleBackupsCount > 0 || !summary.vaultConfigured) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenVault)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Default.EnhancedEncryption,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (!summary.vaultConfigured) {
                                    "Link your LensVault folder"
                                } else {
                                    "${summary.staleBackupsCount} app backup${if (summary.staleBackupsCount == 1) "" else "s"} overdue"
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = if (!summary.vaultConfigured) {
                                    "Pick one SAF folder to validate exports & create encrypted .lensbundle snapshots."
                                } else {
                                    "Tap to inspect backups older than ${state.settings.staleBackupDays} days."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        if (state.signingMismatchCount > 0) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${state.signingMismatchCount} app signing mismatch",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                "Check Settings → Signing Health. Mismatched certs block LensBridge IPC.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        if (state.alerts.isNotEmpty()) {
            item {
                SectionHeader(title = "Next 30 Days Timeline", trailing = "${state.alerts.size} active")
            }
            items(state.alerts.take(6), key = { "alert_${it.id}" }) { alert ->
                TimelineAlertCard(
                    alert = alert,
                    onOpen = {
                        val pkg = state.suiteItems.find { it.descriptor.id == alert.appId }?.installed?.packageName
                            ?: BuiltInSuite.byId(alert.appId)?.packageName
                        if (pkg != null) onLaunchApp(pkg)
                    },
                    onDismiss = { onDismissAlert(alert.id) }
                )
            }
        }

        item {
            SectionHeader(
                title = "Android Suite",
                trailing = "${androidApps.count { it.installed.isInstalled }} installed"
            )
        }

        items(androidApps, key = { it.descriptor.id }) { item ->
            SuiteAppCard(
                item = item,
                onClick = {
                    if (item.hasUpdate) onOpenUpdates()
                    else if (item.installed.isInstalled) onLaunchApp(item.installed.packageName)
                    else onOpenUpdates()
                },
                onLaunch = { onLaunchApp(item.installed.packageName) }
            )
        }

        if (wearApps.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                SectionHeader(title = "Wear OS Companions", trailing = "Galaxy Watch")
            }
            items(wearApps, key = { it.descriptor.id }) { item ->
                SuiteAppCard(
                    item = item,
                    onClick = onOpenUpdates,
                    onLaunch = null,
                    isWear = true
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.72f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SuiteAppCard(
    item: AppSuiteItem,
    onClick: () -> Unit,
    onLaunch: (() -> Unit)?,
    isWear: Boolean = false
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppMonogramBadge(name = item.descriptor.displayName, accentHex = item.descriptor.accentHex)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = item.descriptor.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isWear) {
                        Icon(
                            Icons.Default.Watch,
                            contentDescription = "Wear OS",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                val pulse = item.summary
                Text(
                    text = if (pulse != null && pulse.headline.isNotBlank()) {
                        if (pulse.metric.isNotBlank()) "${pulse.metric} · ${pulse.headline}" else pulse.headline
                    } else {
                        item.descriptor.subtitle
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (pulse != null && pulse.headline.isNotBlank()) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    when {
                        isWear -> StatusPill(
                            text = item.latestRelease?.tagName ?: "Watch APK",
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        item.installed.isInstalled -> StatusPill(
                            text = "v${item.installed.versionName ?: "?"}",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                        else -> StatusPill(
                            text = "Not installed",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val latestRel = item.latestRelease
                    if (item.hasUpdate && latestRel != null) {
                        StatusPill(
                            text = "→ ${latestRel.tagName}",
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    if (item.descriptor.hasBackupSupport && item.installed.isInstalled) {
                        val backup = item.latestBackup
                        val backupOk = backup != null &&
                            (backup.validationStatus == BackupValidationStatus.VALID ||
                                backup.validationStatus == BackupValidationStatus.ENCRYPTED_HEADER_OK)
                        when {
                            backupOk && !item.isBackupStale -> StatusPill(
                                text = "Backup ${item.backupAgeDays}d",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            item.isBackupStale -> StatusPill(
                                text = if (backup == null) "No backup" else "Stale ${item.backupAgeDays}d",
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }
            if (item.installed.isInstalled && onLaunch != null) {
                IconButton(onClick = onLaunch) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open ${item.descriptor.displayName}",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            } else if (item.hasUpdate) {
                IconButton(onClick = onClick) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = "Update ${item.descriptor.displayName}",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun TimelineAlertCard(
    alert: SuiteAlert,
    onOpen: () -> Unit,
    onDismiss: () -> Unit
) {
    val (bg, fg) = when (alert.severity) {
        AlertSeverity.URGENT -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        AlertSeverity.WARNING -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        AlertSeverity.INFO -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    val daysOut = ((alert.dueAtEpochMs - System.currentTimeMillis()) / 86_400_000L)
    val whenLabel = when {
        daysOut < 0 -> "${-daysOut}d overdue"
        daysOut == 0L -> "Today"
        daysOut == 1L -> "Tomorrow"
        else -> "In ${daysOut}d"
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = bg),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    alert.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${BuiltInSuite.byId(alert.appId)?.displayName ?: alert.appId} · $whenLabel${if (alert.detail.isNotBlank()) " · ${alert.detail}" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = fg.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = "Dismiss alert", tint = fg, modifier = Modifier.size(16.dp))
            }
        }
    }
}
