package com.lenshub.ui.screens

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
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.lenshub.domain.model.BackupArtifact
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.RestoreStep
import com.lenshub.domain.model.SuiteBackupStepStatus
import com.lenshub.ui.components.AppMonogramBadge
import com.lenshub.ui.components.EmptyStateCard
import com.lenshub.ui.components.QrCodeView
import com.lenshub.ui.components.SectionHeader
import com.lenshub.ui.components.StatusPill
import com.lenshub.ui.components.formatBytes
import com.lenshub.ui.components.formatRelativeAge
import com.lenshub.ui.state.LensHubUiState

@Composable
fun VaultScreen(
    state: LensHubUiState,
    onPickVaultFolder: () -> Unit,
    onPickMirrorFolder: () -> Unit,
    onMirrorLatestBundle: () -> Unit,
    onScanVault: () -> Unit,
    onBackupEntireSuite: () -> Unit,
    onPruneOldBackups: () -> Unit,
    onVerifyIntegrity: () -> Unit,
    onCompareBackups: (String) -> Unit,
    onDismissBackupDiff: () -> Unit,
    onRevealRecoveryKey: () -> Unit,
    onHideRecoveryKey: () -> Unit,
    onAcknowledgeRecoveryKey: () -> Unit,
    onRotateRecoveryKey: () -> Unit,
    onExportRecoveryKit: () -> Unit,
    onClearBackupProgress: () -> Unit,
    onRequestCreateBundle: (CharArray) -> Unit,
    onRequestOpenBundle: (CharArray) -> Unit,
    onGuidedRestoreStep: (RestoreStep) -> Unit,
    onToggleRestoreStep: (RestoreStep) -> Unit,
    onClearRestoreChecklist: () -> Unit,
    onLaunchApp: (String) -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var showOpenDialog by remember { mutableStateOf(false) }
    var artifactFilter by remember { mutableStateOf("ALL") }

    state.activeRecoveryKey?.let { recKey ->
        AlertDialog(
            onDismissRequest = onHideRecoveryKey,
            icon = { Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Emergency Recovery Kit") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Save this Recovery Key offline (password manager or paper). It decrypts your unattended auto-bundles on a new phone or Windows PC.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    QrCodeView(payload = recKey, size = 156.dp)
                    Text(
                        recKey,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(recKey)) }) { Text("Copy") }
                        OutlinedButton(onClick = onExportRecoveryKit) { Text("Export .txt") }
                        TextButton(onClick = onRotateRecoveryKey) { Text("Rotate") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onAcknowledgeRecoveryKey(); onHideRecoveryKey() }) {
                    Text("I Saved It")
                }
            },
            dismissButton = {
                TextButton(onClick = onHideRecoveryKey) { Text("Close") }
            }
        )
    }

    state.latestBackupDiff?.let { diff ->
        AlertDialog(
            onDismissRequest = onDismissBackupDiff,
            title = { Text("Snapshot Diff · ${BuiltInSuite.byId(diff.appId)?.displayName ?: diff.appId}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("New: ${diff.newerFile}", style = MaterialTheme.typography.labelSmall)
                    Text("Old: ${diff.olderFile}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val deltaSign = if (diff.sizeDeltaBytes >= 0) "+" else "-"
                    Text(
                        "Size delta: $deltaSign${formatBytes(kotlin.math.abs(diff.sizeDeltaBytes))}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    if (diff.schemaChanged) {
                        Text("Schema: ${diff.olderSchema ?: "?"} → ${diff.newerSchema ?: "?"}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                    diff.itemDeltaLines.forEach { line ->
                        Text("• $line", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismissBackupDiff) { Text("Close") } }
        )
    }

    if (showCreateDialog) {
        BundlePasswordDialog(
            title = "Encrypt Migration Bundle",
            subtitle = "Creates a single AES-256-GCM .lensbundle with the latest verified backup for each app.",
            requireConfirmation = true,
            confirmLabel = "Choose Save Location",
            onDismiss = { showCreateDialog = false },
            onConfirm = { chars ->
                showCreateDialog = false
                onRequestCreateBundle(chars)
            }
        )
    }

    if (showOpenDialog) {
        BundlePasswordDialog(
            title = "Unlock .lensbundle Archive",
            subtitle = "Enter the passphrase to authenticate and extract each app's backup into LensVault/restore/.",
            requireConfirmation = false,
            confirmLabel = "Select Bundle File",
            onDismiss = { showOpenDialog = false },
            onConfirm = { chars ->
                showOpenDialog = false
                onRequestOpenBundle(chars)
            }
        )
    }

    val validLatestCount = state.artifacts
        .filter {
            it.appId != null &&
                (it.validationStatus == BackupValidationStatus.VALID ||
                    it.validationStatus == BackupValidationStatus.ENCRYPTED_HEADER_OK)
        }
        .mapNotNull { it.appId }
        .distinct()
        .size

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.settings.vaultDisplayName ?: "No LensVault Folder Linked",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = if (state.settings.vaultTreeUri != null) {
                                    "${state.artifacts.size} artifact${if (state.artifacts.size == 1) "" else "s"} indexed · $validLatestCount app${if (validLatestCount == 1) "" else "s"} ready"
                                } else {
                                    "Pick Documents/LensVault (synced with PC/OneDrive/Syncthing)."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onPickVaultFolder) {
                            Text(if (state.settings.vaultTreeUri != null) "Change Folder" else "Select Folder")
                        }
                        if (state.settings.vaultTreeUri != null) {
                            OutlinedButton(onClick = onScanVault, enabled = !state.isScanningVault) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (state.isScanningVault) "Scanning…" else "Scan")
                            }
                        }
                    }
                    if (state.isScanningVault || state.isWorkingOnBundle) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.bridgeReadyCount > 0 && state.settings.vaultTreeUri != null) {
                    Button(
                        onClick = onBackupEntireSuite,
                        enabled = !state.isWorkingOnBundle && !state.isScanningVault,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Back Up Entire Suite (1-Tap)")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { showCreateDialog = true },
                        enabled = validLatestCount > 0 && !state.isWorkingOnBundle,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Export Bundle", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showOpenDialog = true },
                        enabled = state.settings.vaultTreeUri != null && !state.isWorkingOnBundle,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open Bundle", maxLines = 1)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onRevealRecoveryKey) { Text("Recovery Kit") }
                    OutlinedButton(onClick = onVerifyIntegrity, enabled = state.settings.vaultTreeUri != null && !state.isWorkingOnBundle) { Text("Bit-Rot Check") }
                    OutlinedButton(onClick = onPickMirrorFolder) {
                        Text(if (state.settings.secondaryMirrorUri != null) "Change Mirror" else "Link 3-2-1 Mirror")
                    }
                    if (state.settings.secondaryMirrorUri != null) {
                        FilledTonalButton(onClick = onMirrorLatestBundle, enabled = !state.isWorkingOnBundle) { Text("Mirror Now") }
                    }
                }
                if (state.settings.autoPackAutoBundle && !state.settings.recoveryKeyAcknowledged) {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "Save your Auto-Bundle Recovery Key so snapshots stay recoverable on a new phone.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onRevealRecoveryKey) { Text("View", color = MaterialTheme.colorScheme.onErrorContainer) }
                        }
                    }
                }
                if (state.settings.lastIntegritySummary.isNotBlank()) {
                    Text(
                        "Integrity drill: ${state.settings.lastIntegritySummary} (${formatRelativeAge(state.settings.lastIntegrityCheckMs)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (state.suiteBackupProgress.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Suite Backup Progress",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            TextButton(onClick = onClearBackupProgress) {
                                Text("Dismiss", color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                        state.suiteBackupProgress.forEach { p ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                when (p.status) {
                                    SuiteBackupStepStatus.SUCCEEDED -> Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    SuiteBackupStepStatus.FAILED -> Icon(
                                        Icons.Default.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    SuiteBackupStepStatus.TRIGGERED -> Icon(
                                        Icons.Default.Refresh,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        p.displayName,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        if (p.bytesWritten > 0) "${p.message} (${formatBytes(p.bytesWritten)})" else p.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.restoreSteps.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Guided Restore Checklist",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            TextButton(onClick = onClearRestoreChecklist) {
                                Text("Clear", color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        Text(
                            "Files extracted to LensVault/restore/<app>/. Check off each app after importing inside it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        state.restoreSteps.forEach { step ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = step.completed,
                                    onCheckedChange = { onToggleRestoreStep(step) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${step.displayName} · ${step.extractedFileName}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        step.summary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (step.packageName.isNotBlank()) {
                                    IconButton(onClick = { onGuidedRestoreStep(step) }) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = "Restore ${step.displayName}",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (state.storageBuckets.isNotEmpty()) {
            item {
                val totalBytes = state.storageBuckets.sumOf { it.bytes }.coerceAtLeast(1L)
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
                            Text(
                                "Storage Breakdown · ${formatBytes(totalBytes)}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            TextButton(onClick = onPruneOldBackups) {
                                Text("Prune (keep ${state.settings.autoBackupRetentionCount})")
                            }
                        }
                        state.storageBuckets.forEach { bucket ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("${bucket.label} (${bucket.fileCount})", style = MaterialTheme.typography.labelSmall)
                                    Text(formatBytes(bucket.bytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                LinearProgressIndicator(
                                    progress = { (bucket.bytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }

        val statefulItems = state.suiteItems.filter { it.descriptor.hasBackupSupport }
        item {
            SectionHeader(
                title = "Per-App Backup Health",
                trailing = "Stale > ${state.settings.staleBackupDays}d"
            )
        }
        items(statefulItems, key = { "health_${it.descriptor.id}" }) { item ->
            val latest = item.latestBackup
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppMonogramBadge(
                        name = item.descriptor.displayName,
                        accentHex = item.descriptor.accentHex,
                        size = 38.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            item.descriptor.displayName,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = latest?.summary ?: "No export detected in LensVault yet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    val pillColors = when {
                        latest == null -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
                        latest.validationStatus == BackupValidationStatus.INVALID ->
                            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                        item.isBackupStale ->
                            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                    }
                    val pillText = when {
                        latest == null -> "Missing"
                        latest.validationStatus == BackupValidationStatus.INVALID -> "Invalid"
                        else -> formatRelativeAge(latest.lastModifiedMs)
                    }
                    StatusPill(text = pillText, containerColor = pillColors.first, contentColor = pillColors.second)
                    if (state.artifacts.count { it.appId == item.descriptor.id } >= 2) {
                        TextButton(
                            onClick = { onCompareBackups(item.descriptor.id) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) { Text("Diff") }
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Indexed Artifacts", trailing = "${state.artifacts.size} files")
        }
        item {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("ALL" to "All", "VALID" to "Verified", "ENCRYPTED" to "Encrypted", "INVALID" to "Invalid").forEach { (key, label) ->
                    FilterChip(selected = artifactFilter == key, onClick = { artifactFilter = key }, label = { Text(label) })
                }
            }
        }

        val visibleArtifacts = state.artifacts.filter { art ->
            when (artifactFilter) {
                "VALID" -> art.validationStatus == BackupValidationStatus.VALID
                "ENCRYPTED" -> art.isEncrypted
                "INVALID" -> art.validationStatus == BackupValidationStatus.INVALID
                else -> true
            }
        }
        if (visibleArtifacts.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Default.Archive,
                    title = if (state.settings.vaultTreeUri == null) "No Vault Selected" else "No Matching Backups",
                    body = "Export backups from MoneyLens (.moneylens/.zip), CarLens (.zip/CLENC1), DealLens (.json), CareerLens (.json), BatteryLens (.json), or Legado (.zip) into your LensVault folder and tap Scan."
                )
            }
        } else {
            items(visibleArtifacts, key = { it.id }) { artifact ->
                ArtifactCard(artifact)
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ArtifactCard(artifact: BackupArtifact) {
    val desc = artifact.appId?.let { BuiltInSuite.byId(it) }
    val (bg, fg, label) = when (artifact.validationStatus) {
        BackupValidationStatus.VALID -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            "Verified"
        )
        BackupValidationStatus.ENCRYPTED_HEADER_OK -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            "Encrypted OK"
        )
        BackupValidationStatus.INVALID -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            "Invalid"
        )
        BackupValidationStatus.UNSUPPORTED -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "Unknown"
        )
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = artifact.fileName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                StatusPill(text = label, containerColor = bg, contentColor = fg)
            }
            Text(
                text = artifact.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${desc?.displayName ?: "Unclassified"} · ${formatBytes(artifact.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "SHA ${artifact.sha256.take(10)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@Composable
private fun BundlePasswordDialog(
    title: String,
    subtitle: String,
    requireConfirmation: Boolean,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var pass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val validLength = pass.length >= 8
    val matches = !requireConfirmation || pass == confirm

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("Passphrase (min 8 chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (requireConfirmation) {
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it },
                        label = { Text("Confirm passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        isError = confirm.isNotEmpty() && !matches,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(pass.toCharArray()) },
                enabled = validLength && matches
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
