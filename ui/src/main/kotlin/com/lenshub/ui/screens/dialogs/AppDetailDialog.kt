package com.lenshub.ui.screens.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lenshub.domain.model.AppPlatform
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.ReleaseAsset
import com.lenshub.domain.model.ReleaseInfo
import com.lenshub.domain.model.TrustPinResult
import com.lenshub.domain.model.TrustPinStatus
import com.lenshub.ui.components.AppMonogramBadge
import com.lenshub.ui.components.StatusPill
import com.lenshub.ui.components.formatBytes
import com.lenshub.ui.components.formatRelativeAge

@Composable
fun AppDetailDialog(
    item: AppSuiteItem,
    trustPin: TrustPinResult?,
    onToggleFavorite: (Boolean) -> Unit,
    onInstallAsset: (ReleaseAsset?, ReleaseInfo?) -> Unit,
    onImportLocalApk: () -> Unit,
    onPushWatchApk: () -> Unit,
    onLaunchApp: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onUninstallApp: () -> Unit,
    onEditSource: () -> Unit,
    onPinCert: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val desc = item.descriptor
    val installed = item.installed
    val release = item.latestRelease
    val apkAssets = release?.assets?.filter { it.name.endsWith(".apk", ignoreCase = true) }.orEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppMonogramBadge(name = desc.displayName, accentHex = desc.accentHex)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        desc.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        installed.packageName.ifBlank { desc.packageName.ifBlank { "Package learned on install" } },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { onToggleFavorite(!desc.isFavorite) }) {
                    Icon(
                        if (desc.isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Favorite",
                        tint = if (desc.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(desc.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(
                        desc.category.label,
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    StatusPill(
                        desc.sourceType.label,
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    if (installed.isInstalled) {
                        StatusPill(
                            "v${installed.versionName ?: "?"}",
                            MaterialTheme.colorScheme.surfaceContainerHighest,
                            MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (desc.hasRemoteSource) {
                    Text(
                        buildString {
                            append("Source: ")
                            append(
                                if (desc.sourceType.name == "DIRECT_APK_URL") desc.sourceHost
                                else "${desc.githubOwner}/${desc.githubRepo}"
                            )
                            if (desc.fallbackGithubRepo.isNotBlank()) {
                                append(" (mirror: ${desc.fallbackGithubRepo})")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (desc.platform == AppPlatform.WEAR_OS && desc.lastPushedVersion.isNotBlank()) {
                    Text(
                        "Last Watch push: ${desc.lastPushedVersion} · ${formatRelativeAge(desc.lastPushedAtMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (apkAssets.isNotEmpty()) {
                    Text(
                        if (apkAssets.size > 1) "Choose APK Variant (${release?.tagName})" else "Latest Release (${release?.tagName})",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    apkAssets.forEach { asset ->
                        val isDefault = asset.name == item.selectedAsset?.name
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (isDefault) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        asset.name,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        buildString {
                                            if (asset.sizeBytes > 0L) append(formatBytes(asset.sizeBytes))
                                            else append("APK release")
                                            if (isDefault) append(" · Default")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Button(
                                    onClick = { onInstallAsset(asset, release) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Get", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }

                if (trustPin != null && installed.isInstalled) {
                    val label = when (trustPin.status) {
                        TrustPinStatus.MATCH_HUB -> "Matches DarrenHub cert (Bridge ready)"
                        TrustPinStatus.MISMATCH_HUB -> "Different cert than DarrenHub (Bridge blocked)"
                        TrustPinStatus.PINNED_OK -> "Pinned cert verified"
                        TrustPinStatus.PINNED_MISMATCH -> "PINNED CERT MISMATCH!"
                        TrustPinStatus.UNPINNED -> "Unpinned (tap Pin for TOFU protection)"
                        else -> "Cert unknown"
                    }
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Security, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
                            }
                            installed.signingCertSha256?.let { sha ->
                                Text(
                                    "SHA-256: ${sha.take(24)}…",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!trustPin.isSuiteApp) {
                                    val isPinned = desc.pinnedCertSha256.equals(sha, ignoreCase = true)
                                    TextButton(
                                        onClick = { onPinCert(if (isPinned) "" else sha) },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(if (isPinned) "Unpin cert" else "Pin installed cert (TOFU)", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }

                item.latestBackup?.let { backup ->
                    Text(
                        "Latest backup: ${backup.summary} (${item.backupAgeDays ?: 0}d ago)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!release?.body.isNullOrBlank()) {
                    Text("Release Notes", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
                    Text(
                        release.body.take(450),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (installed.isInstalled && desc.platform == AppPlatform.ANDROID) {
                        FilledTonalButton(onClick = onLaunchApp, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Open", style = MaterialTheme.typography.labelSmall)
                        }
                    } else if (desc.platform == AppPlatform.WEAR_OS && item.cachedApks.isNotEmpty()) {
                        FilledTonalButton(onClick = onPushWatchApk, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                            Text("Push Watch", style = MaterialTheme.typography.labelSmall)
                        }
                    } else {
                        FilledTonalButton(onClick = onImportLocalApk, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                            Text("Import APK", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    OutlinedButton(onClick = onEditSource, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Source", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (installed.isInstalled && desc.platform == AppPlatform.ANDROID) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = onOpenAppInfo, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                            Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("App Info", style = MaterialTheme.typography.labelSmall)
                        }
                        if (desc.id != "lenshub") {
                            OutlinedButton(onClick = onUninstallApp, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Uninstall", style = MaterialTheme.typography.labelSmall)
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
