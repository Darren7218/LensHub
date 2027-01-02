package com.lenshub.data.di

import android.content.Context
import androidx.room.Room
import com.lenshub.data.crypto.KeystoreSecretStore
import com.lenshub.data.db.AppOverrideDao
import com.lenshub.data.db.AuditEventDao
import com.lenshub.data.db.BridgedExpenseDao
import com.lenshub.data.db.CachedReleaseDao
import com.lenshub.data.db.DownloadJobDao
import com.lenshub.data.db.LensHubDatabase
import com.lenshub.data.db.RestoreStepDao
import com.lenshub.data.db.SavedDriverDao
import com.lenshub.data.db.SuiteAlertDao
import com.lenshub.data.db.SuiteSummaryDao
import com.lenshub.data.db.UpdateQueueDao
import com.lenshub.data.db.VaultArtifactDao
import com.lenshub.data.db.WidgetConfigDao
import com.lenshub.data.network.DriverSourceClientImpl
import com.lenshub.data.repository.AppRegistryRepositoryImpl
import com.lenshub.data.repository.AuditLogRepositoryImpl
import com.lenshub.data.repository.BackupExportCoordinator
import com.lenshub.data.repository.BackupVaultRepositoryImpl
import com.lenshub.data.repository.DownloadStateCoordinator
import com.lenshub.data.repository.ExpenseBridgeRepositoryImpl
import com.lenshub.data.repository.ReleaseRepositoryImpl
import com.lenshub.data.repository.SavedDriverRepositoryImpl
import com.lenshub.data.repository.SettingsRepositoryImpl
import com.lenshub.data.repository.SuiteAlertRepositoryImpl
import com.lenshub.data.repository.SuiteBridgeRepositoryImpl
import com.lenshub.data.repository.UpdateQueueRepositoryImpl
import com.lenshub.data.repository.WidgetConfigRepositoryImpl
import com.lenshub.domain.repository.AppRegistryRepository
import com.lenshub.domain.repository.AuditLogRepository
import com.lenshub.domain.repository.BackupExportTracker
import com.lenshub.domain.repository.BackupVaultRepository
import com.lenshub.domain.repository.DownloadStateRepository
import com.lenshub.domain.repository.DriverSourceClient
import com.lenshub.domain.repository.ExpenseBridgeRepository
import com.lenshub.domain.repository.ReleaseRepository
import com.lenshub.domain.repository.SavedDriverRepository
import com.lenshub.domain.repository.SecretStore
import com.lenshub.domain.repository.SettingsRepository
import com.lenshub.domain.repository.SuiteAlertRepository
import com.lenshub.domain.repository.SuiteBridgeRepository
import com.lenshub.domain.repository.UpdateQueueRepository
import com.lenshub.domain.repository.WidgetConfigRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): LensHubDatabase =
        Room.databaseBuilder(context, LensHubDatabase::class.java, "lenshub.db")
            .addMigrations(
                LensHubDatabase.MIGRATION_1_2,
                LensHubDatabase.MIGRATION_2_3,
                LensHubDatabase.MIGRATION_3_4,
                LensHubDatabase.MIGRATION_4_5,
                LensHubDatabase.MIGRATION_5_6
            )
            .build()

    @Provides fun provideAppOverrideDao(db: LensHubDatabase): AppOverrideDao = db.appOverrides()
    @Provides fun provideCachedReleaseDao(db: LensHubDatabase): CachedReleaseDao = db.cachedReleases()
    @Provides fun provideVaultArtifactDao(db: LensHubDatabase): VaultArtifactDao = db.vaultArtifacts()
    @Provides fun provideRestoreStepDao(db: LensHubDatabase): RestoreStepDao = db.restoreSteps()
    @Provides fun provideBridgedExpenseDao(db: LensHubDatabase): BridgedExpenseDao = db.bridgedExpenses()
    @Provides fun provideSuiteSummaryDao(db: LensHubDatabase): SuiteSummaryDao = db.suiteSummaries()
    @Provides fun provideSuiteAlertDao(db: LensHubDatabase): SuiteAlertDao = db.suiteAlerts()
    @Provides fun provideAuditEventDao(db: LensHubDatabase): AuditEventDao = db.auditEvents()
    @Provides fun provideWidgetConfigDao(db: LensHubDatabase): WidgetConfigDao = db.widgetConfigs()
    @Provides fun provideUpdateQueueDao(db: LensHubDatabase): UpdateQueueDao = db.updateQueue()
    @Provides fun provideSavedDriverDao(db: LensHubDatabase): SavedDriverDao = db.savedDrivers()
    @Provides fun provideDownloadJobDao(db: LensHubDatabase): DownloadJobDao = db.downloadJobs()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindingsModule {

    @Binds @Singleton
    abstract fun bindSecretStore(impl: KeystoreSecretStore): SecretStore

    @Binds @Singleton
    abstract fun bindAppRegistry(impl: AppRegistryRepositoryImpl): AppRegistryRepository

    @Binds @Singleton
    abstract fun bindReleases(impl: ReleaseRepositoryImpl): ReleaseRepository

    @Binds @Singleton
    abstract fun bindBackupVault(impl: BackupVaultRepositoryImpl): BackupVaultRepository

    @Binds @Singleton
    abstract fun bindExpenseBridge(impl: ExpenseBridgeRepositoryImpl): ExpenseBridgeRepository

    @Binds @Singleton
    abstract fun bindSettings(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds @Singleton
    abstract fun bindSuiteBridge(impl: SuiteBridgeRepositoryImpl): SuiteBridgeRepository

    @Binds @Singleton
    abstract fun bindSuiteAlerts(impl: SuiteAlertRepositoryImpl): SuiteAlertRepository

    @Binds @Singleton
    abstract fun bindAuditLog(impl: AuditLogRepositoryImpl): AuditLogRepository

    @Binds @Singleton
    abstract fun bindBackupExportTracker(impl: BackupExportCoordinator): BackupExportTracker

    @Binds @Singleton
    abstract fun bindWidgetConfigs(impl: WidgetConfigRepositoryImpl): WidgetConfigRepository

    @Binds @Singleton
    abstract fun bindUpdateQueue(impl: UpdateQueueRepositoryImpl): UpdateQueueRepository

    @Binds @Singleton
    abstract fun bindSavedDrivers(impl: SavedDriverRepositoryImpl): SavedDriverRepository

    @Binds @Singleton
    abstract fun bindDriverSourceClient(impl: DriverSourceClientImpl): DriverSourceClient

    @Binds @Singleton
    abstract fun bindDownloadState(impl: DownloadStateCoordinator): DownloadStateRepository
}
