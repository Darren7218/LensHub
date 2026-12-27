package com.lenshub.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.ReleaseChannel
import com.lenshub.domain.model.ShizukuAvailability
import com.lenshub.domain.model.SigningHealthStatus
import com.lenshub.ui.components.QrCodeView
import com.lenshub.ui.components.SectionHeader
import com.lenshub.ui.components.StatusPill
import com.lenshub.ui.components.formatRelativeAge
import com.lenshub.ui.state.LensHubUiState

@Composable
fun SettingsScreen(
    state: LensHubUiState,
    onSetOfflineOnly: (Boolean) -> Unit,
    onSetIncludePrereleases: (Boolean) -> Unit,
    onSetStaleDays: (Int) -> Unit,
    onSetAutoCheckHours: (Int) -> Unit,
    onSetBiometricLock: (Boolean) -> Unit,
    onSetHideWidgetSummaries: (Boolean) -> Unit,
    onSetFlagSecure: (Boolean) -> Unit,
    onSetAppLockTimeout: (Int) -> Unit,
    onSetAutoForwardExpenses: (Boolean) -> Unit,
    onSetAutoBackupEnabled: (Boolean) -> Unit,
    onSetAutoBackupIntervalDays: (Int) -> Unit,
    onSetAutoBackupRetention: (Int) -> Unit,
    onSetAutoPackAutoBundle: (Boolean) -> Unit,
    onSetUseShizuku: (Boolean) -> Unit,
    onRequestShizukuPermission: () -> Unit,
    onSetDynamicColor: (Boolean) -> Unit,
    onToggleLanSync: () -> Unit,
    onClearAllApkCache: () -> Unit,
    onClearAuditLog: () -> Unit,
    onExportAuditLog: () -> Unit,
    onSavePat: (String) -> Unit,
    onClearPat: () -> Unit,
    onUpdateAppRepo: (String, String, String) -> Unit,
    onUpdateAppChannelAndFilter: (String, ReleaseChannel, String) -> Unit,
    onAddCustomApp: (String, String, String, String, AppPlatform) -> Unit,
    onDeleteCustomApp: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var showPatDialog by remember { mutableStateOf(false) }
    var showAddAppDialog by remember { mutableStateOf(false) }
    var showAuditDialog by remember { mutableStateOf(false) }
    var editRepoTarget by remember { mutableStateOf<LensAppDescriptor?>(null) }

    if (showPatDialog) {
        var token by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPatDialog = false },
            icon = { Icon(Icons.Default.Key, contentDescription = null) },
            title = { Text("GitHub Personal Access Token") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Optional. Encrypted in Android Keystore and only sent to api.github.com (never forwarded to CDN downloads). Raises rate limits and enables private *Lens repos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        label = { Text("github_pat_… or ghp_…") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showPatDialog = false; onSavePat(token) }, enabled = token.isNotBlank()) {
                    Text("Save Securely")
                }
            },
            dismissButton = { TextButton(onClick = { showPatDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAuditDialog) {
        var catFilter by remember { mutableStateOf("ALL") }
        var failOnly by remember { mutableStateOf(false) }
        val filteredEvents = state.auditEvents.filter { ev ->
            (catFilter == "ALL" || ev.category.equals(catFilter, ignoreCase = true)) && (!failOnly || !ev.success)
        }
        AlertDialog(
            onDismissRequest = { showAuditDialog = false },
            title = { Text("Audit Log (${filteredEvents.size}/${state.auditEvents.size})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ALL", "updater", "backup", "vault", "bridge", "security", "lan_sync").forEach { c ->
                            FilterChip(selected = catFilter == c, onClick = { catFilter = c }, label = { Text(c) })
                        }
                        FilterChip(selected = failOnly, onClick = { failOnly = !failOnly }, label = { Text("Errors") })
                    }
                    if (filteredEvents.isEmpty()) {
                        Text("No matching events recorded.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        filteredEvents.take(60).forEach { ev ->
                            Card(
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (ev.success) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.errorContainer
                                )
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                                    Text(
                                        "${ev.action} · ${formatRelativeAge(ev.timestampMs)}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        "${ev.category}${if (ev.appId.isNotBlank()) "/${ev.appId}" else ""}${if (ev.detail.isNotBlank()) " — ${ev.detail}" else ""}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onExportAuditLog) { Text("Export JSON") } },
            dismissButton = {
                Row {
                    TextButton(onClick = onClearAuditLog) { Text("Clear") }
                    TextButton(onClick = { showAuditDialog = false }) { Text("Close") }
                }
            }
        )
    }

    if (showAddAppDialog) {
        var name by remember { mutableStateOf("") }
        var pkg by remember { mutableStateOf("") }
        var owner by remember { mutableStateOf("Darren7218") }
        var repo by remember { mutableStateOf("") }
        var platform by remember { mutableStateOf(AppPlatform.ANDROID) }

        AlertDialog(
            onDismissRequest = { showAddAppDialog = false },
            title = { Text("Add *Lens App") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name (e.g. DocLens)") }, singleLine = true)
                    OutlinedTextField(value = pkg, onValueChange = { pkg = it }, label = { Text("Package ID (e.g. com.doclens.app)") }, singleLine = true)
                    OutlinedTextField(value = owner, onValueChange = { owner = it }, label = { Text("GitHub Owner") }, singleLine = true)
                    OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("GitHub Repo") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = platform == AppPlatform.ANDROID, onClick = { platform = AppPlatform.ANDROID }, label = { Text("Android") })
                        FilterChip(selected = platform == AppPlatform.WEAR_OS, onClick = { platform = AppPlatform.WEAR_OS }, label = { Text("Wear OS") })
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showAddAppDialog = false; onAddCustomApp(name, pkg, owner, repo, platform) }, enabled = name.isNotBlank() && pkg.isNotBlank()) {
                    Text("Add")
                }
            },
            dismissButton = { TextButton(onClick = { showAddAppDialog = false }) { Text("Cancel") } }
        )
    }

    editRepoTarget?.let { target ->
        var owner by remember(target.id) { mutableStateOf(target.githubOwner) }
        var repo by remember(target.id) { mutableStateOf(target.githubRepo) }
        var channel by remember(target.id) { mutableStateOf(target.channel) }
        var filterRegex by remember(target.id) { mutableStateOf(target.assetFilterRegex) }
        AlertDialog(
            onDismissRequest = { editRepoTarget = null },
            title = { Text("Repo & Channel · ${target.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = owner, onValueChange = { owner = it }, label = { Text("Owner") }, singleLine = true)
                    OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text("Repository") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = channel == ReleaseChannel.STABLE, onClick = { channel = ReleaseChannel.STABLE }, label = { Text("Stable") })
                        FilterChip(selected = channel == ReleaseChannel.PRERELEASE, onClick = { channel = ReleaseChannel.PRERELEASE }, label = { Text("Prerelease") })
                    }
                    OutlinedTextField(value = filterRegex, onValueChange = { filterRegex = it }, label = { Text("Asset regex (optional, e.g. arm64)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    editRepoTarget = null
                    onUpdateAppRepo(target.id, owner, repo)
                    onUpdateAppChannelAndFilter(target.id, channel, filterRegex)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editRepoTarget = null }) { Text("Cancel") } }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SectionHeader(title = "Updater & Network") }
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToggleRow("Offline-only mode", "Block all GitHub API & APK network requests", state.settings.offlineOnlyMode, onSetOfflineOnly)
                    ToggleRow("Include prereleases", "Allow preview, beta, and RC GitHub tags", state.settings.includePrereleases, onSetIncludePrereleases)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Auto-check interval (ETag 304)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium))
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Off", 12 to "12h", 24 to "24h", 72 to "72h").forEach { (hours, label) ->
                                FilterChip(selected = state.settings.autoCheckUpdatesHours == hours, onClick = { onSetAutoCheckHours(hours) }, label = { Text(label) })
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("GitHub PAT", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium))
                            Text(
                                if (state.settings.hasGitHubPat) "Stored encrypted in Keystore" else "Not configured (public repos only)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (state.settings.hasGitHubPat) OutlinedButton(onClick = onClearPat) { Text("Clear") }
                            Button(onClick = { showPatDialog = true }) { Text(if (state.settings.hasGitHubPat) "Replace" else "Add") }
                        }
                    }
                    OutlinedButton(onClick = onClearAllApkCache, modifier = Modifier.fillMaxWidth()) {
                        Text("Clear Cached APKs")
                    }
                    val shizukuSub = when (state.shizukuStatus) {
                        ShizukuAvailability.READY -> "Shizuku running & authorized — silent batch updates ready"
                        ShizukuAvailability.PERMISSION_REQUIRED -> "Shizuku running — tap Grant below"
                        ShizukuAvailability.NOT_RUNNING -> "Shizuku installed but not started"
                        ShizukuAvailability.NOT_INSTALLED -> "Optional — falls back to standard PackageInstaller"
                    }
                    ToggleRow("Use Shizuku for silent updates", shizukuSub, state.settings.useShizukuIfAvailable, onSetUseShizuku)
                    if (state.settings.useShizukuIfAvailable && state.shizukuStatus == ShizukuAvailability.PERMISSION_REQUIRED) {
                        OutlinedButton(onClick = onRequestShizukuPermission, modifier = Modifier.fillMaxWidth()) {
                            Text("Grant Shizuku Permission")
                        }
                    }
                }
            }
        }

        item { SectionHeader(title = "Automation (lens-bridge-v2)") }
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToggleRow("Scheduled suite auto-backup", "Runs while charging + battery not low", state.settings.autoBackupEnabled, onSetAutoBackupEnabled)
                    if (state.settings.autoBackupEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Backup interval", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1 to "Daily", 3 to "3d", 7 to "Weekly").forEach { (d, label) ->
                                    FilterChip(selected = state.settings.autoBackupIntervalDays == d, onClick = { onSetAutoBackupIntervalDays(d) }, label = { Text(label) })
                                }
                            }
                        }
                    }
                    ToggleRow("Auto-pack .lensbundle", "Encrypt latest snapshot using Keystore auto-key", state.settings.autoPackAutoBundle, onSetAutoPackAutoBundle)
                    ToggleRow("Auto-forward bridged expenses", "Send incoming DealLens/CarLens shares straight to MoneyLens", state.settings.autoForwardExpenses, onSetAutoForwardExpenses)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Rolling retention per app", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(3, 5, 10).forEach { count ->
                                FilterChip(selected = state.settings.autoBackupRetentionCount == count, onClick = { onSetAutoBackupRetention(count) }, label = { Text("Keep $count") })
                            }
                        }
                    }
                }
            }
        }

        item { SectionHeader(title = "LAN Sync (Windows PC · lensdeck)") }
        item {
            val lan = state.lanSyncState
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = if (lan.running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Wifi, contentDescription = null)
                            Column {
                                Text("Local Wi-Fi Sync", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                Text(lan.statusMessage, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Button(onClick = onToggleLanSync) {
                            Text(if (lan.running) "Stop" else "Start")
                        }
                    }
                    if (lan.running) {
                        val qrPayload = """{"url":"${lan.baseUrl}","pin":"${lan.pin}","sha":"${lan.certFingerprintSha256.take(24)}"}"""
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            QrCodeView(payload = qrPayload, size = 124.dp)
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "URL: ${lan.baseUrl}\nPIN: ${lan.pin}\nTLS: ${lan.certFingerprintSha256.take(14)}…",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                                )
                                Text(
                                    "Open URL in browser for Web Console, or use lensdeck (auto-stops 10m idle).",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        val cmd = "pwsh ./tools/lensdeck.ps1 pull-vault -PhoneUrl \"${lan.baseUrl}\" -Pin \"${lan.pin}\""
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(cmd))
                            onShowMessage("Copied lensdeck pull-vault command.")
                        }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Copy lensdeck Command")
                        }
                    }
                }
            }
        }

        item { SectionHeader(title = "Vault, Privacy & Security") }
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ToggleRow("Biometric gate for .lensbundle", "Require fingerprint or PIN before creating/unlocking bundles", state.settings.biometricLockForBundles, onSetBiometricLock)
                    ToggleRow("Hide widget financial/career details", "Mask MoneyLens & CareerLens pulses on home-screen widgets", state.settings.hideWidgetSummaries, onSetHideWidgetSummaries)
                    ToggleRow("Block screenshots (FLAG_SECURE)", "Prevent recents thumbnails and captures inside LensHub", state.settings.flagSecureEnabled, onSetFlagSecure)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("App lock timeout", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Off", 1 to "1m", 5 to "5m", 15 to "15m").forEach { (m, label) ->
                                FilterChip(selected = state.settings.appLockTimeoutMinutes == m, onClick = { onSetAppLockTimeout(m) }, label = { Text(label) })
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Stale backup threshold", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium))
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(3, 7, 14, 30).forEach { days ->
                                FilterChip(selected = state.settings.staleBackupDays == days, onClick = { onSetStaleDays(days) }, label = { Text("${days}d") })
                            }
                        }
                    }
                    OutlinedButton(onClick = { showAuditDialog = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("View Audit Log (${state.auditEvents.size} events)")
                    }
                }
            }
        }

        item { SectionHeader(title = "Signing Health Auditor") }
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.signingAudits.filter { it.status != SigningHealthStatus.NOT_INSTALLED }.forEach { audit ->
                        val (bg, fg, label) = when (audit.status) {
                            SigningHealthStatus.MATCHES_HUB -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, "Matched")
                            SigningHealthStatus.MISMATCH -> Triple(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer, "Mismatch")
                            else -> Triple(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurfaceVariant, "Unknown")
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(audit.displayName, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium))
                                audit.installedSha256?.let {
                                    Text(it.take(16) + "…", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.outline)
                                }
                            }
                            StatusPill(text = label, containerColor = bg, contentColor = fg)
                        }
                    }
                    if (state.signingAudits.none { it.status != SigningHealthStatus.NOT_INSTALLED }) {
                        Text("No other *Lens apps detected yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item { SectionHeader(title = "Appearance") }
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    ToggleRow("Dynamic Color (Material You)", "Follow wallpaper palette on Android 12+", state.settings.dynamicColor, onSetDynamicColor)
                }
            }
        }

        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                SectionHeader(title = "Suite Registry (${state.suiteItems.size})", modifier = Modifier.weight(1f))
                TextButton(onClick = { showAddAppDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Add App")
                }
            }
        }

        items(state.suiteItems, key = { "reg_${it.descriptor.id}" }) { item ->
            val desc = item.descriptor
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(desc.displayName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                            if (!desc.isBuiltIn) {
                                StatusPill("Custom", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                        Text(desc.packageName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if (desc.hasGitHubRepo) desc.fullRepo else "No GitHub repo linked", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { editRepoTarget = desc }) { Icon(Icons.Default.Edit, contentDescription = "Edit GitHub repo") }
                    if (!desc.isBuiltIn) {
                        IconButton(onClick = { onDeleteCustomApp(desc.id) }) { Icon(Icons.Default.Delete, contentDescription = "Delete custom app") }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
