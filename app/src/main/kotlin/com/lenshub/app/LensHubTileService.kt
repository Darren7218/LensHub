package com.lenshub.app

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.lenshub.domain.model.LensBridgeProtocol
import com.lenshub.domain.repository.AppRegistryRepository
import com.lenshub.domain.repository.AuditLogRepository
import com.lenshub.domain.repository.BackupVaultRepository
import com.lenshub.domain.repository.LensBridgeDispatcher
import com.lenshub.domain.repository.PackageInspector
import com.lenshub.domain.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Samsung One UI / Android Quick Settings tile: 1-tap full-suite backup into LensVault.
 */
@AndroidEntryPoint
class LensHubTileService : TileService() {

    @Inject lateinit var appRegistry: AppRegistryRepository
    @Inject lateinit var vaultRepository: BackupVaultRepository
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var packageInspector: PackageInspector
    @Inject lateinit var bridgeDispatcher: LensBridgeDispatcher
    @Inject lateinit var auditLogRepository: AuditLogRepository

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.let { tile ->
            tile.label = "Suite Backup"
            tile.state = Tile.STATE_INACTIVE
            tile.updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext
        qsTile?.let { tile ->
            tile.state = Tile.STATE_ACTIVE
            tile.label = "Backing up…"
            tile.updateTile()
        }
        sharedScope.launch {
            val settings = settingsRepository.currentSettings()
            var triggered = 0
            if (!settings.vaultTreeUri.isNullOrBlank()) {
                val targets = appRegistry.getApps().filter {
                    if (!it.enabled || !it.hasBackupSupport) return@filter false
                    val installed = packageInspector.inspectInstalled(it)
                    installed.isInstalled &&
                        bridgeDispatcher.isBridgeCapable(installed.packageName, LensBridgeProtocol.ACTION_EXPORT_BACKUP)
                }
                for (target in targets) {
                    val uri = vaultRepository.createBackupTargetUri(target).getOrNull() ?: continue
                    val reqId = "tile_${target.id}_${System.currentTimeMillis()}"
                    if (bridgeDispatcher.triggerBackupExport(target, uri, reqId)) triggered++
                }
                auditLogRepository.record("tile", action = "Quick Settings backup", detail = "$triggered app(s)")
            }
            withContext(Dispatchers.Main) {
                qsTile?.let { tile ->
                    tile.state = Tile.STATE_INACTIVE
                    tile.label = "Suite Backup"
                    tile.updateTile()
                }
                val msg = when {
                    settings.vaultTreeUri.isNullOrBlank() -> "Open LensHub to link LensVault first."
                    triggered == 0 -> "No bridge-ready apps found."
                    else -> "Suite backup triggered ($triggered app(s))."
                }
                Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private companion object {
        val sharedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
