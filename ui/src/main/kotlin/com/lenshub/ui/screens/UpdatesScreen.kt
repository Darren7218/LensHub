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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lenshub.domain.logic.AdbCommandBuilder
import com.lenshub.domain.logic.ChecksumParser
import com.lenshub.domain.logic.MarkdownBlock
import com.lenshub.domain.logic.MarkdownLines
import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.CachedApkInfo
import com.lenshub.domain.model.InstallProgressState
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseInfo
import com.lenshub.domain.model.UpdateQueueStatus
import com.lenshub.ui.components.AppMonogramBadge
import com.lenshub.ui.components.SectionHeader
import com.lenshub.ui.components.StatusPill
import com.lenshub.ui.components.formatBytes
import com.lenshub.ui.state.LensHubUiState

@Composable
fun UpdatesScreen(
    state: LensHubUiState,
    onRefreshAll: () -> Unit,
    onUpdateAll: () -> Unit,
    onSkipQueueItem: (String) -> Unit,
    onCancelQueue: () -> Unit,
    onInstallItem: (AppSuiteItem, ReleaseAsset?, ReleaseInfo?) -> Unit,
    onInstallCached: (LensAppDescriptor, CachedApkInfo) -> Unit,
    onDeleteCached: (CachedApkInfo) -> Unit,
    onPushWatchApk: (AppSuiteItem) -> Unit,
    onOpenHistory: (LensAppDescriptor) -> Unit,
    onCloseHistory: () -> Unit,
    onProceedSignatureMismatch: () -> Unit,
    onDismissInstallState: () -> Unit,
    onRequestInstallPermission: () -> Unit,
    onUpdateWatchAdbAddress: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var notesItem by remember { mutableStateOf<AppSuiteItem?>(null) }
    var rollbackItem by remember { mutableStateOf<AppSuiteItem?>(null) }
    var assetPickerItem by remember { mutableStateOf<AppSuiteItem?>(null) }
    var watchAddrDraft by remember(state.settings.watchAdbAddress) {
        mutableStateOf(state.settings.watchAdbAddress)
    }

    val androidApps = state.suiteItems.filter { it.descriptor.platform == AppPlatform.ANDROID }
    val wearApps = state.suiteItems.filter { it.descriptor.platform == AppPlatform.WEAR_OS }
    val installState = state.installState

    if (installState is InstallProgressState.SignatureMismatch) {
        AlertDialog(
            onDismissRequest = onDismissInstallState,
            icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Signing Key Mismatch") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "The downloaded APK (${installState.assetName}) is signed with a different key than the installed app. Android will block updating in place until the old app is uninstalled."
                    )
                    Text(
                        "Back up the app's data into your Vault before uninstalling.",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        "Installed: ${installState.installedSha256.take(20)}…\nArchive:   ${installState.archiveSha256.take(20)}…",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onProceedSignatureMismatch) {
                    Text("Attempt Anyway", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                Button(onClick = onDismissInstallState) { Text("Cancel") }
            }
        )
    }

    notesItem?.let { item ->
        val rel = item.latestRelease
        if (rel != null) {
            AlertDialog(
                onDismissRequest = { notesItem = null },
                title = { Text("${item.descriptor.displayName} ${rel.tagName}") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (rel.publishedAtIso.isNotBlank()) {
                            Text(
                                "Published: ${rel.publishedAtIso.take(10)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        val blocks = remember(rel.body) { MarkdownLines.parse(rel.body) }
                        if (blocks.isEmpty()) {
                            Text("No release notes provided.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            blocks.forEach { block ->
                                when (block) {
                                    is MarkdownBlock.Heading -> Text(
                                        block.text,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.padding(top = 6.dp)
                                    )
                                    is MarkdownBlock.Bullet -> Text("• ${block.text}", style = MaterialTheme.typography.bodySmall)
                                    is MarkdownBlock.CodeLine -> Text(
                                        block.text,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                                    )
                                    is MarkdownBlock.Paragraph -> Text(block.text, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { notesItem = null }) { Text("Close") }
                }
            )
        }
    }

    assetPickerItem?.let { item ->
        val rel = item.latestRelease
        if (rel != null) {
            AlertDialog(
                onDismissRequest = { assetPickerItem = null },
                title = { Text("Pick APK · ${rel.tagName}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rel.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }.forEach { asset ->
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(asset.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(formatBytes(asset.sizeBytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    TextButton(onClick = {
                                        assetPickerItem = null
                                        onInstallItem(item, asset, rel)
                                    }) { Text("Use") }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { assetPickerItem = null }) { Text("Close") } }
            )
        }
    }

    if (state.releaseHistoryAppId != null) {
        val histItem = state.suiteItems.find { it.descriptor.id == state.releaseHistoryAppId }
        AlertDialog(
            onDismissRequest = onCloseHistory,
            title = { Text("History · ${histItem?.descriptor?.displayName ?: state.releaseHistoryAppId}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.isLoadingHistory) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else if (state.releaseHistory.isEmpty()) {
                        Text("No prior releases found.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        state.releaseHistory.forEach { rel ->
                            val apkCount = rel.assets.count { it.name.endsWith(".apk", true) }
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(rel.tagName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                                        Text(
                                            "${rel.publishedAtIso.take(10)} · $apkCount APK(s)${if (rel.isPrerelease) " · pre" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (histItem != null && apkCount > 0) {
                                        TextButton(onClick = {
                                            onCloseHistory()
                                            onInstallItem(histItem, null, rel)
                                        }) { Text("Install") }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = onCloseHistory) { Text("Close") } }
        )
    }

    rollbackItem?.let { item ->
        AlertDialog(
            onDismissRequest = { rollbackItem = null },
            title = { Text("Cached APKs · ${item.descriptor.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "DarrenHub keeps the last 2 verified downloads so you can reinstall or roll back quickly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    item.cachedApks.forEach { apk ->
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        apk.fileName,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        formatBytes(apk.sizeBytes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        rollbackItem = null
                                        onInstallCached(item.descriptor, apk)
                                    }
                                ) {
                                    Text(if (item.descriptor.platform == AppPlatform.WEAR_OS) "Stage" else "Install")
                                }
                                IconButton(
                                    onClick = {
                                        onDeleteCached(apk)
                                        rollbackItem = null
                                    }
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete cached APK",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { rollbackItem = null }) { Text("Close") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Device ABIs: ${state.settings.deviceAbis.take(2).joinToString(", ").ifBlank { "auto" }}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.settings.offlineOnlyMode) {
                        Text(
                            text = "Offline-only mode is on (Settings)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val updatableCount = androidApps.count { it.hasUpdate && it.selectedAsset != null }
                    if (updatableCount > 1) {
                        FilledTonalButton(onClick = onUpdateAll) {
                            Text("Update All ($updatableCount)")
                        }
                    }
                    Button(
                        onClick = onRefreshAll,
                        enabled = !state.isRefreshingReleases && !state.settings.offlineOnlyMode
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isRefreshingReleases) "Checking…" else "Check All")
                    }
                }
            }
        }

        if (!state.canInstallPackages) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Allow App Installs",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                "Grant 'Install unknown apps' to DarrenHub for 1-tap sideload updates.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        FilledTonalButton(onClick = onRequestInstallPermission) {
                            Text("Enable")
                        }
                    }
                }
            }
        }

        if (installState !is InstallProgressState.Idle && installState !is InstallProgressState.SignatureMismatch) {
            item {
                InstallStatusBanner(state = installState, onDismiss = onDismissInstallState)
            }
        }

        if (state.updateQueue.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Update Queue (${state.updateQueue.count { it.status == UpdateQueueStatus.SUCCEEDED }}/${state.updateQueue.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            TextButton(onClick = onCancelQueue) { Text("Clear", color = MaterialTheme.colorScheme.onSecondaryContainer) }
                        }
                        state.updateQueue.forEach { q ->
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${q.displayName} ${q.versionLabel}", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    Text(if (q.errorMessage.isNotBlank()) q.errorMessage else q.status.name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
                                }
                                if (q.status == UpdateQueueStatus.READY || q.status == UpdateQueueStatus.INSTALLING) {
                                    TextButton(onClick = { onSkipQueueItem(q.appId) }) { Text("Skip") }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionHeader(
                title = "Android Apps",
                trailing = "${androidApps.count { it.hasUpdate }} updates"
            )
        }

        items(androidApps, key = { it.descriptor.id }) { item ->
            ReleaseCard(
                item = item,
                onInstall = { onInstallItem(item, null, null) },
                onPickAsset = { assetPickerItem = item },
                onViewNotes = { notesItem = item },
                onViewHistory = { onOpenHistory(item.descriptor) },
                onViewRollback = { rollbackItem = item }
            )
        }

        if (wearApps.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                SectionHeader(title = "Wear OS · Wireless ADB Helper")
            }
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Watch, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "Galaxy Watch8 Classic IP:Port",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = watchAddrDraft,
                                onValueChange = { watchAddrDraft = it },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                label = { Text("host:port") }
                            )
                            FilledTonalButton(onClick = {
                                onUpdateWatchAdbAddress(watchAddrDraft)
                                onShowMessage("Saved Watch ADB address.")
                            }) {
                                Text("Save")
                            }
                        }
                        if (state.watchInstallProgress.active || state.watchInstallProgress.error != null || state.watchInstallProgress.stage.isNotBlank()) {
                            val wp = state.watchInstallProgress
                            Text(
                                text = wp.error ?: wp.stage,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (wp.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                            if (wp.active && wp.totalBytes > 0L) {
                                LinearProgressIndicator(
                                    progress = { (wp.bytesSent.toFloat() / wp.totalBytes.toFloat()).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                        Text(
                            "Classic TCP 5555 fallback: enable after `adb tcpip 5555` once, then push straight from S25 with no PC.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(wearApps, key = { it.descriptor.id }) { item ->
                ReleaseCard(
                    item = item,
                    onInstall = { onInstallItem(item, null, null) },
                    onPickAsset = { assetPickerItem = item },
                    onViewNotes = { notesItem = item },
                    onViewHistory = { onOpenHistory(item.descriptor) },
                    onViewRollback = { rollbackItem = item },
                    onPushWatch = if (item.cachedApks.isNotEmpty()) ({ onPushWatchApk(item) }) else null,
                    onCopyAdb = {
                        val apkName = item.cachedApks.firstOrNull()?.fileName
                            ?: item.selectedAsset?.name
                            ?: "${item.descriptor.id}.apk"
                        val cmd = AdbCommandBuilder.buildInstallCommand(state.settings.watchAdbAddress, apkName)
                        clipboard.setText(AnnotatedString(cmd))
                        onShowMessage("Copied Wireless ADB command.")
                    }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun InstallStatusBanner(
    state: InstallProgressState,
    onDismiss: () -> Unit
) {
    val isError = state is InstallProgressState.Failed
    val container = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val content = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = container),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (state is InstallProgressState.Succeeded) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = content)
                    } else if (isError) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = content)
                    }
                    val text = when (state) {
                        is InstallProgressState.Downloading -> {
                            val pct = if (state.totalBytes > 0) " (${(state.bytesRead * 100 / state.totalBytes)}%)" else ""
                            "Downloading ${formatBytes(state.bytesRead)}$pct"
                        }
                        is InstallProgressState.Verifying -> "Verifying APK package & signing cert…"
                        is InstallProgressState.Installing -> "Installing ${state.assetName}…"
                        is InstallProgressState.StagedWearApk -> "Staged ${state.fileName} for Watch ADB"
                        is InstallProgressState.Succeeded -> state.message
                        is InstallProgressState.Failed -> state.reason
                        else -> ""
                    }
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = content
                    )
                }
                if (state is InstallProgressState.Succeeded || state is InstallProgressState.Failed) {
                    TextButton(onClick = onDismiss) {
                        Text("Dismiss", color = content)
                    }
                }
            }
            if (state is InstallProgressState.Downloading) {
                Spacer(Modifier.height(8.dp))
                if (state.totalBytes > 0) {
                    LinearProgressIndicator(
                        progress = { (state.bytesRead.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            } else if (state is InstallProgressState.Verifying || state is InstallProgressState.Installing) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ReleaseCard(
    item: AppSuiteItem,
    onInstall: () -> Unit,
    onPickAsset: () -> Unit,
    onViewNotes: () -> Unit,
    onViewHistory: () -> Unit,
    onViewRollback: () -> Unit,
    onPushWatch: (() -> Unit)? = null,
    onCopyAdb: (() -> Unit)? = null
) {
    val rel = item.latestRelease
    val asset = item.selectedAsset
    val hasChecksum = rel != null && asset != null && ChecksumParser.lookup(rel.checksums, asset.name) != null
    val isWear = item.descriptor.platform == AppPlatform.WEAR_OS

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppMonogramBadge(name = item.descriptor.displayName, accentHex = item.descriptor.accentHex)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        item.descriptor.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        if (item.descriptor.hasGitHubRepo) item.descriptor.fullRepo else "No GitHub repo linked (Settings)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (item.hasUpdate && rel != null) {
                    StatusPill(
                        text = "Update ${rel.tagName}",
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                } else if (item.installed.isInstalled && rel != null) {
                    StatusPill(
                        text = "Up to date",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Installed: ${if (item.installed.isInstalled) "v${item.installed.versionName}" else "—"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("•", color = MaterialTheme.colorScheme.outline)
                Text(
                    text = "Latest: ${rel?.tagName ?: "Not checked"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (asset != null) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(
                        text = "${asset.name} (${formatBytes(asset.sizeBytes)})",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (hasChecksum) {
                        StatusPill(
                            text = "SHA-256",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (rel != null && asset != null) {
                    Button(
                        onClick = onInstall,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                isWear -> "Stage APK"
                                !item.installed.isInstalled -> "Install"
                                item.hasUpdate -> "Update"
                                else -> "Reinstall"
                            }
                        )
                    }
                }
                if (rel != null) {
                    OutlinedButton(
                        onClick = onViewNotes,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Notes")
                    }
                    TextButton(
                        onClick = onViewHistory,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) { Text("History") }
                    if (rel.assets.count { it.name.endsWith(".apk", true) } > 1) {
                        TextButton(
                            onClick = onPickAsset,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                        ) { Text("APKs") }
                    }
                }
                if (item.cachedApks.isNotEmpty()) {
                    TextButton(
                        onClick = onViewRollback,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("${item.cachedApks.size}")
                    }
                }
                if (onPushWatch != null) {
                    FilledTonalButton(
                        onClick = onPushWatch,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text("Push Watch") }
                }
                if (onCopyAdb != null) {
                    TextButton(
                        onClick = onCopyAdb,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ADB")
                    }
                }
            }
        }
    }
}
