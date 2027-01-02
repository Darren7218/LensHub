package com.lenshub.data.repository

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lenshub.domain.model.AppSettings
import com.lenshub.domain.repository.SecretStore
import com.lenshub.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.lensHubDataStore: DataStore<Preferences> by preferencesDataStore(name = "lenshub_settings")

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secretStore: SecretStore
) : SettingsRepository {

    private object Keys {
        val VAULT_TREE_URI = stringPreferencesKey("vault_tree_uri")
        val VAULT_DISPLAY_NAME = stringPreferencesKey("vault_display_name")
        val OFFLINE_ONLY = booleanPreferencesKey("offline_only")
        val INCLUDE_PRERELEASES = booleanPreferencesKey("include_prereleases")
        val STALE_BACKUP_DAYS = intPreferencesKey("stale_backup_days")
        val AUTO_CHECK_HOURS = intPreferencesKey("auto_check_hours")
        val BIOMETRIC_BUNDLES = booleanPreferencesKey("biometric_bundles")
        val HIDE_WIDGET_SUMMARIES = booleanPreferencesKey("hide_widget_summaries")
        val FLAG_SECURE = booleanPreferencesKey("flag_secure")
        val APP_LOCK_TIMEOUT_MIN = intPreferencesKey("app_lock_timeout_min")
        val AUTO_FORWARD_EXPENSES = booleanPreferencesKey("auto_forward_expenses")
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val AUTO_BACKUP_INTERVAL_DAYS = intPreferencesKey("auto_backup_interval_days")
        val AUTO_BACKUP_RETENTION = intPreferencesKey("auto_backup_retention")
        val AUTO_PACK_BUNDLE = booleanPreferencesKey("auto_pack_bundle")
        val RECOVERY_KEY_ACK = booleanPreferencesKey("recovery_key_ack")
        val SECONDARY_MIRROR_URI = stringPreferencesKey("secondary_mirror_uri")
        val SECONDARY_MIRROR_NAME = stringPreferencesKey("secondary_mirror_name")
        val USE_SHIZUKU = booleanPreferencesKey("use_shizuku")
        val LAST_INTEGRITY_MS = longPreferencesKey("last_integrity_ms")
        val LAST_INTEGRITY_SUMMARY = stringPreferencesKey("last_integrity_summary")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val PAT_PRESENT_MARKER = booleanPreferencesKey("pat_present_marker")
        val LAST_RELEASE_CHECK_MS = longPreferencesKey("last_release_check_ms")
        val WATCH_ADB_ADDRESS = stringPreferencesKey("watch_adb_address")
        val GITHUB_DISCOVER_OWNER = stringPreferencesKey("github_discover_owner")
        val WIFI_ONLY_LARGE_DL = booleanPreferencesKey("wifi_only_large_dl")
        val AUTO_BACKUP_BEFORE_UPDATE = booleanPreferencesKey("auto_backup_before_update")
        val DRIVERS_TREE_URI = stringPreferencesKey("drivers_tree_uri")
        val DRIVERS_DISPLAY_NAME = stringPreferencesKey("drivers_display_name")
    }

    override fun observeSettings(): Flow<AppSettings> =
        context.lensHubDataStore.data.map { prefs -> prefs.toSettings() }

    override suspend fun currentSettings(): AppSettings =
        observeSettings().first()

    override suspend fun setVaultTree(uri: String?, displayName: String?) {
        context.lensHubDataStore.edit { prefs ->
            if (uri.isNullOrBlank()) {
                prefs.remove(Keys.VAULT_TREE_URI)
                prefs.remove(Keys.VAULT_DISPLAY_NAME)
            } else {
                prefs[Keys.VAULT_TREE_URI] = uri
                prefs[Keys.VAULT_DISPLAY_NAME] = displayName ?: "LensVault"
            }
        }
    }

    override suspend fun setOfflineOnly(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.OFFLINE_ONLY] = enabled }
    }

    override suspend fun setIncludePrereleases(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.INCLUDE_PRERELEASES] = enabled }
    }

    override suspend fun setStaleBackupDays(days: Int) {
        context.lensHubDataStore.edit { it[Keys.STALE_BACKUP_DAYS] = days.coerceIn(1, 90) }
    }

    override suspend fun setAutoCheckHours(hours: Int) {
        context.lensHubDataStore.edit { it[Keys.AUTO_CHECK_HOURS] = hours.coerceIn(0, 168) }
    }

    override suspend fun setBiometricLockForBundles(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.BIOMETRIC_BUNDLES] = enabled }
    }

    override suspend fun setHideWidgetSummaries(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.HIDE_WIDGET_SUMMARIES] = enabled }
    }

    override suspend fun setFlagSecureEnabled(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.FLAG_SECURE] = enabled }
    }

    override suspend fun setAppLockTimeoutMinutes(minutes: Int) {
        context.lensHubDataStore.edit { it[Keys.APP_LOCK_TIMEOUT_MIN] = minutes.coerceIn(0, 60) }
    }

    override suspend fun setAutoForwardExpenses(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.AUTO_FORWARD_EXPENSES] = enabled }
    }

    override suspend fun setAutoBackupEnabled(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.AUTO_BACKUP_ENABLED] = enabled }
    }

    override suspend fun setAutoBackupIntervalDays(days: Int) {
        context.lensHubDataStore.edit { it[Keys.AUTO_BACKUP_INTERVAL_DAYS] = days.coerceIn(1, 30) }
    }

    override suspend fun setAutoBackupRetentionCount(count: Int) {
        context.lensHubDataStore.edit { it[Keys.AUTO_BACKUP_RETENTION] = count.coerceIn(1, 20) }
    }

    override suspend fun setAutoPackAutoBundle(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.AUTO_PACK_BUNDLE] = enabled }
    }

    override suspend fun setRecoveryKeyAcknowledged(acknowledged: Boolean) {
        context.lensHubDataStore.edit { it[Keys.RECOVERY_KEY_ACK] = acknowledged }
    }

    override suspend fun setSecondaryMirror(uri: String?, displayName: String?) {
        context.lensHubDataStore.edit { prefs ->
            if (uri.isNullOrBlank()) {
                prefs.remove(Keys.SECONDARY_MIRROR_URI)
                prefs.remove(Keys.SECONDARY_MIRROR_NAME)
            } else {
                prefs[Keys.SECONDARY_MIRROR_URI] = uri
                prefs[Keys.SECONDARY_MIRROR_NAME] = displayName ?: "Mirror Folder"
            }
        }
    }

    override suspend fun setUseShizukuIfAvailable(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.USE_SHIZUKU] = enabled }
    }

    override suspend fun setIntegrityStatus(timestampMs: Long, summary: String) {
        context.lensHubDataStore.edit { prefs ->
            prefs[Keys.LAST_INTEGRITY_MS] = timestampMs
            prefs[Keys.LAST_INTEGRITY_SUMMARY] = summary
        }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    override suspend fun setWatchAdbAddress(address: String) {
        context.lensHubDataStore.edit { it[Keys.WATCH_ADB_ADDRESS] = address.trim() }
    }

    override suspend fun setGitHubDiscoverOwner(owner: String) {
        context.lensHubDataStore.edit { it[Keys.GITHUB_DISCOVER_OWNER] = owner.trim().ifBlank { "Darren7218" } }
    }

    override suspend fun setWifiOnlyLargeDownloads(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.WIFI_ONLY_LARGE_DL] = enabled }
    }

    override suspend fun setAutoBackupBeforeUpdate(enabled: Boolean) {
        context.lensHubDataStore.edit { it[Keys.AUTO_BACKUP_BEFORE_UPDATE] = enabled }
    }

    override suspend fun setDriversTree(uri: String?, displayName: String?) {
        context.lensHubDataStore.edit { prefs ->
            if (uri.isNullOrBlank()) {
                prefs.remove(Keys.DRIVERS_TREE_URI)
                prefs.remove(Keys.DRIVERS_DISPLAY_NAME)
            } else {
                prefs[Keys.DRIVERS_TREE_URI] = uri
                prefs[Keys.DRIVERS_DISPLAY_NAME] = displayName ?: "Drivers"
            }
        }
    }

    override suspend fun setLastReleaseCheckMs(epochMs: Long) {
        context.lensHubDataStore.edit { it[Keys.LAST_RELEASE_CHECK_MS] = epochMs }
    }

    override suspend fun saveGitHubPat(token: String) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            clearGitHubPat()
            return
        }
        secretStore.putSecret(PAT_KEY, trimmed)
        context.lensHubDataStore.edit { it[Keys.PAT_PRESENT_MARKER] = true }
    }

    override suspend fun clearGitHubPat() {
        secretStore.deleteSecret(PAT_KEY)
        context.lensHubDataStore.edit { it[Keys.PAT_PRESENT_MARKER] = false }
    }

    override suspend fun getGitHubPat(): String? = secretStore.getSecret(PAT_KEY)

    private fun Preferences.toSettings() = AppSettings(
        vaultTreeUri = this[Keys.VAULT_TREE_URI],
        vaultDisplayName = this[Keys.VAULT_DISPLAY_NAME],
        offlineOnlyMode = this[Keys.OFFLINE_ONLY] ?: false,
        includePrereleases = this[Keys.INCLUDE_PRERELEASES] ?: false,
        staleBackupDays = this[Keys.STALE_BACKUP_DAYS] ?: 7,
        autoCheckUpdatesHours = this[Keys.AUTO_CHECK_HOURS] ?: 24,
        biometricLockForBundles = this[Keys.BIOMETRIC_BUNDLES] ?: true,
        hideWidgetSummaries = this[Keys.HIDE_WIDGET_SUMMARIES] ?: false,
        flagSecureEnabled = this[Keys.FLAG_SECURE] ?: false,
        appLockTimeoutMinutes = this[Keys.APP_LOCK_TIMEOUT_MIN] ?: 0,
        autoForwardExpenses = this[Keys.AUTO_FORWARD_EXPENSES] ?: false,
        autoBackupEnabled = this[Keys.AUTO_BACKUP_ENABLED] ?: false,
        autoBackupIntervalDays = this[Keys.AUTO_BACKUP_INTERVAL_DAYS] ?: 1,
        autoBackupRetentionCount = this[Keys.AUTO_BACKUP_RETENTION] ?: 5,
        autoPackAutoBundle = this[Keys.AUTO_PACK_BUNDLE] ?: false,
        recoveryKeyAcknowledged = this[Keys.RECOVERY_KEY_ACK] ?: false,
        secondaryMirrorUri = this[Keys.SECONDARY_MIRROR_URI],
        secondaryMirrorDisplayName = this[Keys.SECONDARY_MIRROR_NAME],
        useShizukuIfAvailable = this[Keys.USE_SHIZUKU] ?: false,
        lastIntegrityCheckMs = this[Keys.LAST_INTEGRITY_MS] ?: 0L,
        lastIntegritySummary = this[Keys.LAST_INTEGRITY_SUMMARY].orEmpty(),
        dynamicColor = this[Keys.DYNAMIC_COLOR] ?: true,
        hasGitHubPat = (this[Keys.PAT_PRESENT_MARKER] ?: false) || secretStore.hasSecret(PAT_KEY),
        lastReleaseCheckMs = this[Keys.LAST_RELEASE_CHECK_MS] ?: 0L,
        watchAdbAddress = this[Keys.WATCH_ADB_ADDRESS] ?: "192.168.1.50:5555",
        githubDiscoverOwner = this[Keys.GITHUB_DISCOVER_OWNER] ?: "Darren7218",
        wifiOnlyLargeDownloads = this[Keys.WIFI_ONLY_LARGE_DL] ?: false,
        autoBackupBeforeUpdate = this[Keys.AUTO_BACKUP_BEFORE_UPDATE] ?: false,
        driversTreeUri = this[Keys.DRIVERS_TREE_URI],
        driversDisplayName = this[Keys.DRIVERS_DISPLAY_NAME],
        deviceAbis = Build.SUPPORTED_ABIS.toList()
    )

    private companion object {
        const val PAT_KEY = "github_pat"
    }
}
