package com.lenshub.platform

import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.LensBridgeProtocol
import com.lenshub.domain.repository.LensBridgeDispatcher
import com.lenshub.domain.repository.PackageInspector
import com.lenshub.domain.repository.PackageSnapshot
import com.lenshub.domain.repository.PackageSnapshotProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Off-main-thread PackageManager snapshot cache.
 * Eliminates ~30 synchronous Binder IPCs per Compose UI / download progress tick.
 */
@Singleton
class PackageSnapshotCache @Inject constructor(
    private val packageInspector: PackageInspector,
    private val bridgeDispatcher: LensBridgeDispatcher
) : PackageSnapshotProvider {

    private val _snapshot = MutableStateFlow(PackageSnapshot())
    override val snapshot: StateFlow<PackageSnapshot> = _snapshot.asStateFlow()

    override suspend fun refresh(apps: List<LensAppDescriptor>) = withContext(Dispatchers.IO) {
        val ownCert = packageInspector.getOwnSigningCertSha256()
        val installedMap = linkedMapOf<String, com.lenshub.domain.model.InstalledAppInfo>()
        val bridgeReady = mutableSetOf<String>()
        for (app in apps) {
            val info = packageInspector.inspectInstalled(app)
            installedMap[app.id] = info
            if (info.isInstalled) {
                val capable = bridgeDispatcher.isBridgeCapable(info.packageName, LensBridgeProtocol.ACTION_EXPORT_BACKUP) ||
                    bridgeDispatcher.isBridgeCapable(info.packageName, LensBridgeProtocol.ACTION_REQUEST_SUMMARY) ||
                    bridgeDispatcher.isBridgeCapable(info.packageName, LensBridgeProtocol.ACTION_IMPORT_EXPENSE)
                if (capable) bridgeReady.add(info.packageName)
            }
        }
        _snapshot.value = PackageSnapshot(
            ownCertSha256 = ownCert,
            installedByAppId = installedMap,
            bridgeReadyPackages = bridgeReady,
            refreshedAtMs = System.currentTimeMillis()
        )
    }
}
