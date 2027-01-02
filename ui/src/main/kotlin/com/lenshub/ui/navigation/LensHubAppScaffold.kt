package com.lenshub.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import com.lenshub.domain.model.BridgedExpense
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.ui.screens.BridgeScreen
import com.lenshub.ui.screens.DashboardScreen
import com.lenshub.ui.screens.SettingsScreen
import com.lenshub.ui.screens.UpdatesScreen
import com.lenshub.ui.screens.VaultScreen
import com.lenshub.ui.state.LensHubUiState
import com.lenshub.ui.state.LensHubViewModel

enum class HubTab(val label: String, val icon: ImageVector) {
    STORE("Store", Icons.Default.Storefront),
    UPDATES("Updates", Icons.Default.SystemUpdateAlt),
    VAULT("Vault", Icons.Default.EnhancedEncryption),
    BRIDGE("Bridge", Icons.AutoMirrored.Filled.ReceiptLong)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LensHubAppScaffold(
    state: LensHubUiState,
    viewModel: LensHubViewModel,
    openTabRequest: Pair<Int, HubTab> = 0 to HubTab.STORE,
    onPickVaultFolder: () -> Unit,
    onPickMirrorFolder: () -> Unit,
    onRequestCreateBundle: (CharArray) -> Unit,
    onRequestOpenBundle: (CharArray) -> Unit,
    onImportExpenseFile: () -> Unit,
    onImportLocalApk: (preferredAppId: String?) -> Unit,
    onPickDriversFolder: () -> Unit,
    onExportCatalog: () -> Unit,
    onImportCatalog: () -> Unit,
    onOpenAppInfo: (String) -> Unit,
    onUninstallApp: (String) -> Unit,
    onExportPendingCsv: () -> Unit,
    onExportAuditLog: () -> Unit,
    onExportRecoveryKit: () -> Unit,
    onSendExpenseToMoneyLens: (BridgedExpense) -> Unit,
    onRequestInstallPermission: () -> Unit,
    onLaunchApp: (String) -> Unit
) {
    var activeTab by remember { mutableStateOf(if (openTabRequest.first > 0) openTabRequest.second else HubTab.STORE) }
    var showSettings by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(openTabRequest.first) {
        if (openTabRequest.first > 0) {
            showSettings = false
            activeTab = openTabRequest.second
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (showSettings) "Settings" else "DarrenHub",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                },
                navigationIcon = {
                    if (showSettings) {
                        IconButton(onClick = { showSettings = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    if (!showSettings) {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (!showSettings) {
                NavigationBar {
                    HubTab.entries.forEach { tab ->
                        val badgeCount = when (tab) {
                            HubTab.UPDATES -> state.dashboard.updatesAvailableCount
                            HubTab.BRIDGE -> state.dashboard.pendingExpensesCount
                            else -> 0
                        }
                        NavigationBarItem(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            icon = {
                                if (badgeCount > 0) {
                                    BadgedBox(badge = { Badge { Text("$badgeCount") } }) {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                } else {
                                    Icon(tab.icon, contentDescription = tab.label)
                                }
                            },
                            label = { Text(tab.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            if (showSettings) {
                SettingsScreen(
                    state = state,
                    onSetOfflineOnly = viewModel::setOfflineOnly,
                    onSetIncludePrereleases = viewModel::setIncludePrereleases,
                    onSetStaleDays = viewModel::setStaleBackupDays,
                    onSetAutoCheckHours = viewModel::setAutoCheckHours,
                    onSetBiometricLock = viewModel::setBiometricLock,
                    onSetHideWidgetSummaries = viewModel::setHideWidgetSummaries,
                    onSetFlagSecure = viewModel::setFlagSecure,
                    onSetAppLockTimeout = viewModel::setAppLockTimeout,
                    onSetAutoForwardExpenses = viewModel::setAutoForwardExpenses,
                    onSetAutoBackupEnabled = viewModel::setAutoBackupEnabled,
                    onSetAutoBackupIntervalDays = viewModel::setAutoBackupIntervalDays,
                    onSetAutoBackupRetention = viewModel::setAutoBackupRetention,
                    onSetAutoPackAutoBundle = viewModel::setAutoPackAutoBundle,
                    onSetUseShizuku = viewModel::setUseShizuku,
                    onRequestShizukuPermission = viewModel::requestShizukuPermission,
                    onSetDynamicColor = viewModel::setDynamicColor,
                    onToggleLanSync = viewModel::toggleLanSync,
                    onClearAllApkCache = viewModel::clearAllApkCache,
                    onClearAuditLog = viewModel::clearAuditLog,
                    onExportAuditLog = onExportAuditLog,
                    onSavePat = viewModel::saveGitHubPat,
                    onClearPat = viewModel::clearGitHubPat,
                    onUpdateAppRepo = viewModel::updateAppRepo,
                    onUpdateAppChannelAndFilter = viewModel::updateAppChannelAndFilter,
                    onAddCustomApp = viewModel::addCustomApp,
                    onDeleteCustomApp = viewModel::deleteCustomApp,
                    onShowMessage = viewModel::emit
                )
            } else {
                when (activeTab) {
                    HubTab.STORE -> DashboardScreen(
                        state = state,
                        onCheckUpdates = viewModel::refreshAllReleases,
                        onScanVault = viewModel::scanVault,
                        onRefreshPulses = viewModel::refreshSummaryPulses,
                        onDismissAlert = viewModel::dismissAlert,
                        onOpenUpdates = { activeTab = HubTab.UPDATES },
                        onOpenVault = { activeTab = HubTab.VAULT },
                        onOpenBridge = { activeTab = HubTab.BRIDGE },
                        onOpenSettings = { showSettings = true },
                        onLaunchApp = onLaunchApp,
                        onOpenAppInfo = onOpenAppInfo,
                        onUninstallApp = onUninstallApp,
                        onInstallItem = { item, asset, rel -> viewModel.downloadAndInstall(item, asset, rel) },
                        onPushWatchApk = viewModel::pushWearApkDirectly,
                        onImportLocalApk = onImportLocalApk,
                        onPickDriversFolder = onPickDriversFolder,
                        onRefreshDrivers = viewModel::refreshDrivers,
                        onDownloadDriver = viewModel::downloadDriver,
                        onPauseDownload = viewModel::pauseDownload,
                        onCancelDownload = viewModel::cancelDownload,
                        onToggleFavorite = viewModel::toggleFavorite,
                        onPinCert = viewModel::pinAppCert,
                        onUpdateAppSource = viewModel::updateAppSource,
                        onExportCatalog = onExportCatalog,
                        onImportCatalog = onImportCatalog,
                        onDiscoverGitHubApps = viewModel::discoverGitHubApps,
                        onAddDiscoveredApp = viewModel::addDiscoveredApp,
                        onClearDiscoveredApps = viewModel::clearDiscoveredApps
                    )
                    HubTab.UPDATES -> UpdatesScreen(
                        state = state,
                        onRefreshAll = viewModel::refreshAllReleases,
                        onUpdateAll = viewModel::installAllUpdates,
                        onSkipQueueItem = viewModel::skipQueueItem,
                        onCancelQueue = viewModel::cancelUpdateQueue,
                        onInstallItem = { item, asset, rel -> viewModel.downloadAndInstall(item, asset, rel) },
                        onInstallCached = { app: LensAppDescriptor, apk -> viewModel.installCachedApk(app, apk) },
                        onDeleteCached = viewModel::deleteCachedApk,
                        onPushWatchApk = viewModel::pushWearApkDirectly,
                        onOpenHistory = viewModel::loadReleaseHistory,
                        onCloseHistory = viewModel::closeReleaseHistory,
                        onProceedSignatureMismatch = viewModel::proceedDespiteSignatureMismatch,
                        onDismissInstallState = viewModel::dismissInstallState,
                        onRequestInstallPermission = onRequestInstallPermission,
                        onUpdateWatchAdbAddress = viewModel::setWatchAdbAddress,
                        onShowMessage = viewModel::emit
                    )
                    HubTab.VAULT -> VaultScreen(
                        state = state,
                        onPickVaultFolder = onPickVaultFolder,
                        onPickMirrorFolder = onPickMirrorFolder,
                        onMirrorLatestBundle = viewModel::mirrorLatestBundle,
                        onScanVault = viewModel::scanVault,
                        onBackupEntireSuite = viewModel::backupEntireSuite,
                        onPruneOldBackups = viewModel::pruneOldBackups,
                        onVerifyIntegrity = viewModel::verifyLatestAutoBundle,
                        onCompareBackups = viewModel::compareLatestTwoBackups,
                        onDismissBackupDiff = viewModel::dismissBackupDiff,
                        onRevealRecoveryKey = viewModel::revealRecoveryKey,
                        onHideRecoveryKey = viewModel::hideRecoveryKey,
                        onAcknowledgeRecoveryKey = viewModel::acknowledgeRecoveryKey,
                        onRotateRecoveryKey = { viewModel.rotateRecoveryKey() },
                        onExportRecoveryKit = onExportRecoveryKit,
                        onClearBackupProgress = viewModel::clearSuiteBackupProgress,
                        onRequestCreateBundle = onRequestCreateBundle,
                        onRequestOpenBundle = onRequestOpenBundle,
                        onGuidedRestoreStep = viewModel::triggerGuidedRestore,
                        onToggleRestoreStep = viewModel::toggleRestoreStep,
                        onClearRestoreChecklist = viewModel::clearRestoreChecklist,
                        onLaunchApp = onLaunchApp
                    )
                    HubTab.BRIDGE -> BridgeScreen(
                        state = state,
                        onImportFile = onImportExpenseFile,
                        onPastePayload = viewModel::importExpensePayload,
                        onSendToMoneyLens = onSendExpenseToMoneyLens,
                        onSendAllPending = { viewModel.sendAllPendingToMoneyLens() },
                        onExportPendingCsv = onExportPendingCsv,
                        onUpdateCategory = viewModel::updateExpenseCategory,
                        onDeleteExpense = viewModel::deleteExpense,
                        onClearSent = viewModel::clearSentExpenses
                    )
                }
            }
        }
    }
}
