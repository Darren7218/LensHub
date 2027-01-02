package com.lenshub.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AppOverrideEntity::class,
        CachedReleaseEntity::class,
        VaultArtifactEntity::class,
        RestoreStepEntity::class,
        BridgedExpenseEntity::class,
        SuiteSummaryEntity::class,
        SuiteAlertEntity::class,
        AuditEventEntity::class,
        WidgetConfigEntity::class,
        UpdateQueueEntity::class,
        SavedDriverEntity::class,
        DownloadJobEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class LensHubDatabase : RoomDatabase() {
    abstract fun appOverrides(): AppOverrideDao
    abstract fun cachedReleases(): CachedReleaseDao
    abstract fun vaultArtifacts(): VaultArtifactDao
    abstract fun restoreSteps(): RestoreStepDao
    abstract fun bridgedExpenses(): BridgedExpenseDao
    abstract fun suiteSummaries(): SuiteSummaryDao
    abstract fun suiteAlerts(): SuiteAlertDao
    abstract fun auditEvents(): AuditEventDao
    abstract fun widgetConfigs(): WidgetConfigDao
    abstract fun updateQueue(): UpdateQueueDao
    abstract fun savedDrivers(): SavedDriverDao
    abstract fun downloadJobs(): DownloadJobDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `suite_summaries` (
                        `appId` TEXT NOT NULL,
                        `headline` TEXT NOT NULL,
                        `metric` TEXT NOT NULL,
                        `detail` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`appId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `cached_releases` ADD COLUMN `etag` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `cached_releases` ADD COLUMN `historyJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `suite_alerts` (
                        `id` TEXT NOT NULL,
                        `appId` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `detail` TEXT NOT NULL,
                        `dueAtEpochMs` INTEGER NOT NULL,
                        `severity` TEXT NOT NULL,
                        `dismissed` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `audit_events` (
                        `id` TEXT NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        `category` TEXT NOT NULL,
                        `appId` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `detail` TEXT NOT NULL,
                        `success` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `channel` TEXT NOT NULL DEFAULT 'STABLE'")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `assetFilterRegex` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `widget_configs` (
                        `appWidgetId` INTEGER NOT NULL,
                        `slot1AppId` TEXT NOT NULL,
                        `slot2AppId` TEXT NOT NULL,
                        `slot3AppId` TEXT NOT NULL,
                        `slot4AppId` TEXT NOT NULL,
                        `themePreset` TEXT NOT NULL,
                        `hideSensitive` INTEGER,
                        PRIMARY KEY(`appWidgetId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `update_queue` (
                        `appId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `assetName` TEXT NOT NULL,
                        `apkPath` TEXT NOT NULL,
                        `sha256` TEXT NOT NULL,
                        `versionLabel` TEXT NOT NULL,
                        `position` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        PRIMARY KEY(`appId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'CUSTOM'")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `altPackageNamesCsv` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `localApkHint` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `sourceType` TEXT NOT NULL DEFAULT 'GITHUB_RELEASE'")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `sourceHost` TEXT NOT NULL DEFAULT 'gitlab.com'")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `fallbackGithubRepo` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `pinnedCertSha256` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `isFavorite` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `archiveBeforeUpdate` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `lastPushedVersion` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `app_overrides` ADD COLUMN `lastPushedAtMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_drivers` (
                        `id` TEXT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `tagName` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `sha256` TEXT NOT NULL,
                        `savedUri` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `savedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_jobs` (
                        `id` TEXT NOT NULL,
                        `appId` TEXT NOT NULL,
                        `fileName` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `bytesRead` INTEGER NOT NULL,
                        `totalBytes` INTEGER NOT NULL,
                        `speedBytesPerSec` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}
