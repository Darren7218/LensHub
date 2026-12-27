package com.lenshub.data.repository

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.documentfile.provider.DocumentFile
import com.lenshub.data.crypto.BundleStreamSource
import com.lenshub.data.crypto.LensBundleCodec
import com.lenshub.data.db.RestoreStepDao
import com.lenshub.data.db.RestoreStepEntity
import com.lenshub.data.db.VaultArtifactDao
import com.lenshub.data.db.VaultArtifactEntity
import com.lenshub.domain.logic.BackupClassifier
import com.lenshub.domain.logic.BackupDiffInspector
import com.lenshub.domain.logic.BackupDiffReport
import com.lenshub.domain.logic.RecoveryKey
import com.lenshub.domain.logic.RetentionPolicy
import com.lenshub.domain.model.BackupArtifact
import com.lenshub.domain.model.BackupFormatKind
import com.lenshub.domain.model.BackupValidationStatus
import com.lenshub.domain.model.BuiltInSuite
import com.lenshub.domain.model.LensAppDescriptor
import com.lenshub.domain.model.LensBundleEntry
import com.lenshub.domain.model.LensBundleManifest
import com.lenshub.domain.model.RestoreStep
import com.lenshub.domain.model.VaultStorageBucket
import com.lenshub.domain.repository.BackupVaultRepository
import com.lenshub.domain.repository.SecretStore
import com.lenshub.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupVaultRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vaultDao: VaultArtifactDao,
    private val restoreStepDao: RestoreStepDao,
    private val settingsRepository: SettingsRepository,
    private val secretStore: SecretStore
) : BackupVaultRepository {

    override fun observeArtifacts(): Flow<List<BackupArtifact>> =
        vaultDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override fun observeRestoreSteps(): Flow<List<RestoreStep>> =
        restoreStepDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    /**
     * Incremental, zero-OOM vault scan:
     * - Reuses cached metadata/SHA-256 when (documentUri, sizeBytes, lastModifiedMs) are unchanged.
     * - Uses streaming 32 KB buffers ([BackupClassifier.inspectStream]) for new/modified files.
     */
    override suspend fun scanVault(): Result<List<BackupArtifact>> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = settingsRepository.currentSettings()
            val treeUriStr = settings.vaultTreeUri
                ?: throw IllegalStateException("Select a LensVault folder first.")
            val root = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr))
                ?: throw IllegalStateException("Cannot access LensVault folder. Please re-select it.")
            if (!root.exists() || !root.canRead()) {
                throw IllegalStateException("LensVault folder permission was revoked. Please re-select it.")
            }

            val cachedByUri = vaultDao.getAll().associateBy { it.documentUri }
            val artifacts = mutableListOf<BackupArtifact>()
            scanDirectory(root, prefix = "", depth = 0, cachedByUri = cachedByUri, out = artifacts)
            vaultDao.replaceAll(artifacts.map { it.toEntity() })
            artifacts.sortedByDescending { it.lastModifiedMs }
        }
    }

    private fun scanDirectory(
        dir: DocumentFile,
        prefix: String,
        depth: Int,
        cachedByUri: Map<String, VaultArtifactEntity>,
        out: MutableList<BackupArtifact>
    ) {
        if (depth > 3 || out.size >= 400) return
        val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
        for (doc in children) {
            val name = doc.name ?: continue
            if (name.startsWith(".")) continue
            val relPath = if (prefix.isEmpty()) name else "$prefix/$name"
            if (doc.isDirectory) {
                if (name == "wear-apks" || name == "apk-cache" || name == "restore") continue
                scanDirectory(doc, relPath, depth + 1, cachedByUri, out)
                continue
            }
            if (!isCandidateBackupFile(name)) continue
            val size = doc.length()
            val mtime = doc.lastModified()
            if (size <= 0L || size > MAX_SCAN_FILE_BYTES) continue

            val uriStr = doc.uri.toString()
            val cached = cachedByUri[uriStr]
            if (cached != null && cached.sizeBytes == size && cached.lastModifiedMs == mtime && cached.fileName == name) {
                out.add(cached.toDomain().copy(relativePath = relPath))
                continue
            }

            val streamed = runCatching {
                BackupClassifier.inspectStream(name) { context.contentResolver.openInputStream(doc.uri) }
            }.getOrNull() ?: continue

            val stableId = BackupClassifier.sha256Hex(uriStr.toByteArray(Charsets.UTF_8))
            out.add(
                BackupArtifact(
                    id = stableId,
                    appId = streamed.inspection.appId,
                    format = streamed.inspection.format,
                    fileName = name,
                    documentUri = uriStr,
                    relativePath = relPath,
                    sizeBytes = size,
                    lastModifiedMs = mtime,
                    sha256 = streamed.sha256Hex,
                    isEncrypted = streamed.inspection.isEncrypted,
                    validationStatus = streamed.inspection.status,
                    summary = streamed.inspection.summary,
                    schemaVersion = streamed.inspection.schemaVersion
                )
            )
        }
    }

    override suspend fun createMigrationBundle(
        destinationUri: String,
        password: CharArray,
        selectedArtifacts: List<BackupArtifact>,
        installedVersions: Map<String, String?>
    ): Result<LensBundleManifest> = withContext(Dispatchers.IO) {
        runCatching {
            require(selectedArtifacts.isNotEmpty()) { "Select at least one backup to bundle." }
            val sources = mutableListOf<BundleStreamSource>()
            val entries = mutableListOf<LensBundleEntry>()
            val usedArchivePaths = mutableSetOf<String>()

            for (artifact in selectedArtifacts) {
                val appId = artifact.appId ?: "unknown"
                val descriptor = BuiltInSuite.byId(appId)
                val baseSafeName = LensBundleCodec.sanitizeFileName(artifact.fileName)
                var archivePath = "backups/$appId/$baseSafeName"
                var suffix = 1
                while (!usedArchivePaths.add(archivePath)) {
                    val dot = baseSafeName.lastIndexOf('.')
                    val dedupName = if (dot > 0) {
                        "${baseSafeName.substring(0, dot)}_$suffix${baseSafeName.substring(dot)}"
                    } else {
                        "${baseSafeName}_$suffix"
                    }
                    archivePath = "backups/$appId/$dedupName"
                    suffix++
                }
                val docUri = Uri.parse(artifact.documentUri)
                val entry = LensBundleEntry(
                    appId = appId,
                    displayName = descriptor?.displayName ?: appId,
                    packageName = descriptor?.packageName ?: "",
                    archiveEntryPath = archivePath,
                    originalFileName = artifact.fileName,
                    format = artifact.format,
                    isEncrypted = artifact.isEncrypted,
                    sizeBytes = artifact.sizeBytes,
                    sha256 = artifact.sha256,
                    sourceLastModifiedMs = artifact.lastModifiedMs,
                    appVersionName = installedVersions[appId],
                    summary = artifact.summary
                )
                entries.add(entry)
                sources.add(BundleStreamSource(entry) { context.contentResolver.openInputStream(docUri) })
            }

            val manifest = LensBundleManifest(
                formatId = "lenshub-bundle",
                formatVersion = 1,
                createdAtMs = System.currentTimeMillis(),
                sourceDevice = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                entries = entries
            )

            val outputStream = openWriteStream(Uri.parse(destinationUri))
                ?: throw IllegalStateException("Cannot open destination file for writing.")
            outputStream.use { out ->
                LensBundleCodec.packStream(manifest, sources, password, out)
            }
            manifest
        }.also {
            password.fill('\u0000')
        }
    }

    override suspend fun createAutoMigrationBundle(
        installedVersions: Map<String, String?>
    ): Result<LensBundleManifest> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = settingsRepository.currentSettings()
            val treeUriStr = settings.vaultTreeUri
                ?: throw IllegalStateException("Select a LensVault folder first.")
            val vaultRoot = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr))
                ?: throw IllegalStateException("Cannot access LensVault folder.")
            val artifacts = vaultDao.getAll().map { it.toDomain() }
            val latestHealthy = artifacts
                .filter {
                    it.appId != null &&
                        (it.validationStatus == BackupValidationStatus.VALID ||
                            it.validationStatus == BackupValidationStatus.ENCRYPTED_HEADER_OK)
                }
                .groupBy { it.appId!! }
                .values
                .mapNotNull { list -> list.maxByOrNull { it.lastModifiedMs } }
            require(latestHealthy.isNotEmpty()) { "No verified backups available to auto-bundle." }

            val keyStr = getOrCreateAutoBundleRecoveryKey()

            val bundlesDir = getOrCreateSubdir(vaultRoot, "auto-bundles")
            val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
            val fileName = "LensHub-auto-$stamp.lensbundle"
            bundlesDir.findFile(fileName)?.delete()
            val target = bundlesDir.createFile("application/octet-stream", fileName)
                ?: throw IllegalStateException("Failed to create auto-bundle file.")

            val res = createMigrationBundle(
                destinationUri = target.uri.toString(),
                password = keyStr.toCharArray(),
                selectedArtifacts = latestHealthy,
                installedVersions = installedVersions
            )
            // Keep last 3 auto-bundles
            val oldBundles = bundlesDir.listFiles()
                .filter { it.isFile && (it.name?.endsWith(".lensbundle") == true) }
                .sortedByDescending { it.lastModified() }
                .drop(3)
            oldBundles.forEach { it.delete() }
            res.getOrThrow()
        }
    }

    override suspend fun getOrCreateAutoBundleRecoveryKey(): String = withContext(Dispatchers.IO) {
        secretStore.getSecret(AUTO_BUNDLE_RECOVERY_KEY_NAME)?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        // Migrate legacy auto key if one was already generated so older auto-bundles stay decryptable
        val legacy = secretStore.getSecret(LEGACY_AUTO_BUNDLE_KEY_NAME)?.takeIf { it.isNotBlank() }
        val key = legacy ?: RecoveryKey.generate()
        secretStore.putSecret(AUTO_BUNDLE_RECOVERY_KEY_NAME, key)
        key
    }

    override suspend fun rotateAutoBundleRecoveryKey(customKey: String?): String = withContext(Dispatchers.IO) {
        val next = if (!customKey.isNullOrBlank()) {
            RecoveryKey.normalize(customKey) ?: customKey.trim().also {
                require(it.length >= 8) { "Passphrase must be at least 8 characters." }
            }
        } else {
            RecoveryKey.generate()
        }
        secretStore.putSecret(AUTO_BUNDLE_RECOVERY_KEY_NAME, next)
        settingsRepository.setRecoveryKeyAcknowledged(false)
        next
    }

    override suspend fun verifyLatestAutoBundle(): Result<LensBundleManifest> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = settingsRepository.currentSettings()
            val treeUriStr = settings.vaultTreeUri
                ?: throw IllegalStateException("Select a LensVault folder first.")
            val vaultRoot = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr))
                ?: throw IllegalStateException("Cannot access LensVault folder.")
            val bundlesDir = vaultRoot.findFile("auto-bundles")
                ?: throw IllegalStateException("No auto-bundles folder found yet.")
            val latest = bundlesDir.listFiles()
                .filter { it.isFile && it.name?.endsWith(".lensbundle", ignoreCase = true) == true }
                .maxByOrNull { it.lastModified() }
                ?: throw IllegalStateException("No auto-bundle found yet.")
            val keyChars = getOrCreateAutoBundleRecoveryKey().toCharArray()
            try {
                context.contentResolver.openInputStream(latest.uri)?.use { input ->
                    LensBundleCodec.verifyStream(input, keyChars)
                } ?: throw IllegalStateException("Could not open latest auto-bundle.")
            } finally {
                keyChars.fill('\u0000')
            }
        }
    }

    override suspend fun verifyLatestBundleIntegrity(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val res = verifyLatestAutoBundle()
            if (res.isSuccess) {
                val manifest = res.getOrThrow()
                "Auto-bundle healthy (${manifest.entries.size} app backups verified, GCM OK)"
            } else {
                // Fallback: verify latest artifact SHA-256 readability even if no auto-bundle exists yet
                val latest = vaultDao.getAll().maxByOrNull { it.lastModifiedMs }
                    ?: throw IllegalStateException("No backups in LensVault to verify.")
                val docUri = Uri.parse(latest.documentUri)
                val rehashed = BackupClassifier.inspectStream(latest.fileName) {
                    context.contentResolver.openInputStream(docUri)
                } ?: throw IllegalStateException("Cannot read ${latest.fileName}.")
                if (rehashed.sha256Hex != latest.sha256) {
                    throw IllegalStateException("BIT-ROT ALERT: SHA-256 changed for ${latest.fileName}!")
                }
                "Latest backup SHA-256 intact (${latest.fileName})"
            }
        }
    }

    override suspend fun compareBackups(newer: BackupArtifact, older: BackupArtifact): Result<BackupDiffReport> =
        withContext(Dispatchers.IO) {
            runCatching {
                BackupDiffInspector.compare(newer, older) { artifact ->
                    context.contentResolver.openInputStream(Uri.parse(artifact.documentUri))
                }
            }
        }

    override suspend fun mirrorLatestBundle(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = settingsRepository.currentSettings()
            val mirrorUriStr = settings.secondaryMirrorUri
                ?: throw IllegalStateException("Select a secondary mirror folder first (USB-C drive / secondary SAF folder).")
            val latest = findLatestLensBundle()
                ?: throw IllegalStateException("No .lensbundle found in LensVault to mirror.")
            val mirrorRoot = DocumentFile.fromTreeUri(context, Uri.parse(mirrorUriStr))
                ?: throw IllegalStateException("Cannot access secondary mirror folder. Please re-select it.")
            if (!mirrorRoot.exists() || !mirrorRoot.canWrite()) {
                throw IllegalStateException("Secondary mirror folder is not writable.")
            }

            val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
            val bundleName = "LensHub-mirror-$stamp.lensbundle"
            mirrorRoot.findFile(bundleName)?.delete()
            val targetDoc = mirrorRoot.createFile("application/octet-stream", bundleName)
                ?: throw IllegalStateException("Could not create mirror file.")
            val md = java.security.MessageDigest.getInstance("SHA-256")
            var copied = 0L
            val srcStream = context.contentResolver.openInputStream(Uri.parse(latest.first))
                ?: throw IllegalStateException("Could not read source .lensbundle.")
            val dstStream = openWriteStream(targetDoc.uri)
                ?: throw IllegalStateException("Could not write mirror .lensbundle.")
            srcStream.use { input ->
                dstStream.use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        md.update(buf, 0, n)
                        output.write(buf, 0, n)
                        copied += n
                    }
                    output.flush()
                }
            }
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            val sidecarName = "$bundleName.sha256"
            mirrorRoot.findFile(sidecarName)?.delete()
            mirrorRoot.createFile("text/plain", sidecarName)?.let { sidecar ->
                openWriteStream(sidecar.uri)?.use { out ->
                    out.write("$sha  $bundleName\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                }
            }
            "$bundleName (${copied / 1024} KB · SHA ${sha.take(10)})"
        }
    }

    override suspend fun markRestoreCompletedForApp(appId: String, success: Boolean) {
        if (success) {
            restoreStepDao.updateCompletedByAppId(appId, true)
        }
    }

    override suspend fun openMigrationBundle(
        sourceUri: String,
        password: CharArray
    ): Result<Pair<LensBundleManifest, List<RestoreStep>>> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = settingsRepository.currentSettings()
            val treeUriStr = settings.vaultTreeUri
                ?: throw IllegalStateException("Select a LensVault folder first so backups can be extracted.")
            val vaultRoot = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr))
                ?: throw IllegalStateException("Cannot access LensVault folder.")

            val restoreDir = getOrCreateSubdir(vaultRoot, "restore")
            val createdDocs = linkedMapOf<String, DocumentFile>()

            val manifest = context.contentResolver.openInputStream(Uri.parse(sourceUri))?.use { input ->
                LensBundleCodec.unpackStream(
                    input = input,
                    password = password,
                    openEntryOutput = { entryPath ->
                        val parts = entryPath.split('/')
                        val appId = LensBundleCodec.sanitizeFileName(parts.getOrNull(1) ?: "unknown")
                        val rawName = parts.lastOrNull() ?: "backup.bin"
                        val safeName = LensBundleCodec.sanitizeFileName(rawName)
                        val appDir = getOrCreateSubdir(restoreDir, appId)
                        appDir.findFile(safeName)?.delete()
                        val mime = when {
                            safeName.endsWith(".json", ignoreCase = true) -> "application/json"
                            safeName.endsWith(".zip", ignoreCase = true) -> "application/zip"
                            else -> "application/octet-stream"
                        }
                        val doc = appDir.createFile(mime, safeName)
                            ?: throw IllegalStateException("Failed to extract $safeName to LensVault/restore.")
                        createdDocs[entryPath] = doc
                        openWriteStream(doc.uri)
                            ?: throw IllegalStateException("Failed to open output stream for $safeName.")
                    },
                    onEntryAbort = { entryPath ->
                        createdDocs.remove(entryPath)?.let { runCatching { it.delete() } }
                    }
                )
            } ?: throw IllegalStateException("Cannot open the selected .lensbundle file.")

            val steps = manifest.entries.mapNotNull { entry ->
                val doc = createdDocs[entry.archiveEntryPath] ?: return@mapNotNull null
                RestoreStep(
                    id = UUID.randomUUID().toString(),
                    bundleCreatedAtMs = manifest.createdAtMs,
                    appId = entry.appId,
                    displayName = entry.displayName,
                    packageName = entry.packageName,
                    extractedFileName = doc.name ?: entry.originalFileName,
                    extractedUri = doc.uri.toString(),
                    summary = entry.summary,
                    completed = false
                )
            }

            restoreStepDao.replaceAll(steps.map { it.toEntity() })
            manifest to steps
        }.also {
            password.fill('\u0000')
        }
    }

    override suspend fun setRestoreStepCompleted(stepId: String, completed: Boolean) {
        restoreStepDao.updateCompleted(stepId, completed)
    }

    override suspend fun clearRestoreChecklist() {
        restoreStepDao.deleteAll()
    }

    override suspend fun stageWearApkToVault(file: File, appId: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = settingsRepository.currentSettings()
                val treeUriStr = settings.vaultTreeUri
                    ?: return@runCatching file.absolutePath
                val vaultRoot = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr))
                    ?: return@runCatching file.absolutePath
                val wearDir = getOrCreateSubdir(vaultRoot, "wear-apks")
                val safeName = LensBundleCodec.sanitizeFileName(file.name)
                wearDir.findFile(safeName)?.delete()
                val target = wearDir.createFile("application/vnd.android.package-archive", safeName)
                    ?: return@runCatching file.absolutePath
                openWriteStream(target.uri)?.use { out ->
                    FileInputStream(file).use { input -> input.copyTo(out) }
                    out.flush()
                }
                "LensVault/wear-apks/$safeName"
            }
        }

    override suspend fun createBackupTargetUri(app: LensAppDescriptor): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val settings = settingsRepository.currentSettings()
                val treeUriStr = settings.vaultTreeUri
                    ?: throw IllegalStateException("Select a LensVault folder first.")
                val vaultRoot = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr))
                    ?: throw IllegalStateException("Cannot access LensVault folder.")
                val appDir = getOrCreateSubdir(vaultRoot, app.id)
                val stamp = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date())
                val (ext, mime) = when (app.backupFormat) {
                    BackupFormatKind.MONEYLENS -> "zip" to "application/zip"
                    BackupFormatKind.CARLENS -> "zip" to "application/zip"
                    BackupFormatKind.DEALLENS -> "json" to "application/json"
                    BackupFormatKind.CAREERLENS -> "json" to "application/json"
                    BackupFormatKind.BATTERYLENS -> "json" to "application/json"
                    BackupFormatKind.LEGADO -> "zip" to "application/zip"
                    BackupFormatKind.NONE -> throw IllegalStateException("${app.displayName} does not support backups.")
                }
                val fileName = "${LensBundleCodec.sanitizeFileName(app.displayName)}-backup-$stamp.$ext"
                val target = appDir.createFile(mime, fileName)
                    ?: throw IllegalStateException("Could not create $fileName in LensVault/${app.id}/.")
                target.uri.toString()
            }
        }

    override suspend fun pruneOldBackups(keepPerApp: Int, excludeAppIds: Set<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val current = vaultDao.getAll().map { it.toDomain() }
            val decision = RetentionPolicy.evaluate(current, keepPerApp, excludeAppIds)
            var deleted = 0
            for (artifact in decision.delete) {
                val doc = DocumentFile.fromSingleUri(context, Uri.parse(artifact.documentUri))
                if (doc != null && runCatching { doc.delete() }.getOrDefault(false)) {
                    deleted++
                }
            }
            if (deleted > 0) {
                scanVault()
            }
            deleted
        }
    }

    override suspend fun computeStorageBreakdown(): List<VaultStorageBucket> = withContext(Dispatchers.IO) {
        val buckets = mutableListOf<VaultStorageBucket>()
        val artifacts = vaultDao.getAll().map { it.toDomain() }
        val grouped = artifacts.groupBy { it.appId ?: "other" }
        for ((appId, list) in grouped) {
            val desc = BuiltInSuite.byId(appId)
            buckets.add(
                VaultStorageBucket(
                    key = appId,
                    label = desc?.displayName ?: "Other",
                    bytes = list.sumOf { it.sizeBytes },
                    fileCount = list.size,
                    accentHex = desc?.accentHex ?: 0xFF7B807AL
                )
            )
        }
        val apkCacheRoot = File(context.filesDir, "apk_cache")
        val apkFiles = apkCacheRoot.walkTopDown().filter { it.isFile && it.name.endsWith(".apk", true) }.toList()
        if (apkFiles.isNotEmpty()) {
            buckets.add(
                VaultStorageBucket(
                    key = "apk_cache",
                    label = "APK Cache",
                    bytes = apkFiles.sumOf { it.length() },
                    fileCount = apkFiles.size,
                    accentHex = 0xFF5D6B73L
                )
            )
        }
        buckets.sortedByDescending { it.bytes }
    }

    override suspend fun findLatestLensBundle(): Pair<String, Long>? = withContext(Dispatchers.IO) {
        val settings = settingsRepository.currentSettings()
        val treeUriStr = settings.vaultTreeUri ?: return@withContext null
        val vaultRoot = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr)) ?: return@withContext null
        val candidates = mutableListOf<DocumentFile>()
        fun collect(dir: DocumentFile, depth: Int) {
            if (depth > 2) return
            dir.listFiles().forEach { f ->
                if (f.isDirectory) collect(f, depth + 1)
                else if (f.name?.endsWith(".lensbundle", ignoreCase = true) == true) candidates.add(f)
            }
        }
        collect(vaultRoot, 0)
        val newest = candidates.maxByOrNull { it.lastModified() } ?: return@withContext null
        newest.uri.toString() to newest.length()
    }

    private fun getOrCreateSubdir(parent: DocumentFile, name: String): DocumentFile {
        parent.findFile(name)?.takeIf { it.isDirectory }?.let { return it }
        return parent.createDirectory(name)
            ?: throw IllegalStateException("Could not create folder $name in LensVault.")
    }

    private fun isCandidateBackupFile(name: String): Boolean {
        val lower = name.lowercase()
        if (lower.endsWith(".lensbundle") || lower.endsWith(".apk") || lower.endsWith(".sha256")) {
            return false
        }
        return lower.endsWith(".moneylens") ||
            lower.endsWith(".mlbak") ||
            lower.endsWith(".zip") ||
            lower.endsWith(".json") ||
            lower.endsWith(".enc") ||
            lower.endsWith(".bak") ||
            lower.contains("backup")
    }

    private fun openWriteStream(uri: Uri): OutputStream? =
        runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: runCatching { context.contentResolver.openOutputStream(uri, "w") }.getOrNull()

    private fun VaultArtifactEntity.toDomain() = BackupArtifact(
        id = id,
        appId = appId,
        format = runCatching { BackupFormatKind.valueOf(format) }.getOrDefault(BackupFormatKind.NONE),
        fileName = fileName,
        documentUri = documentUri,
        relativePath = relativePath,
        sizeBytes = sizeBytes,
        lastModifiedMs = lastModifiedMs,
        sha256 = sha256,
        isEncrypted = isEncrypted,
        validationStatus = runCatching { BackupValidationStatus.valueOf(validationStatus) }
            .getOrDefault(BackupValidationStatus.UNSUPPORTED),
        summary = summary,
        schemaVersion = schemaVersion
    )

    private fun BackupArtifact.toEntity() = VaultArtifactEntity(
        id = id,
        appId = appId,
        format = format.name,
        fileName = fileName,
        documentUri = documentUri,
        relativePath = relativePath,
        sizeBytes = sizeBytes,
        lastModifiedMs = lastModifiedMs,
        sha256 = sha256,
        isEncrypted = isEncrypted,
        validationStatus = validationStatus.name,
        summary = summary,
        schemaVersion = schemaVersion
    )

    private fun RestoreStepEntity.toDomain() = RestoreStep(
        id = id,
        bundleCreatedAtMs = bundleCreatedAtMs,
        appId = appId,
        displayName = displayName,
        packageName = packageName,
        extractedFileName = extractedFileName,
        extractedUri = extractedUri,
        summary = summary,
        completed = completed
    )

    private fun RestoreStep.toEntity() = RestoreStepEntity(
        id = id,
        bundleCreatedAtMs = bundleCreatedAtMs,
        appId = appId,
        displayName = displayName,
        packageName = packageName,
        extractedFileName = extractedFileName,
        extractedUri = extractedUri,
        summary = summary,
        completed = completed
    )

    private companion object {
        const val MAX_SCAN_FILE_BYTES = 200L * 1024L * 1024L
        const val LEGACY_AUTO_BUNDLE_KEY_NAME = "auto_bundle_key"
        const val AUTO_BUNDLE_RECOVERY_KEY_NAME = "auto_bundle_recovery_key"
    }
}
