package com.lenshub.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lenshub.app.widget.LensHubWidgetUpdater
import com.lenshub.domain.logic.ExpenseParser
import com.lenshub.domain.model.BridgedExpense
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.platform.BiometricGate
import com.lenshub.platform.LensHubWorkScheduler
import com.lenshub.ui.navigation.HubTab
import com.lenshub.ui.navigation.LensHubAppScaffold
import com.lenshub.ui.state.LensHubViewModel
import com.lenshub.ui.theme.LensHubTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.LocalDate

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    private val viewModel: LensHubViewModel by viewModels()

    private var openTabRequest by mutableStateOf(0 to HubTab.STORE)
    private var isAppLocked by mutableStateOf(false)
    private var authPromptInFlight = false
    private var pendingImportApkAppId: String? = null

    private val lockPrefs by lazy { getSharedPreferences(LOCK_PREFS, Context.MODE_PRIVATE) }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    private val vaultTreePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        val display = DocumentFile.fromTreeUri(this, uri)?.name ?: "LensVault"
        viewModel.setVaultTree(uri.toString(), display)
    }

    private val mirrorTreePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        val display = DocumentFile.fromTreeUri(this, uri)?.name ?: "Mirror Folder"
        viewModel.setSecondaryMirror(uri.toString(), display)
    }

    private val driversTreePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        val display = DocumentFile.fromTreeUri(this, uri)?.name ?: "Drivers"
        viewModel.setDriversTree(uri.toString(), display)
    }

    private val exportCatalogLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            lifecycleScope.launch {
                val json = viewModel.exportCatalogJson()
                val ok = writeTextToUri(uri, json)
                viewModel.emit(if (ok) "Exported darrenhub-catalog.json." else "Catalog export failed.")
            }
        }
    }

    private val importCatalogLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val text = readTextFromUri(uri)
        if (!text.isNullOrBlank()) viewModel.importCatalogJson(text)
        else viewModel.emit("Could not read catalog JSON.")
    }

    private val createBundleLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val pass = viewModel.consumeCreateBundlePassword()
        if (uri != null && pass != null) {
            viewModel.createMigrationBundle(uri.toString(), pass)
        } else {
            pass?.fill('\u0000')
        }
    }

    private val openBundleLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val pass = viewModel.consumeOpenBundlePassword()
        if (uri != null && pass != null) {
            viewModel.openMigrationBundle(uri.toString(), pass)
        } else {
            pass?.fill('\u0000')
        }
    }

    private val importExpenseLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val text = readTextFromUri(uri)
        if (!text.isNullOrBlank()) viewModel.importExpensePayload(text)
        else viewModel.emit("Could not read selected file (or file exceeds 4 MB).")
    }

    private val importApkLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val preferred = pendingImportApkAppId
        pendingImportApkAppId = null
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val fileName = resolveDisplayName(uri) ?: "imported.apk"
            val temp = copyUriToTempApk(uri)
            if (temp != null) viewModel.importLocalApkFile(temp, fileName, preferred)
            else viewModel.emit("Could not read selected APK file.")
        }
    }

    private val exportCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportExpensesCsv(uri.toString(), onlyPending = true)
    }

    private val exportAuditLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            lifecycleScope.launch {
                val json = viewModel.getAuditLogExportJson()
                val ok = writeTextToUri(uri, json)
                viewModel.emit(if (ok) "Audit log exported." else "Audit log export failed.")
            }
        }
    }

    private val exportRecoveryKitLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            lifecycleScope.launch {
                val text = viewModel.getRecoveryKitText()
                val ok = writeTextToUri(uri, text)
                viewModel.emit(if (ok) "Emergency Recovery Kit exported." else "Recovery Kit export failed.")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        maybeRequestNotifications()

        // Synchronous cold-start lock check BEFORE first Compose frame so sensitive data never flashes
        val savedTimeoutMin = lockPrefs.getInt(KEY_LOCK_TIMEOUT_MIN, 0)
        val lastBgMs = lockPrefs.getLong(KEY_LAST_BACKGROUNDED_MS, 0L)
        if (savedTimeoutMin > 0 && (lastBgMs == 0L || (System.currentTimeMillis() - lastBgMs) >= savedTimeoutMin * 60_000L)) {
            isAppLocked = true
        }

        handleIncomingIntent(intent)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(state.settings.appLockTimeoutMinutes) {
                lockPrefs.edit { putInt(KEY_LOCK_TIMEOUT_MIN, state.settings.appLockTimeoutMinutes) }
            }

            LaunchedEffect(state.settings.flagSecureEnabled) {
                if (state.settings.flagSecureEnabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            LaunchedEffect(state.settings.autoCheckUpdatesHours, state.settings.offlineOnlyMode) {
                val hours = if (state.settings.offlineOnlyMode) 0 else state.settings.autoCheckUpdatesHours
                LensHubWorkScheduler.scheduleUpdateCheck(applicationContext, hours)
            }

            LaunchedEffect(state.settings.vaultTreeUri) {
                if (!state.settings.vaultTreeUri.isNullOrBlank()) {
                    LensHubWorkScheduler.scheduleBackupFreshnessCheck(applicationContext)
                    LensHubWorkScheduler.scheduleVaultIntegrityCheck(applicationContext)
                }
            }

            LaunchedEffect(state.settings.autoBackupEnabled, state.settings.autoBackupIntervalDays) {
                LensHubWorkScheduler.scheduleSuiteAutoBackup(
                    applicationContext,
                    state.settings.autoBackupEnabled,
                    state.settings.autoBackupIntervalDays
                )
            }

            LensHubTheme(dynamicColor = state.settings.dynamicColor) {
                if (isAppLocked) {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(16.dp))
                            Text("DarrenHub Locked", style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
                            Spacer(Modifier.height(8.dp))
                            Text("Verify identity to access Store, Vault & Bridge controls.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(24.dp))
                            Button(onClick = { promptUnlock() }) { Text("Unlock with Biometrics") }
                        }
                    }
                    LaunchedEffect(Unit) { promptUnlock() }
                } else {
                    LensHubAppScaffold(
                        state = state,
                        viewModel = viewModel,
                        openTabRequest = openTabRequest,
                        onPickVaultFolder = { vaultTreePicker.launch(null) },
                        onPickMirrorFolder = { mirrorTreePicker.launch(null) },
                        onRequestCreateBundle = { password ->
                            runWithOptionalBiometric(
                                enabled = state.settings.biometricLockForBundles,
                                title = "Confirm Export",
                                subtitle = "Authenticate to create an encrypted .lensbundle backup"
                            ) {
                                viewModel.stageCreateBundlePassword(password)
                                createBundleLauncher.launch("LensHub-backup-${LocalDate.now()}.lensbundle")
                            }
                        },
                        onRequestOpenBundle = { password ->
                            runWithOptionalBiometric(
                                enabled = state.settings.biometricLockForBundles,
                                title = "Unlock Migration Bundle",
                                subtitle = "Authenticate to decrypt and extract .lensbundle backups"
                            ) {
                                viewModel.stageOpenBundlePassword(password)
                                openBundleLauncher.launch(arrayOf("*/*"))
                            }
                        },
                        onImportExpenseFile = {
                            importExpenseLauncher.launch(
                                arrayOf("application/json", "text/csv", "text/comma-separated-values", "text/plain", "*/*")
                            )
                        },
                        onImportLocalApk = { preferredId ->
                            pendingImportApkAppId = preferredId
                            importApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                        },
                        onPickDriversFolder = { driversTreePicker.launch(null) },
                        onExportCatalog = { exportCatalogLauncher.launch("darrenhub-catalog-${LocalDate.now()}.json") },
                        onImportCatalog = { importCatalogLauncher.launch(arrayOf("application/json", "*/*")) },
                        onOpenAppInfo = { pkg ->
                            val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$pkg".toUri())
                            runCatching { startActivity(i) }
                        },
                        onUninstallApp = { pkg ->
                            val i = Intent(Intent.ACTION_DELETE, "package:$pkg".toUri())
                            runCatching { startActivity(i) }
                        },
                        onExportPendingCsv = {
                            exportCsvLauncher.launch("MoneyLens-bridge-${LocalDate.now()}.csv")
                        },
                        onExportAuditLog = {
                            exportAuditLauncher.launch("LensHub-audit-${LocalDate.now()}.json")
                        },
                        onExportRecoveryKit = {
                            exportRecoveryKitLauncher.launch("LensHub-Recovery-Kit-${LocalDate.now()}.txt")
                        },
                        onSendExpenseToMoneyLens = { expense -> sendToMoneyLens(expense) },
                        onRequestInstallPermission = {
                            val settingsIntent = Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                "package:$packageName".toUri()
                            )
                            runCatching { startActivity(settingsIntent) }
                                .onFailure { viewModel.emit("Open Settings → Install unknown apps → LensHub.") }
                        },
                        onLaunchApp = { pkg ->
                            val launch = packageManager.getLaunchIntentForPackage(pkg)
                            if (launch != null) startActivity(launch)
                            else viewModel.emit("App is not installed yet.")
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        // Synchronous commit so even immediate process death remembers background timestamp
        lockPrefs.edit(commit = true) { putLong(KEY_LAST_BACKGROUNDED_MS, System.currentTimeMillis()) }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshInstalledStatus()
        val timeoutMin = lockPrefs.getInt(KEY_LOCK_TIMEOUT_MIN, 0)
        val lastBgMs = lockPrefs.getLong(KEY_LAST_BACKGROUNDED_MS, 0L)
        if (timeoutMin > 0 && lastBgMs > 0L) {
            val elapsedMs = System.currentTimeMillis() - lastBgMs
            if (elapsedMs >= timeoutMin * 60_000L && !isAppLocked) {
                isAppLocked = true
            }
        }
    }

    private fun promptUnlock() {
        if (authPromptInFlight) return
        authPromptInFlight = true
        BiometricGate.authenticate(
            activity = this,
            title = "Unlock DarrenHub",
            subtitle = "Authenticate to unlock your personal hub",
            onSuccess = {
                authPromptInFlight = false
                isAppLocked = false
                lockPrefs.edit(commit = true) { putLong(KEY_LAST_BACKGROUNDED_MS, System.currentTimeMillis()) }
            },
            onFailure = {
                authPromptInFlight = false
            }
        )
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            LensHubWidgetUpdater.ACTION_OPEN_UPDATES -> {
                openTabRequest = (openTabRequest.first + 1) to HubTab.UPDATES
                return
            }
            LensHubWidgetUpdater.ACTION_OPEN_VAULT -> {
                openTabRequest = (openTabRequest.first + 1) to HubTab.VAULT
                return
            }
            LensHubWidgetUpdater.ACTION_OPEN_BRIDGE -> {
                openTabRequest = (openTabRequest.first + 1) to HubTab.BRIDGE
                return
            }
            Intent.ACTION_SEND -> {
                val extraText = intent.getStringExtra(Intent.EXTRA_TEXT)
                val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                val payload = when {
                    !extraText.isNullOrBlank() -> extraText
                    streamUri != null -> readTextFromUri(streamUri)
                    else -> null
                }
                if (!payload.isNullOrBlank()) {
                    openTabRequest = (openTabRequest.first + 1) to HubTab.BRIDGE
                    viewModel.importExpensePayload(payload)
                } else {
                    viewModel.emit("Shared file was empty or exceeds 4 MB.")
                }
                setIntent(Intent(this, MainActivity::class.java))
            }
        }
    }

    private fun sendToMoneyLens(expense: BridgedExpense) {
        if (viewModel.trySendStructuredExpenseToMoneyLens(expense)) return
        val text = ExpenseParser.formatForMoneyLensShare(expense)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            if (packageManager.getLaunchIntentForPackage(BuiltInSuite.MONEYLENS_PACKAGE) != null) {
                setPackage(BuiltInSuite.MONEYLENS_PACKAGE)
            }
        }
        runCatching {
            val target = if (shareIntent.`package` != null) shareIntent
            else Intent.createChooser(shareIntent, "Send expense to MoneyLens")
            startActivity(target)
            viewModel.markExpensesSent(listOf(expense.id))
            viewModel.emit("Handed off to MoneyLens review queue.")
        }.onFailure {
            viewModel.emit("Could not open MoneyLens share handler.")
        }
    }

    private fun runWithOptionalBiometric(enabled: Boolean, title: String, subtitle: String, onAuthorized: () -> Unit) {
        if (!enabled) { onAuthorized(); return }
        BiometricGate.authenticate(
            activity = this,
            title = title,
            subtitle = subtitle,
            onSuccess = onAuthorized,
            onFailure = { reason -> viewModel.emit("Auth cancelled: $reason") }
        )
    }

    private fun writeTextToUri(uri: Uri, text: String): Boolean = runCatching {
        val out = runCatching { contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: contentResolver.openOutputStream(uri, "w")
        out?.use {
            it.write(text.toByteArray(StandardCharsets.UTF_8))
            it.flush()
        } != null
    }.getOrDefault(false)

    private fun readTextFromUri(uri: Uri): String? = runCatching {
        contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                total += n
                if (total > 4 * 1024 * 1024) return@use null
                out.write(buf, 0, n)
            }
            String(out.toByteArray(), StandardCharsets.UTF_8)
        }
    }.getOrNull()

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun copyUriToTempApk(uri: Uri): File? = runCatching {
        val temp = File.createTempFile("darrenhub_import_", ".apk", cacheDir)
        val input = contentResolver.openInputStream(uri) ?: return null
        input.use { src ->
            temp.outputStream().use { dst ->
                val buf = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val n = src.read(buf)
                    if (n == -1) break
                    total += n
                    if (total > 350L * 1024L * 1024L) {
                        temp.delete()
                        return null
                    }
                    dst.write(buf, 0, n)
                }
                dst.flush()
            }
        }
        temp
    }.getOrNull()

    private fun maybeRequestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private companion object {
        const val LOCK_PREFS = "lenshub_lock_prefs"
        const val KEY_LOCK_TIMEOUT_MIN = "lock_timeout_min"
        const val KEY_LAST_BACKGROUNDED_MS = "last_backgrounded_ms"
    }
}
