package com.lenshub.ui.state

import com.lenshub.domain.logic.ChecksumParser
import com.lenshub.domain.logic.UpdateQueuePlanner
import com.lenshub.domain.model.AppSuiteItem
import com.lenshub.domain.model.InstallProgressState
import com.lenshub.domain.model.ShizukuAvailability
import com.lenshub.domain.model.UpdateQueueItem
import com.lenshub.domain.model.UpdateQueueStatus
import com.lenshub.domain.repository.ApkInstaller
import com.lenshub.domain.repository.AuditLogRepository
import com.lenshub.domain.repository.PackageInspector
import com.lenshub.domain.repository.ReleaseRepository
import com.lenshub.domain.repository.ShizukuInstaller
import com.lenshub.domain.repository.UpdateQueueRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistent, auto-advancing multi-app update queue:
 * 1. Downloads all pending APKs concurrently (bounded Semaphore(3)).
 * 2. Verifies SHA-256 + signing certificate across the entire batch upfront.
 * 3. Installs `lenshub` self-update LAST.
 * 4. Steps through Shizuku silent install (when enabled & ready) OR auto-advances on PackageInstaller callbacks.
 */
@Singleton
class UpdateQueueController @Inject constructor(
    private val releaseRepository: ReleaseRepository,
    private val queueRepository: UpdateQueueRepository,
    private val packageInspector: PackageInspector,
    private val apkInstaller: ApkInstaller,
    private val shizukuInstaller: ShizukuInstaller,
    private val auditLogRepository: AuditLogRepository
) {
    private val downloadLimit = Semaphore(3)

    suspend fun startBatch(
        candidates: List<AppSuiteItem>,
        useShizuku: Boolean,
        onEvent: (String) -> Unit
    ) {
        val ordered = UpdateQueuePlanner.plan(candidates)
        if (ordered.isEmpty()) {
            onEvent("All Android apps are up to date.")
            return
        }
        val initial = ordered.mapIndexed { idx, item ->
            UpdateQueueItem(
                appId = item.descriptor.id,
                displayName = item.descriptor.displayName,
                assetName = item.selectedAsset!!.name,
                versionLabel = item.latestRelease?.tagName.orEmpty(),
                position = idx,
                status = UpdateQueueStatus.DOWNLOADING
            )
        }
        queueRepository.replaceQueue(initial)
        onEvent("Pre-flighting ${ordered.size} update(s)…")

        val prepared = coroutineScope {
            ordered.mapIndexed { idx, item ->
                async {
                    downloadLimit.withPermit {
                        val asset = item.selectedAsset!!
                        val release = item.latestRelease!!
                        val expectedSha = ChecksumParser.lookup(release.checksums, asset.name)
                        val dlRes = releaseRepository.downloadAsset(item.descriptor, asset, expectedSha) { _, _ -> }
                        val row = initial[idx]
                        if (dlRes.isFailure) {
                            val failed = row.copy(
                                status = UpdateQueueStatus.FAILED,
                                errorMessage = dlRes.exceptionOrNull()?.message ?: "Download failed"
                            )
                            queueRepository.updateItem(failed)
                            return@withPermit failed
                        }
                        val file = dlRes.getOrThrow()
                        val archive = packageInspector.inspectApkArchive(file)
                        val installed = packageInspector.inspectInstalled(item.descriptor)
                        if (archive == null || (item.descriptor.candidatePackageNames.isNotEmpty() && !item.descriptor.matchesPackage(archive.packageName))) {
                            val failed = row.copy(
                                status = UpdateQueueStatus.FAILED,
                                errorMessage = "Invalid APK or package mismatch"
                            )
                            queueRepository.updateItem(failed)
                            return@withPermit failed
                        }
                        val expectedSig = item.descriptor.pinnedCertSha256.ifBlank {
                            if (installed.isInstalled) installed.signingCertSha256.orEmpty() else ""
                        }
                        val mismatch = expectedSig.isNotBlank() &&
                            !archive.signingCertSha256.isNullOrBlank() &&
                            !expectedSig.equals(archive.signingCertSha256, ignoreCase = true)
                        val ready = row.copy(
                            apkPath = file.absolutePath,
                            sha256 = expectedSha.orEmpty(),
                            status = if (mismatch) UpdateQueueStatus.CERT_BLOCKED else UpdateQueueStatus.READY,
                            errorMessage = if (mismatch) "Signing key mismatch — back up before reinstalling" else ""
                        )
                        queueRepository.updateItem(ready)
                        ready
                    }
                }
            }.awaitAll()
        }

        val readyCount = prepared.count { it.status == UpdateQueueStatus.READY }
        val blockedCount = prepared.count { it.status == UpdateQueueStatus.CERT_BLOCKED }
        auditLogRepository.record(
            "updater",
            action = "Prepared update queue",
            detail = "$readyCount ready, $blockedCount cert-blocked"
        )
        if (readyCount == 0) {
            onEvent("No updates passed pre-flight ($blockedCount cert-blocked).")
            return
        }

        if (useShizuku && shizukuInstaller.availability() == ShizukuAvailability.READY) {
            runShizukuSilentQueue(onEvent)
        } else {
            advanceNextPackageInstaller(candidates, onEvent)
        }
    }

    private suspend fun runShizukuSilentQueue(onEvent: (String) -> Unit) {
        val items = queueRepository.getQueue().filter { it.status == UpdateQueueStatus.READY }
        var okCount = 0
        for (item in items) {
            queueRepository.updateItem(item.copy(status = UpdateQueueStatus.INSTALLING))
            val res = shizukuInstaller.installApkSilently(File(item.apkPath))
            if (res.isSuccess) {
                okCount++
                queueRepository.updateItem(item.copy(status = UpdateQueueStatus.SUCCEEDED))
                auditLogRepository.record("updater", item.appId, "Shizuku silent install", item.assetName)
            } else {
                queueRepository.updateItem(
                    item.copy(
                        status = UpdateQueueStatus.FAILED,
                        errorMessage = res.exceptionOrNull()?.message ?: "Shizuku install failed"
                    )
                )
                auditLogRepository.record(
                    "updater",
                    item.appId,
                    "Shizuku install failed",
                    res.exceptionOrNull()?.message.orEmpty(),
                    success = false
                )
            }
        }
        onEvent("Shizuku installed $okCount/${items.size} update(s) silently.")
    }

    suspend fun advanceNextPackageInstaller(
        suiteItems: List<AppSuiteItem>,
        onEvent: (String) -> Unit
    ) {
        val queue = queueRepository.getQueue()
        if (queue.any { it.status == UpdateQueueStatus.INSTALLING }) return
        val next = queue.firstOrNull { it.status == UpdateQueueStatus.READY } ?: run {
            if (queue.isNotEmpty()) {
                val done = queue.count { it.status == UpdateQueueStatus.SUCCEEDED }
                onEvent("Update queue finished ($done/${queue.size} installed).")
            }
            return
        }
        val desc = suiteItems.find { it.descriptor.id == next.appId }?.descriptor ?: run {
            queueRepository.updateItem(next.copy(status = UpdateQueueStatus.SKIPPED, errorMessage = "App missing"))
            return
        }
        val file = File(next.apkPath)
        if (!file.isFile) {
            queueRepository.updateItem(next.copy(status = UpdateQueueStatus.FAILED, errorMessage = "Cached APK missing"))
            return
        }
        queueRepository.updateItem(next.copy(status = UpdateQueueStatus.INSTALLING))
        val pos = queue.indexOfFirst { it.appId == next.appId } + 1
        onEvent("Installing $pos of ${queue.size}: ${next.displayName} ${next.versionLabel}")
        apkInstaller.installVerifiedApk(desc, file, next.assetName)
    }

    suspend fun onInstallOutcome(
        state: InstallProgressState,
        suiteItems: List<AppSuiteItem>,
        onEvent: (String) -> Unit
    ) {
        val queue = queueRepository.getQueue()
        if (queue.isEmpty()) return
        when (state) {
            is InstallProgressState.Succeeded -> {
                val cur = queue.find { it.appId == state.appId && it.status == UpdateQueueStatus.INSTALLING } ?: return
                queueRepository.updateItem(cur.copy(status = UpdateQueueStatus.SUCCEEDED))
                advanceNextPackageInstaller(suiteItems, onEvent)
            }
            is InstallProgressState.Failed -> {
                val cur = queue.find { it.appId == state.appId && it.status == UpdateQueueStatus.INSTALLING } ?: return
                queueRepository.updateItem(cur.copy(status = UpdateQueueStatus.FAILED, errorMessage = state.reason))
                advanceNextPackageInstaller(suiteItems, onEvent)
            }
            is InstallProgressState.SignatureMismatch -> {
                val cur = queue.find { it.appId == state.appId && it.status == UpdateQueueStatus.INSTALLING } ?: return
                queueRepository.updateItem(cur.copy(status = UpdateQueueStatus.CERT_BLOCKED, errorMessage = "Signature mismatch"))
                advanceNextPackageInstaller(suiteItems, onEvent)
            }
            else -> Unit
        }
    }

    suspend fun skipItem(appId: String, suiteItems: List<AppSuiteItem>, onEvent: (String) -> Unit) {
        val cur = queueRepository.getQueue().find { it.appId == appId } ?: return
        queueRepository.updateItem(cur.copy(status = UpdateQueueStatus.SKIPPED))
        advanceNextPackageInstaller(suiteItems, onEvent)
    }

    suspend fun cancelQueue() {
        queueRepository.clearQueue()
    }
}
