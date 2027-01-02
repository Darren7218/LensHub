package com.lenshub.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AppPlatform {
    ANDROID,
    WEAR_OS
}

@Serializable
enum class BackupFormatKind {
    MONEYLENS,
    CARLENS,
    DEALLENS,
    CAREERLENS,
    BATTERYLENS,
    LEGADO,
    NONE
}

@Serializable
enum class AppCategory(val label: String) {
    LENS_SUITE("Lens Suite"),
    GAMING("Gaming"),
    READING("Reading"),
    TOOLS("Tools"),
    WEAR_OS("Wear OS"),
    WATCH_FACES("Watch Faces"),
    CUSTOM("Other")
}

@Serializable
enum class ReleaseChannel {
    STABLE,
    PRERELEASE
}

@Serializable
data class LensAppDescriptor(
    val id: String,
    val displayName: String,
    val packageName: String,
    val platform: AppPlatform,
    val githubOwner: String,
    val githubRepo: String,
    val backupFormat: BackupFormatKind,
    val accentHex: Long,
    val subtitle: String,
    val supportsExpenseExport: Boolean = false,
    val supportsExpenseImport: Boolean = false,
    val previewPackageName: String? = null,
    val altPackageNames: List<String> = emptyList(),
    val category: AppCategory = AppCategory.CUSTOM,
    val localApkHint: String = "",
    val isBuiltIn: Boolean = true,
    val enabled: Boolean = true,
    val channel: ReleaseChannel = ReleaseChannel.STABLE,
    val assetFilterRegex: String = "",
    val sourceType: ReleaseSourceType = ReleaseSourceType.GITHUB_RELEASE,
    val sourceHost: String = "gitlab.com",
    val fallbackGithubRepo: String = "",
    val pinnedCertSha256: String = "",
    val isFavorite: Boolean = false,
    val archiveBeforeUpdate: Boolean = false,
    val lastPushedVersion: String = "",
    val lastPushedAtMs: Long = 0L
) {
    val fullRepo: String get() = "$githubOwner/$githubRepo".trim('/')
    val hasGitHubRepo: Boolean get() = sourceType != ReleaseSourceType.LOCAL_ONLY && githubOwner.isNotBlank() && githubRepo.isNotBlank()
    val hasRemoteSource: Boolean get() = hasGitHubRepo || (sourceType == ReleaseSourceType.DIRECT_APK_URL && sourceHost.isNotBlank())
    val hasBackupSupport: Boolean get() = backupFormat != BackupFormatKind.NONE
    val candidatePackageNames: List<String>
        get() = (listOfNotNull(packageName, previewPackageName) + altPackageNames)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    fun matchesPackage(pkg: String): Boolean = pkg in candidatePackageNames
}

@Serializable
data class DiscoveredGitHubApp(
    val owner: String,
    val repo: String,
    val description: String,
    val isFork: Boolean,
    val latestTag: String,
    val apkAssets: List<ReleaseAsset>,
    val alreadyTracked: Boolean
)

object BuiltInSuite {
    const val LENSHUB_PACKAGE = "com.lenshub.app"
    const val MONEYLENS_PACKAGE = "app.moneylens"
    const val CARLENS_PACKAGE = "com.carlens.app"
    const val DEALLENS_PACKAGE = "com.deallens.app"
    const val CAREERLENS_PACKAGE = "com.careerlens.app"
    const val BATTERYLENS_PACKAGE = "com.darren.batterylens"
    const val STORAGELENS_PACKAGE = "com.example.storagelens"
    const val LEGADO_PACKAGE = "com.legado.app.release"
    const val DROIDDECK_PACKAGE = "com.droiddeck.launcher"
    const val BATTERY_COMPANION_PACKAGE = "com.example.batterycompanion"
    const val LUNAR_COMPLICATION_PACKAGE = "com.example.lunarcomplication"
    const val CINNAMOROLL_FACE_PACKAGE = "com.cinnamoroll.watch8classic"
    const val GARDEVOIR_FACE_PACKAGE = "com.gardevoir.watch8classic"

    val apps: List<LensAppDescriptor> = listOf(
        LensAppDescriptor(
            id = "lenshub",
            displayName = "DarrenHub",
            packageName = LENSHUB_PACKAGE,
            platform = AppPlatform.ANDROID,
            githubOwner = "Darren7218",
            githubRepo = "LensHub",
            backupFormat = BackupFormatKind.NONE,
            accentHex = 0xFF3E5F47L,
            subtitle = "Personal app store, updater, vault & bridge hub",
            category = AppCategory.TOOLS
        ),
        LensAppDescriptor(
            id = "legado",
            displayName = "Legado (Fork)",
            packageName = LEGADO_PACKAGE,
            altPackageNames = listOf(
                "com.legado.app",
                "com.legado.app.debug",
                "io.legado.app",
                "io.legado.app.release"
            ),
            platform = AppPlatform.ANDROID,
            githubOwner = "Darren7218",
            githubRepo = "legado",
            backupFormat = BackupFormatKind.LEGADO,
            accentHex = 0xFF8E4A49L,
            subtitle = "Legado 3.0 book reader fork & bookshelf backups",
            category = AppCategory.READING
        ),
        LensAppDescriptor(
            id = "droiddeck",
            displayName = "DroidDeck",
            packageName = DROIDDECK_PACKAGE,
            altPackageNames = listOf(
                "com.antutu.benchmark.full",
                "com.ludashi.benchmark",
                "com.tencent.ig"
            ),
            platform = AppPlatform.ANDROID,
            githubOwner = "droiddeck",
            githubRepo = "DroidDeck",
            backupFormat = BackupFormatKind.NONE,
            accentHex = 0xFF1E3A5FL,
            subtitle = "ARM64 Steam & Proton launcher (GitLab + GitHub mirror)",
            category = AppCategory.GAMING,
            assetFilterRegex = """^DroidDeck-[0-9.]+\.apk$""",
            sourceType = ReleaseSourceType.GITLAB_RELEASE,
            sourceHost = "gitlab.com",
            fallbackGithubRepo = "Darren7218/DroidDeck"
        ),
        LensAppDescriptor(
            id = "moneylens",
            displayName = "MoneyLens",
            packageName = MONEYLENS_PACKAGE,
            platform = AppPlatform.ANDROID,
            githubOwner = "Darren7218",
            githubRepo = "MoneyLens",
            backupFormat = BackupFormatKind.MONEYLENS,
            accentHex = 0xFF4F6F52L,
            subtitle = "Offline MYR ledger, receipt OCR & budgets",
            supportsExpenseImport = true,
            category = AppCategory.LENS_SUITE
        ),
        LensAppDescriptor(
            id = "carlens",
            displayName = "CarLens",
            packageName = CARLENS_PACKAGE,
            platform = AppPlatform.ANDROID,
            githubOwner = "Darren7218",
            githubRepo = "CarLens",
            backupFormat = BackupFormatKind.CARLENS,
            accentHex = 0xFF2D6A7AL,
            subtitle = "Garage, fuel logs, maintenance & OBD",
            supportsExpenseExport = true,
            category = AppCategory.LENS_SUITE
        ),
        LensAppDescriptor(
            id = "deallens",
            displayName = "DealLens",
            packageName = DEALLENS_PACKAGE,
            platform = AppPlatform.ANDROID,
            githubOwner = "Darren7218",
            githubRepo = "DealLens",
            backupFormat = BackupFormatKind.DEALLENS,
            accentHex = 0xFFB06A2CL,
            subtitle = "Unit prices, cart optimizer & vouchers",
            supportsExpenseExport = true,
            category = AppCategory.LENS_SUITE
        ),
        LensAppDescriptor(
            id = "careerlens",
            displayName = "CareerLens",
            packageName = CAREERLENS_PACKAGE,
            platform = AppPlatform.ANDROID,
            githubOwner = "Darren7218",
            githubRepo = "CareerLens",
            backupFormat = BackupFormatKind.CAREERLENS,
            accentHex = 0xFF4E5B88L,
            subtitle = "Job tracker, INT8 ATS matcher & EPF",
            category = AppCategory.LENS_SUITE
        ),
        LensAppDescriptor(
            id = "batterylens",
            displayName = "BatteryLens",
            packageName = BATTERYLENS_PACKAGE,
            platform = AppPlatform.ANDROID,
            githubOwner = "Darren7218",
            githubRepo = "BatteryLens",
            backupFormat = BackupFormatKind.BATTERYLENS,
            accentHex = 0xFF3E7A5CL,
            subtitle = "Battery health, charge cycles & forecast",
            previewPackageName = "com.darren.batterylens.preview33",
            category = AppCategory.LENS_SUITE
        ),
        LensAppDescriptor(
            id = "storagelens",
            displayName = "StorageLens",
            packageName = STORAGELENS_PACKAGE,
            platform = AppPlatform.ANDROID,
            githubOwner = "Darren7218",
            githubRepo = "StorageLens",
            backupFormat = BackupFormatKind.NONE,
            accentHex = 0xFF6B6559L,
            subtitle = "Local storage analyzer & cleanup helper",
            category = AppCategory.LENS_SUITE
        ),
        LensAppDescriptor(
            id = "batterycompanion",
            displayName = "Battery Companion",
            packageName = BATTERY_COMPANION_PACKAGE,
            platform = AppPlatform.WEAR_OS,
            githubOwner = "Darren7218",
            githubRepo = "BatteryCompanion-WearOS",
            backupFormat = BackupFormatKind.NONE,
            accentHex = 0xFF3A7B6CL,
            subtitle = "Wear OS watch battery complication",
            category = AppCategory.WEAR_OS
        ),
        LensAppDescriptor(
            id = "lunarcomplication",
            displayName = "Lunar Date",
            packageName = LUNAR_COMPLICATION_PACKAGE,
            platform = AppPlatform.WEAR_OS,
            githubOwner = "Darren7218",
            githubRepo = "LunarComplication-WearOS",
            backupFormat = BackupFormatKind.NONE,
            accentHex = 0xFF8C5A3CL,
            subtitle = "Wear OS traditional lunar date complication",
            category = AppCategory.WEAR_OS
        ),
        LensAppDescriptor(
            id = "cinnamoroll_watchface",
            displayName = "Cinnamoroll Face",
            packageName = CINNAMOROLL_FACE_PACKAGE,
            platform = AppPlatform.WEAR_OS,
            githubOwner = "",
            githubRepo = "",
            backupFormat = BackupFormatKind.NONE,
            accentHex = 0xFF4A90B8L,
            subtitle = "Watch8 Classic animated WFF face (import local APK)",
            category = AppCategory.WATCH_FACES,
            localApkHint = "CinnamorollWatch8Classic.apk",
            sourceType = ReleaseSourceType.LOCAL_ONLY
        ),
        LensAppDescriptor(
            id = "gardevoir_watchface",
            displayName = "Gardevoir Face",
            packageName = GARDEVOIR_FACE_PACKAGE,
            platform = AppPlatform.WEAR_OS,
            githubOwner = "",
            githubRepo = "",
            backupFormat = BackupFormatKind.NONE,
            accentHex = 0xFF3E8E68L,
            subtitle = "Watch8 Classic animated WFF face (import local APK)",
            category = AppCategory.WATCH_FACES,
            localApkHint = "GardevoirWatch8Classic.apk",
            sourceType = ReleaseSourceType.LOCAL_ONLY
        )
    )

    fun byId(id: String): LensAppDescriptor? = apps.find { it.id == id }
    fun byPackage(pkg: String): LensAppDescriptor? =
        apps.find { it.matchesPackage(pkg) }
}

data class InstalledAppInfo(
    val packageName: String,
    val isInstalled: Boolean,
    val versionName: String? = null,
    val versionCode: Long = 0L,
    val lastUpdateTimeMs: Long = 0L,
    val signingCertSha256: String? = null
)

data class ApkArchiveInfo(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
    val signingCertSha256: String?
)

@Serializable
data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val apiAssetUrl: String = "",
    val sizeBytes: Long,
    val contentType: String = ""
)

@Serializable
data class ReleaseInfo(
    val appId: String,
    val tagName: String,
    val releaseName: String,
    val body: String,
    val htmlUrl: String,
    val publishedAtIso: String,
    val isPrerelease: Boolean,
    val assets: List<ReleaseAsset>,
    val fetchedAtMs: Long,
    val checksums: Map<String, String> = emptyMap(),
    val selectedAssetName: String? = null,
    val etag: String = ""
)

enum class CertMatchStatus {
    MATCH,
    MISMATCH,
    NOT_INSTALLED,
    UNKNOWN
}

sealed interface InstallProgressState {
    data object Idle : InstallProgressState
    data class Downloading(val appId: String, val bytesRead: Long, val totalBytes: Long) : InstallProgressState
    data class Verifying(val appId: String) : InstallProgressState
    data class Installing(val appId: String, val assetName: String) : InstallProgressState
    data class StagedWearApk(val appId: String, val fileName: String, val absolutePath: String) : InstallProgressState
    data class Succeeded(val appId: String, val message: String) : InstallProgressState
    data class SignatureMismatch(
        val appId: String,
        val assetName: String,
        val installedSha256: String,
        val archiveSha256: String
    ) : InstallProgressState
    data class Failed(val appId: String, val reason: String) : InstallProgressState
}

enum class BackupValidationStatus {
    VALID,
    ENCRYPTED_HEADER_OK,
    INVALID,
    UNSUPPORTED
}

data class BackupArtifact(
    val id: String,
    val appId: String?,
    val format: BackupFormatKind,
    val fileName: String,
    val documentUri: String,
    val relativePath: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String,
    val isEncrypted: Boolean,
    val validationStatus: BackupValidationStatus,
    val summary: String,
    val schemaVersion: String? = null
)

@Serializable
data class LensBundleEntry(
    val appId: String,
    val displayName: String,
    val packageName: String,
    val archiveEntryPath: String,
    val originalFileName: String,
    val format: BackupFormatKind,
    val isEncrypted: Boolean,
    val sizeBytes: Long,
    val sha256: String,
    val sourceLastModifiedMs: Long,
    val appVersionName: String? = null,
    val summary: String = ""
)

@Serializable
data class LensBundleManifest(
    val formatId: String = "lenshub-bundle",
    val formatVersion: Int = 1,
    val createdAtMs: Long,
    val sourceDevice: String = "",
    val entries: List<LensBundleEntry>
)

@Serializable
data class RestoreStep(
    val id: String,
    val bundleCreatedAtMs: Long,
    val appId: String,
    val displayName: String,
    val packageName: String,
    val extractedFileName: String,
    val extractedUri: String,
    val summary: String,
    val completed: Boolean = false
)

enum class ExpenseSendStatus {
    PENDING,
    SENT
}

data class BridgedExpense(
    val id: String,
    val dedupHash: String,
    val sourceApp: String,
    val category: String,
    val title: String,
    val amountMinorUnits: Long,
    val currency: String,
    val notes: String,
    val timestampIso: String,
    val importedAtMs: Long,
    val status: ExpenseSendStatus = ExpenseSendStatus.PENDING,
    val sentAtMs: Long? = null
) {
    val decimalAmountString: String
        get() {
            val abs = kotlin.math.abs(amountMinorUnits)
            val sign = if (amountMinorUnits < 0) "-" else ""
            val major = abs / 100
            val minor = abs % 100
            return "$sign$major.${minor.toString().padStart(2, '0')}"
        }
}

data class CachedApkInfo(
    val appId: String,
    val fileName: String,
    val absolutePath: String,
    val sizeBytes: Long,
    val savedAtMs: Long,
    val versionLabel: String?
)

data class AppSettings(
    val vaultTreeUri: String? = null,
    val vaultDisplayName: String? = null,
    val offlineOnlyMode: Boolean = false,
    val includePrereleases: Boolean = false,
    val staleBackupDays: Int = 7,
    val autoCheckUpdatesHours: Int = 24,
    val biometricLockForBundles: Boolean = true,
    val hideWidgetSummaries: Boolean = false,
    val flagSecureEnabled: Boolean = false,
    val appLockTimeoutMinutes: Int = 0,
    val autoForwardExpenses: Boolean = false,
    val autoBackupEnabled: Boolean = false,
    val autoBackupIntervalDays: Int = 1,
    val autoBackupRetentionCount: Int = 5,
    val autoPackAutoBundle: Boolean = false,
    val recoveryKeyAcknowledged: Boolean = false,
    val secondaryMirrorUri: String? = null,
    val secondaryMirrorDisplayName: String? = null,
    val useShizukuIfAvailable: Boolean = false,
    val lastIntegrityCheckMs: Long = 0L,
    val lastIntegritySummary: String = "",
    val dynamicColor: Boolean = true,
    val hasGitHubPat: Boolean = false,
    val lastReleaseCheckMs: Long = 0L,
    val watchAdbAddress: String = "192.168.1.50:5555",
    val githubDiscoverOwner: String = "Darren7218",
    val wifiOnlyLargeDownloads: Boolean = false,
    val autoBackupBeforeUpdate: Boolean = false,
    val driversTreeUri: String? = null,
    val driversDisplayName: String? = null,
    val deviceAbis: List<String> = emptyList()
)

data class AppSuiteItem(
    val descriptor: LensAppDescriptor,
    val installed: InstalledAppInfo,
    val latestRelease: ReleaseInfo?,
    val hasUpdate: Boolean,
    val selectedAsset: ReleaseAsset?,
    val latestBackup: BackupArtifact?,
    val backupAgeDays: Long?,
    val isBackupStale: Boolean,
    val cachedApks: List<CachedApkInfo> = emptyList(),
    val summary: SuiteSummary? = null,
    val bridgeReady: Boolean = false
)

data class DashboardSummary(
    val installedCount: Int,
    val totalSuiteCount: Int,
    val updatesAvailableCount: Int,
    val trackedBackupsCount: Int,
    val validBackupsCount: Int,
    val staleBackupsCount: Int,
    val pendingExpensesCount: Int,
    val lastReleaseCheckMs: Long,
    val vaultConfigured: Boolean
)
