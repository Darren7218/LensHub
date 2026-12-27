package com.lenshub.platform.di

import com.lenshub.domain.repository.ApkInstaller
import com.lenshub.domain.repository.LanSyncController
import com.lenshub.domain.repository.LensBridgeDispatcher
import com.lenshub.domain.repository.PackageInspector
import com.lenshub.domain.repository.PackageSnapshotProvider
import com.lenshub.domain.repository.ShizukuInstaller
import com.lenshub.domain.repository.WatchAdbClient
import com.lenshub.platform.AndroidApkInstaller
import com.lenshub.platform.AndroidLensBridgeDispatcher
import com.lenshub.platform.AndroidPackageInspector
import com.lenshub.platform.LanSyncServer
import com.lenshub.platform.PackageSnapshotCache
import com.lenshub.platform.WatchAdbClientImpl
import com.lenshub.platform.shizuku.ShizukuInstallerImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PlatformBindingsModule {

    @Binds @Singleton
    abstract fun bindPackageInspector(impl: AndroidPackageInspector): PackageInspector

    @Binds @Singleton
    abstract fun bindApkInstaller(impl: AndroidApkInstaller): ApkInstaller

    @Binds @Singleton
    abstract fun bindLensBridgeDispatcher(impl: AndroidLensBridgeDispatcher): LensBridgeDispatcher

    @Binds @Singleton
    abstract fun bindLanSyncController(impl: LanSyncServer): LanSyncController

    @Binds @Singleton
    abstract fun bindPackageSnapshotProvider(impl: PackageSnapshotCache): PackageSnapshotProvider

    @Binds @Singleton
    abstract fun bindShizukuInstaller(impl: ShizukuInstallerImpl): ShizukuInstaller

    @Binds @Singleton
    abstract fun bindWatchAdbClient(impl: WatchAdbClientImpl): WatchAdbClient
}
