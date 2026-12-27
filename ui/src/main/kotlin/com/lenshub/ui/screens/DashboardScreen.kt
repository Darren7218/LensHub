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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lenshub.domain.logic.StoreFilter
import com.lenshub.domain.logic.StoreQuickFilter
import com.lenshub.domain.model.AlertSeverity
import com.lenshub.domain.model.AppCategory
import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.DiscoveredGitHubApp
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
    onLaunchApp: (String) -> Unit,
    onInstallItem: (AppSuiteItem) -> Unit,
    onPushWatchApk: (AppSuiteItem) -> Unit,
    onImportLocalApk: (preferredAppId: String?) -> Unit,
    onDiscoverGitHubApps: (String) -> Unit,
    onAddDiscoveredApp: (DiscoveredGitHubApp) -> Unit,
    onClearDiscoveredApps: () -> Unit
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<AppCategory?>(null) }
    var quickFilter by remember { mutableStateOf(StoreQuickFilter.ALL) }
    var showDiscoverDialog by remember { mutableStateOf(false) }

    val summary = state.dashboard
    val filteredItems = remember(state.suiteItems, searchQuery, selectedCategory, quickFilter) {
        StoreFilter.filterAndSort(state.suiteItems, searchQuery, selectedCategory, quickFilter)
    }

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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Darren's App Store",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = if (state.settings.offlineOnlyMode) {
                                    "Offline-only · local APKs & Vault active"
                                } else {
                                    "GitHub synced: ${formatRelativeAge(summary.lastReleaseCheckMs)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                            )
                        }
                        val healthScore = state.healthScore.score
                        StatusPill(
                            text = "Health $healthScore",
                            containerColor = when {
                                healthScore >= 85 -> MaterialTheme.colorScheme.primary
                                healthScore >= 60 -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.error
                            },
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "Tracked",
                            value = "${summary.installedCount}/${summary.totalSuiteCount}",
                            modifier = Modifier.weight(1f),
                            onClick = { quickFilter = StoreQuickFilter.INSTALLED }
                        )
                        MetricTile(
                            label = "Updates",
                            value = "${summary.updatesAvailableCount}",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenUpdates
                        )
                        MetricTile(
                            label = "Backups",
                            value = "${summary.validBackupsCount}/${summary.trackedBackupsCount}",
                            modifier = Modifier.weight(1f),
                            onClick = onOpenVault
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
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (state.isRefreshingReleases) "Syncing…" else "Sync", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { showDiscoverDialog = true },
                    enabled = !state.settings.offlineOnlyMode,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.Explore, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Discover", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { onImportLocalApk(null) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Import", maxLines = 1)
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                placeholder = { Text("Search apps, Legado, repos, packages…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                }
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(StoreQuickFilter.entries) { filter ->
                    FilterChip(
                        selected = quickFilter == filter,
                        onClick = { quickFilter = filter },
                        label = {
                            val suffix = if (filter == StoreQuickFilter.UPDATES && summary.updatesAvailableCount > 0) {
                                " (${summary.updatesAvailableCount})"
                            } else ""
                            Text("${filter.label}$suffix")
                        }
                    )
                }
                items(AppCategory.entries) { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = {
                            selectedCategory = if (selectedCategory == category) null else category
                        },
                        label = { Text(category.label) }
                    )
                }
            }
        }

        if (state.signingMismatchCount > 0) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSettings)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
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
                                "Check Settings → Signing Health. Different certs block LensBridge IPC.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        if (!summary.vaultConfigured || summary.staleBackupsCount > 0) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth().clickable {
                        if (summary.vaultConfigured) onOpenVault() else onOpenVault()
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.EnhancedEncryption, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (!summary.vaultConfigured) "Link LensVault folder"
                                else "${summary.staleBackupsCount} app backup${if (summary.staleBackupsCount == 1) "" else "s"} overdue",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = if (!summary.vaultConfigured) "Store *Lens & Legado backups in one encrypted vault."
                                else "Tap to scan or run 1-tap backup.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        if (summary.vaultConfigured) {
                            TextButton(onClick = onScanVault) { Text("Scan") }
                        }
                    }
                }
            }
        }

        if (state.alerts.isNotEmpty() && searchQuery.isBlank() && selectedCategory == null) {
            item {
                SectionHeader(title = "Upcoming Alerts", trailing = "${state.alerts.size} active")
            }
            items(state.alerts.take(3), key = { "alert_${it.id}" }) { alert ->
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    title = selectedCategory?.label ?: "Catalog",
                    trailing = "${filteredItems.size} app${if (filteredItems.size == 1) "" else "s"}"
                )
            }
            if (state.bridgeReadyCount > 0 && searchQuery.isBlank() && selectedCategory == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LensBridge linked: ${state.bridgeReadyCount} app${if (state.bridgeReadyCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(onClick = onRefreshPulses, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Refresh Pulses", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        if (filteredItems.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("No matching apps", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                        Text(
                            "Try clearing your filters, importing a local APK, or scanning GitHub.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                searchQuery = ""
                                selectedCategory = null
                                quickFilter = StoreQuickFilter.ALL
                            }) { Text("Reset") }
                            Button(onClick = { showDiscoverDialog = true }) { Text("Discover") }
                        }
                    }
                }
            }
        } else {
            items(filteredItems, key = { it.descriptor.id }) { item ->
                StoreAppCard(
                    item = item,
                    onCardClick = {
                        when {
                            item.hasUpdate -> onOpenUpdates()
                            item.installed.isInstalled && item.descriptor.platform == AppPlatform.ANDROID ->
                                onLaunchApp(item.installed.packageName)
                            item.descriptor.hasGitHubRepo -> onOpenUpdates()
                            else -> onImportLocalApk(item.descriptor.id)
                        }
                    },
                    onPrimaryAction = {
                        when {
                            item.hasUpdate -> onInstallItem(item)
                            item.descriptor.platform == AppPlatform.WEAR_OS && item.cachedApks.isNotEmpty() ->
                                onPushWatchApk(item)
                            item.installed.isInstalled && item.descriptor.platform == AppPlatform.ANDROID ->
                                onLaunchApp(item.installed.packageName)
                            item.selectedAsset != null -> onInstallItem(item)
                            else -> onImportLocalApk(item.descriptor.id)
                        }
                    }
                )
            }
        }

        if (summary.pendingExpensesCount > 0) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenBridge)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${summary.pendingExpensesCount} pending bridged expense${if (summary.pendingExpensesCount == 1) "" else "s"}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text("Open Bridge →", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showDiscoverDialog) {
        DiscoverGitHubDialog(
            defaultOwner = state.settings.githubDiscoverOwner,
            discovered = state.discoveredApps,
            isLoading = state.isDiscoveringApps,
            onScan = onDiscoverGitHubApps,
            onAdd = onAddDiscoveredApp,
            onDismiss = {
                showDiscoverDialog = false
                onClearDiscoveredApps()
            }
        )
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
private fun StoreAppCard(
    item: AppSuiteItem,
    onCardClick: () -> Unit,
    onPrimaryAction: () -> Unit
) {
    val isWear = item.descriptor.platform == AppPlatform.WEAR_OS
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onCardClick)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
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
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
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
                    StatusPill(
                        text = item.descriptor.category.label,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    when {
                        item.installed.isInstalled -> StatusPill(
                            text = "v${item.installed.versionName ?: "?"}",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                        item.descriptor.localApkHint.isNotBlank() -> StatusPill(
                            text = if (item.cachedApks.isNotEmpty()) "Cached" else "Local APK",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        else -> StatusPill(
                            text = item.latestRelease?.tagName ?: "Not installed",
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
                        if (backupOk && !item.isBackupStale) {
                            StatusPill(
                                text = "Bk ${item.backupAgeDays}d",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        } else if (item.isBackupStale) {
                            StatusPill(
                                text = if (backup == null) "No bk" else "Stale ${item.backupAgeDays}d",
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            when {
                item.hasUpdate -> Button(
                    onClick = onPrimaryAction,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Update", style = MaterialTheme.typography.labelMedium)
                }
                isWear && item.cachedApks.isNotEmpty() -> FilledTonalButton(
                    onClick = onPrimaryAction,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Push", style = MaterialTheme.typography.labelMedium)
                }
                item.installed.isInstalled && !isWear -> IconButton(onClick = onPrimaryAction) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = "Open ${item.descriptor.displayName}",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                item.selectedAsset != null -> FilledTonalButton(
                    onClick = onPrimaryAction,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Get", style = MaterialTheme.typography.labelMedium)
                }
                else -> OutlinedButton(
                    onClick = onPrimaryAction,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("APK", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun DiscoverGitHubDialog(
    defaultOwner: String,
    discovered: List<DiscoveredGitHubApp>,
    isLoading: Boolean,
    onScan: (String) -> Unit,
    onAdd: (DiscoveredGitHubApp) -> Unit,
    onDismiss: () -> Unit
) {
    var ownerInput by rememberSaveable { mutableStateOf(defaultOwner.ifBlank { "Darren7218" }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Discover GitHub Apps") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Scan any GitHub user/org for repositories publishing APK releases (including forks like Legado).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = ownerInput,
                        onValueChange = { ownerInput = it },
                        singleLine = true,
                        label = { Text("GitHub owner") },
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onScan(ownerInput) },
                        enabled = !isLoading && ownerInput.isNotBlank()
                    ) {
                        Text("Scan")
                    }
                }
                if (isLoading) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Checking releases for APKs…", style = MaterialTheme.typography.bodySmall)
                    }
                } else if (discovered.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(discovered, key = { "${it.owner}/${it.repo}" }) { repo ->
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                repo.repo,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (repo.isFork) {
                                                StatusPill(
                                                    text = "FORK",
                                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                            }
                                        }
                                        Text(
                                            "${repo.latestTag} · ${repo.apkAssets.size} APK${if (repo.apkAssets.size == 1) "" else "s"}${if (repo.description.isNotBlank()) " · ${repo.description}" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    if (repo.alreadyTracked) {
                                        FilledTonalButton(
                                            onClick = {},
                                            enabled = false,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Added", style = MaterialTheme.typography.labelSmall)
                                        }
                                    } else {
                                        Button(
                                            onClick = { onAdd(repo) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Add", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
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
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)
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
